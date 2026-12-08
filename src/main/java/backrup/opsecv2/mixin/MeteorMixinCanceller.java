package backrup.opsecv2.mixin;

import com.bawnorton.mixinsquared.api.MixinCanceller;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Cancels sign editor mixins that replace translation and keybind components with their raw key.
 * A vanilla client resolves those to the server's fallback text, so echoing the key gives the mod
 * away. With them cancelled, OpSec's key resolution protection handles signs instead.
 *
 * <p>Meteor Client shipped this from early 2024 until it was removed in March 2026 (#6186), so
 * Meteor builds for 1.20.4 through early 1.21.11 have it and later builds don't. Each entry is
 * only cancelled when the class is actually in the installed jar.
 *
 * <p>Changes to this setting require a game restart to take effect.
 */
public class MeteorMixinCanceller implements MixinCanceller {

    private static final Logger LOGGER = LoggerFactory.getLogger("OpSec");

    /** Broken sign mixin class -> owning mod id. */
    private static final Map<String, String> BROKEN_SIGN_MIXINS = Map.of(
            "meteordevelopment.meteorclient.mixin.AbstractSignEditScreenMixin", "meteor-client",
            "me.wolfii.moddetectionpreventer.mixin.AbstractSignEditScreenMixin", "moddetectionpreventer");

    private static final Set<String> presentMixins = findPresentMixins();
    private static final boolean meteorFixEnabled = readMeteorFixSetting();
    private static final boolean appliedMeteorFix = meteorFixEnabled && !presentMixins.isEmpty();

    static {
        if (!presentMixins.isEmpty()) {
            String mods = presentMixins.stream().map(BROKEN_SIGN_MIXINS::get).collect(Collectors.joining(", "));
            if (meteorFixEnabled) {
                LOGGER.info("[OpSec] Disabling broken sign key protection from {}, OpSec's protection takes over", mods);
            } else {
                LOGGER.warn("[OpSec] {} echoes raw translation keys on signs and Meteor Fix is disabled; servers can detect it", mods);
            }
        } else if (FabricLoader.getInstance().isModLoaded("meteor-client")) {
            LOGGER.info("[OpSec] This Meteor Client build has no sign key protection to disable");
        }
    }

    /** Whether an installed mod ships one of the broken sign mixins. */
    public static boolean hasBrokenSignMixins() {
        return !presentMixins.isEmpty();
    }

    /** Whether Meteor Fix was applied at game startup. */
    public static boolean wasAppliedAtStartup() {
        return appliedMeteorFix;
    }

    /** Whether the current setting differs from what was applied at startup. */
    public static boolean needsRestart(boolean currentSetting) {
        return hasBrokenSignMixins() && currentSetting != appliedMeteorFix;
    }

    private static Set<String> findPresentMixins() {
        Set<String> present = new TreeSet<>();
        FabricLoader loader = FabricLoader.getInstance();
        BROKEN_SIGN_MIXINS.forEach((mixin, modId) -> loader.getModContainer(modId)
                .flatMap(mod -> mod.findPath(mixin.replace('.', '/') + ".class"))
                .ifPresent(path -> present.add(mixin)));
        return present;
    }

    /**
     * Reads the setting straight from the config file, since this runs before mod initialization.
     * Meteor Fix only applies while key resolution protection is enabled.
     */
    private static boolean readMeteorFixSetting() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve("opsec.json");
        if (!Files.exists(configPath)) return true;

        try {
            String content = Files.readString(configPath);
            if (content == null || content.trim().isEmpty()) return true;

            JsonObject json = JsonParser.parseString(content).getAsJsonObject();
            if (json.has("settings")) {
                JsonObject settings = json.getAsJsonObject("settings");
                if (settings.has("translationProtection") && !settings.get("translationProtection").getAsBoolean()) {
                    return false;
                }
                if (settings.has("meteorFix")) {
                    return settings.get("meteorFix").getAsBoolean();
                }
            }
            return true;
        } catch (IOException | com.google.gson.JsonSyntaxException | IllegalStateException e) {
            LOGGER.warn("[OpSec] Could not read config for Meteor Fix setting, defaulting to enabled: {}", e.getMessage());
            return true;
        }
    }

    @Override
    public boolean shouldCancel(List<String> targetClassNames, String mixinClassName) {
        if (appliedMeteorFix && presentMixins.contains(mixinClassName)) {
            LOGGER.debug("[OpSec] Cancelling mixin: {}", mixinClassName);
            return true;
        }
        return false;
    }
}
