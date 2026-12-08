package backrup.opsecv2.mixin.client;

//? if >=1.20.5 {
import backrup.opsecv2.PrivacyLogger;
import backrup.opsecv2.lang.OpsecLang;
import backrup.opsecv2.lang.OpsecStrings;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundStoreCookiePacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Reports cookies a server stores on the client and transfers that carry them to another
 * server, which is how a network can link a player across servers.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class CookieTrackingMixin {

    @Shadow @Final protected Map<?, byte[]> serverCookies;

    // TAIL: the handlers re-run on the game thread, the netty-thread pass never gets here
    @Inject(method = "handleStoreCookie", at = @At("TAIL"))
    private void opsec$onStoreCookie(ClientboundStoreCookiePacket packet, CallbackInfo ci) {
        String key = String.valueOf(packet.key());
        PrivacyLogger.logDetection("Cookie", "Server stored cookie " + key + " (" + packet.payload().length + " bytes)");
        PrivacyLogger.toastWithCooldown(PrivacyLogger.AlertType.WARNING,
                OpsecLang.tr(OpsecStrings.TOAST_COOKIE_STORED), "cookie-store:" + key, 60_000L);
    }

    @Inject(method = "handleTransfer", at = @At("TAIL"))
    private void opsec$onTransfer(ClientboundTransferPacket packet, CallbackInfo ci) {
        String target = packet.host() + ":" + packet.port();
        int cookies = serverCookies.size();
        PrivacyLogger.logDetection("Transfer", "Server transferred client to " + target + " with " + cookies + " cookie(s)");
        if (cookies > 0) {
            PrivacyLogger.alert(PrivacyLogger.AlertType.WARNING,
                    OpsecLang.tr(OpsecStrings.ALERT_TRANSFER_COOKIES, target, cookies));
        }
    }
}
//?} else {
/*import net.minecraft.network.protocol.PacketUtils;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PacketUtils.class)
public class CookieTrackingMixin {
}
*///?}
