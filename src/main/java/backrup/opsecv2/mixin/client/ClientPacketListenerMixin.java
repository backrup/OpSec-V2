package backrup.opsecv2.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import backrup.opsecv2.Opsec;
import backrup.opsecv2.PrivacyLogger;
import backrup.opsecv2.config.OpsecConfig;
import backrup.opsecv2.detection.PacketContext;
import backrup.opsecv2.protection.PackStripHandler;
import backrup.opsecv2.protection.PackStripOverlay;
import backrup.opsecv2.protection.TranslationProtectionHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.SignedMessageBody;
import net.minecraft.network.chat.SignedMessageChain;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
//? if <1.20.2 {
/*import backrup.opsecv2.detection.TrackPackDetector;
import backrup.opsecv2.lang.OpsecLang;
import backrup.opsecv2.lang.OpsecStrings;
import net.minecraft.network.protocol.game.ClientboundResourcePackPacket;
*///?}
//? if <1.20.5 {
/*import net.minecraft.network.protocol.game.ClientboundServerDataPacket;
*///?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Tracks server connection events for OpSec.
 *
 * <p>Chat-signing scope here is limited to a single mechanism: the
 * {@code opsec$skipSigningEncoder} {@code @WrapOperation} on the
 * {@code SignedMessageChain.Encoder.pack(...)} call inside {@code sendChat},
 * which prevents signing-chain advancement whenever the user has signing OFF.
 * No server-state-triggered upgrades, no system-chat reactions, no auto-resends
 * — those were removed because they uniformly fingerprinted OpSec users.</p>
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Unique
    private static volatile ScheduledExecutorService opsec$scheduler;

    @Unique
    private static volatile ScheduledFuture<?> opsec$pendingTask;

    @Unique
    private static synchronized ScheduledExecutorService opsec$getScheduler() {
        if (opsec$scheduler == null || opsec$scheduler.isShutdown()) {
            opsec$scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "OpSec-Scheduler");
            t.setDaemon(true);
            return t;
        });
        }
        return opsec$scheduler;
    }

    @Unique
    private static synchronized void opsec$shutdownScheduler() {
        if (opsec$pendingTask != null) {
            opsec$pendingTask.cancel(false);
            opsec$pendingTask = null;
        }
        if (opsec$scheduler != null && !opsec$scheduler.isShutdown()) {
            opsec$scheduler.shutdownNow();
            opsec$scheduler = null;
        }
    }

    /**
     * Wrap sub-packet handle() calls inside handleBundlePacket so each sub-packet
     * gets its own packet name context. Without this, all sub-packets inherit the
     * bundle's name since they bypass PacketProcessor$ListenerAndPacket.
     */
    @WrapOperation(
        method = "handleBundlePacket",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V")
    )
    private <T extends PacketListener> void opsec$wrapBundleSubPacketHandle(
            Packet<T> instance, T listener, Operation<Void> original) {
        TranslationProtectionHandler.clearDedup();
        PacketContext.setPacketName(instance);
        original.call(instance, listener);
    }

    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void onLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
        ClientPacketListener listener = (ClientPacketListener)(Object)this;
        String serverAddress = listener.getConnection().getRemoteAddress().toString();

        if (serverAddress.startsWith("/")) {
            serverAddress = serverAddress.substring(1);
        }
        int colonIndex = serverAddress.lastIndexOf(':');
        if (colonIndex > 0) {
            serverAddress = serverAddress.substring(0, colonIndex);
        }

        OpsecConfig.getInstance().setCurrentServer(serverAddress);

        // Schedule port scan summary after 2 seconds
        opsec$pendingTask = opsec$getScheduler().schedule(() -> {
            Minecraft.getInstance().execute(PrivacyLogger::showPortScanSummary);
        }, 2, TimeUnit.SECONDS);
    }

    //? if <1.20.2 {
    /*// <1.20.2: single-pack server packs come through ClientboundResourcePackPacket on
    // the game listener; on 1.20.2+ this is ClientCommonPacketListenerImplMixin instead.
    // Drives TrackPack detection and pack-strip state (keyed by LEGACY_SERVER_PACK_UUID).
    @Inject(method = "handleResourcePack", at = @At("HEAD"))
    private void opsec$onLegacyResourcePack(ClientboundResourcePackPacket packet, CallbackInfo ci) {
        String url = packet.getUrl();
        String hash = packet.getHash();

        TrackPackDetector.recordRequest(url, hash);

        if (TrackPackDetector.isFingerprinting() && TrackPackDetector.consumeNotifyPatternOnce()) {
            PrivacyLogger.alert(PrivacyLogger.AlertType.DANGER,
                OpsecLang.tr(OpsecStrings.ALERT_TRACKPACK_PATTERN));
            PrivacyLogger.toast(PrivacyLogger.AlertType.DANGER,
                OpsecLang.tr(OpsecStrings.TOAST_TRACKPACK));
        }

        PackStripHandler.onPackPush(PackStripHandler.LEGACY_SERVER_PACK_UUID, url, packet.isRequired());
    }
    *///?}

    /**
     * Wrap the signing encoder call in sendChat() to prevent chain advancement when not signing.
     * Returns null instead of calling the encoder, keeping the chain clean.
     */
    @WrapOperation(
            method = "sendChat",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/SignedMessageChain$Encoder;pack(Lnet/minecraft/network/chat/SignedMessageBody;)Lnet/minecraft/network/chat/MessageSignature;")
    )
    private MessageSignature opsec$skipSigningEncoder(SignedMessageChain.Encoder encoder, SignedMessageBody body, Operation<MessageSignature> original) {
        if (OpsecConfig.getInstance().shouldNotSign()) {
            Opsec.LOGGER.debug("[OpSec] Skipping message signing (chain preserved)");
            return null;
        }
        return original.call(encoder, body);
    }

    // Catches client-mod commands (.help, #goto) that leak to chat when the mod isn't handling them
    @Unique
    private static final java.util.regex.Pattern OPSEC_COMMAND_PREFIX = java.util.regex.Pattern.compile("^[.#$][A-Za-z]");

    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void opsec$blockCommandPrefix(String message, CallbackInfo ci) {
        if (OpsecConfig.getInstance().getSettings().isBlockCommandPrefixes()
                && OPSEC_COMMAND_PREFIX.matcher(message).find()) {
            PrivacyLogger.alert(PrivacyLogger.AlertType.WARNING,
                    backrup.opsecv2.lang.OpsecLang.tr(backrup.opsecv2.lang.OpsecStrings.ALERT_CHAT_PREFIX_BLOCKED, message.substring(0, 1)));
            ci.cancel();
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void onClose(CallbackInfo ci) {
        opsec$shutdownScheduler();
        PrivacyLogger.resetPortScanTracking();
        PrivacyLogger.clearCooldowns();
        OpsecConfig.getInstance().setCurrentServer(null);
        PackStripHandler.clearAll();
        PackStripOverlay.clearQueue();
    }
}
