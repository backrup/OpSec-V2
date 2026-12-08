package backrup.opsecv2.util;

import backrup.opsecv2.Opsec;

import java.net.URI;
import java.nio.file.Path;

/**
 * Opens links and folders. 26.3 moved this from {@code Util.getPlatform()} to {@code Blaze3D}.
 */
public final class PlatformUtil {
    private PlatformUtil() {}

    public static void openUri(String uri) {
        try {
            //? if >=26.3 {
            /*com.mojang.blaze3d.Blaze3D.openUri(URI.create(uri));*/
            //?} elif >=1.21.11 {
            /*net.minecraft.util.Util.getPlatform().openUri(uri);*/
            //?} else {
            net.minecraft.Util.getPlatform().openUri(uri);
            //?}
        } catch (Exception e) {
            Opsec.LOGGER.warn("[OpSec] Failed to open {}: {}", uri, e.getMessage());
        }
    }

    public static void openPath(Path path) {
        try {
            //? if >=26.3 {
            /*com.mojang.blaze3d.Blaze3D.openPath(path);*/
            //?} elif >=1.21.11 {
            /*net.minecraft.util.Util.getPlatform().openFile(path.toFile());*/
            //?} else {
            net.minecraft.Util.getPlatform().openFile(path.toFile());
            //?}
        } catch (Exception e) {
            Opsec.LOGGER.warn("[OpSec] Failed to open {}: {}", path, e.getMessage());
        }
    }
}
