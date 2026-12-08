package backrup.opsecv2.mixin.client;

//? if >=1.20.5 {
import backrup.opsecv2.PrivacyLogger;
import backrup.opsecv2.config.OpsecConfig;
import backrup.opsecv2.lang.OpsecLang;
import backrup.opsecv2.lang.OpsecStrings;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.protocol.cookie.ClientboundCookieRequestPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import com.llamalad7.mixinextras.sugar.Local;

/**
 * Reports cookie reads (login, configuration and play) and answers them with an empty cookie
 * when Block Cookies is on, as a vanilla client with nothing stored would.
 */
@Mixin({ClientCommonPacketListenerImpl.class, ClientHandshakePacketListenerImpl.class})
public class CookieRequestMixin {

    @ModifyArg(
        method = "handleRequestCookie",
        at = @At(value = "INVOKE",
            //? if >=1.21.11 {
            /*target = "Lnet/minecraft/network/protocol/cookie/ServerboundCookieResponsePacket;<init>(Lnet/minecraft/resources/Identifier;[B)V"),*/
            //?} else {
            target = "Lnet/minecraft/network/protocol/cookie/ServerboundCookieResponsePacket;<init>(Lnet/minecraft/resources/ResourceLocation;[B)V"),
            //?}
        index = 1)
    private byte[] opsec$blockCookie(byte[] payload, @Local(argsOnly = true) ClientboundCookieRequestPacket packet) {
        if (payload == null) return null;
        String key = String.valueOf(packet.key());
        boolean block = OpsecConfig.getInstance().getSettings().isBlockCookies();
        PrivacyLogger.logDetection("Cookie", (block ? "Blocked read of cookie " : "Server read cookie ") + key);
        PrivacyLogger.alert(PrivacyLogger.AlertType.WARNING,
                OpsecLang.tr(block ? OpsecStrings.ALERT_COOKIE_BLOCKED : OpsecStrings.ALERT_COOKIE_READ, key));
        return block ? null : payload;
    }
}
//?} else {
/*import net.minecraft.network.protocol.PacketUtils;
import org.spongepowered.asm.mixin.Mixin;

// Cookies were added in 1.20.5
@Mixin(PacketUtils.class)
public class CookieRequestMixin {
}
*///?}
