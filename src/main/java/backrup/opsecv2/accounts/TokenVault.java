package backrup.opsecv2.accounts;

import backrup.opsecv2.Opsec;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-GCM encryption for account tokens in {@code opsec-accounts.json}. The key is kept in
 * {@code ~/.opsec-v2/token.key}, outside the instance, so a shared config folder doesn't leak
 * sessions. Plaintext tokens from older files are still read and get encrypted on next save.
 */
public final class TokenVault {
    private static final String PREFIX = "enc:v1:";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static SecretKey key;
    private static boolean keyUnavailable;

    private TokenVault() {}

    public static boolean isSealed(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    /** Falls back to plaintext if the key can't be loaded. */
    public static String seal(String plaintext, String uuid, String field) {
        if (plaintext == null || plaintext.isEmpty() || isSealed(plaintext)) return plaintext;
        SecretKey k = key();
        if (k == null) return plaintext;
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(uuid, field));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            Opsec.LOGGER.error("[OpSec] Failed to encrypt account token: {}", e.getMessage());
            return plaintext;
        }
    }

    /** Returns plaintext input as-is, or null if a sealed value can't be decrypted. */
    public static String open(String value, String uuid, String field) {
        if (!isSealed(value)) return value;
        SecretKey k = key();
        if (k == null) return null;
        try {
            byte[] in = Base64.getDecoder().decode(value.substring(PREFIX.length()));
            if (in.length <= IV_BYTES) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            cipher.updateAAD(aad(uuid, field));
            byte[] pt = cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            Opsec.LOGGER.warn("[OpSec] Could not decrypt stored {} for account {} (key changed or file edited)",
                    field, uuid);
            return null;
        }
    }

    private static byte[] aad(String uuid, String field) {
        return ("opsec-v2|" + (uuid == null ? "" : uuid) + "|" + field).getBytes(StandardCharsets.UTF_8);
    }

    private static synchronized SecretKey key() {
        if (key != null) return key;
        if (keyUnavailable) return null;
        Path path = keyPath();
        try {
            byte[] raw = Files.exists(path) ? Files.readAllBytes(path) : createKey(path);
            if (raw.length != KEY_BYTES) {
                throw new IOException("key file has wrong length (" + raw.length + " bytes)");
            }
            key = new SecretKeySpec(raw, "AES");
            return key;
        } catch (Exception e) {
            keyUnavailable = true;
            Opsec.LOGGER.error("[OpSec] Token encryption unavailable ({}): {}", path, e.getMessage());
            return null;
        }
    }

    private static byte[] createKey(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        byte[] raw = new byte[KEY_BYTES];
        RANDOM.nextBytes(raw);
        try {
            Files.write(path, raw, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException race) {
            return Files.readAllBytes(path);
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
        }
        Opsec.LOGGER.info("[OpSec] Created account token key at {}", path);
        return raw;
    }

    private static Path keyPath() {
        String override = System.getProperty("opsec.tokenKeyFile");
        if (override != null && !override.isBlank()) return Paths.get(override);
        return Paths.get(System.getProperty("user.home"), ".opsec-v2", "token.key");
    }
}
