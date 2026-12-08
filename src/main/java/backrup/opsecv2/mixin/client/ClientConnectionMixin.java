package backrup.opsecv2.mixin.client;

import backrup.opsecv2.Opsec;
import backrup.opsecv2.config.OpsecConfig;
import backrup.opsecv2.tracking.ModRegistry;
import backrup.opsecv2.util.LocalAddressUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
//? if >=1.20.5 {
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
//?}
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
//? if >=1.20.2 {
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
//?}
//? if >=1.21.11 {
/*import net.minecraft.resources.Identifier;
*/
//?} else {
import net.minecraft.resources.ResourceLocation;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static backrup.opsecv2.config.OpsecConstants.Channels.*;

/**
 * Intercepts and filters outgoing custom payloads for brand spoofing and channel filtering.
 * Also tracks server address for LAN detection.
 */
@Mixin(Connection.class)
public class ClientConnectionMixin {
    
    @Shadow
    private Channel channel;
    
    @Inject(method = "channelActive", at = @At("HEAD"))
    private void opsec$onChannelActive(ChannelHandlerContext context, CallbackInfo ci) {
        try {
            if (context.channel() != null && context.channel().remoteAddress() != null) {
                java.net.SocketAddress addr = context.channel().remoteAddress();
                if (addr instanceof java.net.InetSocketAddress inetSocketAddress) {
                    LocalAddressUtil.serverAddress = inetSocketAddress.getAddress().getHostAddress();
                    Opsec.LOGGER.debug("[OpSec] Connected to server: {}", LocalAddressUtil.serverAddress);
                } else {
                    LocalAddressUtil.serverAddress = null;
                }
            }
        } catch (Exception e) {
            Opsec.LOGGER.debug("[OpSec] Failed to track server address on connect: {}", e.getMessage());
            LocalAddressUtil.serverAddress = null;
        }
    }
    
    @Inject(method = "channelInactive", at = @At("HEAD"))
    private void opsec$onChannelInactive(ChannelHandlerContext context, CallbackInfo ci) {
        Opsec.LOGGER.debug("[OpSec] Disconnected from server");
        LocalAddressUtil.serverAddress = null;
    }
    
    @Unique
    private static final AtomicBoolean opsec$logged = new AtomicBoolean(false);
    
    @Unique
    private volatile boolean opsec$pipelineHandlerInstalled = false;
    
    @Unique
    private static final ThreadLocal<Boolean> opsec$sending = ThreadLocal.withInitial(() -> false);
    
    @Unique
    private void opsec$ensurePipelineHandler() {
        //? if >=1.20.2 {
        if (opsec$pipelineHandlerInstalled || channel == null) {
            return;
        }

        try {
            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.get("opsec_filter") == null) {
                pipeline.addAfter("encoder", "opsec_filter", new OpsecPacketFilter());
                opsec$pipelineHandlerInstalled = true;
                Opsec.LOGGER.debug("[OpSec] Installed Netty pipeline filter (after encoder)");
            }
        } catch (Exception e) {
            Opsec.LOGGER.error("[OpSec] Failed to install pipeline handler: {}", e.getMessage(), e);
        }
        //?}
    }

    //? if >=1.20.2 {
    @Unique
    private static class OpsecPacketFilter extends ChannelOutboundHandlerAdapter {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (!(msg instanceof Packet<?> packet)) {
                ctx.write(msg, promise);
                return;
            }

            // A vanilla client answers every login plugin query with "not understood"
            if (packet instanceof ServerboundCustomQueryAnswerPacket answer && answer.payload() != null
                    && opsec$isVanillaSpoofing()) {
                ctx.write(new ServerboundCustomQueryAnswerPacket(answer.transactionId(), null), promise);
                return;
            }
            
            if (!(packet instanceof ServerboundCustomPayloadPacket customPayloadPacket)) {
                ctx.write(msg, promise);
                return;
            }
            
            CustomPacketPayload payload = customPayloadPacket.payload();
            //? if >=1.21.11 {
            /*Identifier payloadId = payload.type().id();*/
            //?} else if >=1.20.5 {
            ResourceLocation payloadId = payload.type().id();
            //?} else {
            /*ResourceLocation payloadId = payload.id();
            *///?}

            // ALWAYS track channels from minecraft:register packets for whitelist support
            // This runs regardless of spoofing settings so /opsec channels is accurate
            //? if >=1.20.5 {
            if (payload instanceof RegistrationPayload registrationPayload) {
                String namespace = payloadId.getNamespace();
                String path = payloadId.getPath();
                if (MINECRAFT.equals(namespace) && REGISTER.equals(path)) {
                    opsec$trackChannelsFromPayload(registrationPayload.channels());
                }
            }
            //?}

            OpsecConfig config = OpsecConfig.getInstance();
            // Catches brand payloads sent by mods directly instead of via ClientBrandRetriever
            if (payload instanceof BrandPayload brandPayload && config.shouldSpoofBrand()) {
                String brand = config.getSettings().getEffectiveBrand();
                if (!brand.equals(brandPayload.brand())) {
                    ctx.write(new ServerboundCustomPayloadPacket(new BrandPayload(brand)), promise);
                    return;
                }
            }

            if (!config.shouldSpoofChannels()) {
                ctx.write(msg, promise);
                return;
            }

            if (payload instanceof BrandPayload) {
                ctx.write(msg, promise);
                return;
            }

            if (config.getSettings().isVanillaMode()) {
                Opsec.LOGGER.debug("[OpSec] VANILLA MODE (pipeline) - Blocking: {}", payloadId);
                promise.setSuccess();
                return;
            }

            if (config.getSettings().isFabricMode()) {
                String namespace = payloadId.getNamespace();
                String path = payloadId.getPath();

                if (MINECRAFT.equals(namespace) && (REGISTER.equals(path) || UNREGISTER.equals(path))) {
                    //? if >=1.20.5 {
                    if (payload instanceof RegistrationPayload registrationPayload) {
                        // Use ModRegistry.isWhitelistedChannel which handles:
                        // - minecraft:* channels
                        // - Whitelisted mod channels (including fabric API modules via DEFAULT_FABRIC_MODS)
                        //? if >=1.21.11 {
                        /*List<Identifier> filtered = registrationPayload.channels().stream()*/
                        //?} else {
                        List<ResourceLocation> filtered = registrationPayload.channels().stream()
                        //?}
                            .filter(ModRegistry::isWhitelistedChannel)
                            .toList();
                        
                        Opsec.LOGGER.debug("[OpSec] FABRIC MODE (pipeline) - Filtered channels: {} -> {}", 
                            registrationPayload.channels().size(), filtered.size());
                        
                        if (filtered.isEmpty()) {
                            promise.setSuccess();
                            return;
                        }
                        
                        RegistrationPayload newPayload = opsec$createRegistrationPayload(registrationPayload, new ArrayList<>(filtered));
                        if (newPayload != null) {
                            ctx.write(new ServerboundCustomPayloadPacket(newPayload), promise);
                            return;
                        }
                    }
                    //?} else {
                    /*if (payload instanceof backrup.opsecv2.protection.RawRegisterPayload) {
                        ctx.write(msg, promise);
                        return;
                    }
                    List<ResourceLocation> filtered = backrup.opsecv2.protection.RawRegisterPayload.readChannels(payload)
                        .stream().filter(ModRegistry::isWhitelistedChannel).toList();
                    if (!filtered.isEmpty()) {
                        ctx.write(new ServerboundCustomPayloadPacket(
                            backrup.opsecv2.protection.RawRegisterPayload.of(payloadId, filtered)), promise);
                        return;
                    }
                    *///?}
                    promise.setSuccess();
                    return;
                }

                // Everything else gates on isWhitelistedChannel, incl. minecraft: masquerading mods
                // (e.g. fancymenu_packet_bridge) — never short-circuit minecraft: to allow.
                if (ModRegistry.isWhitelistedChannel(payloadId)) {
                    ctx.write(msg, promise);
                    return;
                }

                Opsec.LOGGER.debug("[OpSec] FABRIC MODE (pipeline) - Blocking mod channel: {}", payloadId);
                promise.setSuccess();
                return;
            }
            
            ctx.write(msg, promise);
        }
    }


    @Inject(method = "configurePacketHandler", at = @At("TAIL"))
    private void onConfigurePacketHandler(CallbackInfo ci) {
        opsec$ensurePipelineHandler();
    }
    //?}
    
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void onSend(Packet<?> packet, CallbackInfo ci) {
        opsec$ensurePipelineHandler();
        
        if (opsec$logged.compareAndSet(false, true)) {
            Opsec.LOGGER.debug("[OpSec] Connection.send mixin active!");
        }
        handleOutgoingPacket(packet, ci, (Connection)(Object)this);
    }

    //? if <1.20.2 {
    /*// Fabric answers login queries through this overload, which skips send(Packet)
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V", at = @At("HEAD"), cancellable = true)
    private void opsec$onSendWithListener(Packet<?> packet, net.minecraft.network.PacketSendListener listener, CallbackInfo ci) {
        if (packet instanceof net.minecraft.network.protocol.login.ServerboundCustomQueryPacket answer
                && answer.getData() != null && opsec$isVanillaSpoofing()) {
            ci.cancel();
            ((Connection) (Object) this).send(
                new net.minecraft.network.protocol.login.ServerboundCustomQueryPacket(answer.getTransactionId(), null), listener);
        }
    }
    *///?}

    
    @Unique
    private void handleOutgoingPacket(Packet<?> packet, CallbackInfo ci, Connection connection) {
        //? if <1.20.2 {
        /*if (opsec$sending.get()) {
            return;
        }

        // A vanilla client answers every login plugin query with "not understood"
        if (packet instanceof net.minecraft.network.protocol.login.ServerboundCustomQueryPacket answer
                && answer.getData() != null && opsec$isVanillaSpoofing()) {
            ci.cancel();
            opsec$sending.set(true);
            try {
                connection.send(new net.minecraft.network.protocol.login.ServerboundCustomQueryPacket(answer.getTransactionId(), null));
            } finally {
                opsec$sending.set(false);
            }
            return;
        }

        // 1.20.1 lives in net.minecraft.network.protocol.game, not .common,
        // and wraps a raw FriendlyByteBuf instead of a typed CustomPacketPayload.
        if (!(packet instanceof net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket customPayloadPacket)) {
            return;
        }

        ResourceLocation channelId = customPayloadPacket.getIdentifier();
        String namespace = channelId.getNamespace();
        String path = channelId.getPath();

        // Always track channels from minecraft:register packets so /opsec channels
        // and whitelist UI know what the server would otherwise see.
        if (MINECRAFT.equals(namespace) && REGISTER.equals(path)) {
            opsec$trackChannelsFromPayload(opsec$readRegisterPayload(customPayloadPacket.getData()));
        }

        OpsecConfig config = OpsecConfig.getInstance();
        if (!config.shouldSpoofChannels()) {
            return;
        }

        // Brand: let through — ClientBrandRetrieverMixin already spoofs the string.
        if (MINECRAFT.equals(namespace) && "brand".equals(path)) {
            return;
        }

        if (config.getSettings().isVanillaMode()) {
            Opsec.LOGGER.debug("[OpSec] VANILLA MODE - Blocking: {}", channelId);
            ci.cancel();
            return;
        }

        if (config.getSettings().isFabricMode()) {
            if (MINECRAFT.equals(namespace) && (REGISTER.equals(path) || UNREGISTER.equals(path))) {
                java.util.List<ResourceLocation> originalChannels =
                    opsec$readRegisterPayload(customPayloadPacket.getData());
                java.util.List<ResourceLocation> filteredChannels = originalChannels.stream()
                    .filter(ModRegistry::isWhitelistedChannel)
                    .toList();

                Opsec.LOGGER.debug("[OpSec] FABRIC MODE - Filtered channels: {} -> {}",
                    originalChannels.size(), filteredChannels.size());

                ci.cancel();

                if (filteredChannels.isEmpty()) {
                    return;
                }

                net.minecraft.network.FriendlyByteBuf newData = opsec$writeRegisterPayload(filteredChannels);
                opsec$sending.set(true);
                try {
                    connection.send(new net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket(channelId, newData));
                } finally {
                    opsec$sending.set(false);
                }
                return;
            }

            if (MINECRAFT.equals(namespace) && MCO.equals(path)) {
                Opsec.LOGGER.debug("[OpSec] Blocking minecraft:mco to match stock Fabric");
                ci.cancel();
                return;
            }

            // minecraft: masquerading mods gate on isWhitelistedChannel too — no short-circuit.
            if (ModRegistry.isWhitelistedChannel(channelId)) {
                return;
            }

            Opsec.LOGGER.debug("[OpSec] FABRIC MODE - Blocking mod channel: {}", channelId);
            ci.cancel();
        }
        return;
        *///?}
        //? if >=1.20.2 {
        if (opsec$sending.get()) {
            return;
        }

        // Keybind protection is handled globally by KeybindContentsMixin
        // This handler only processes brand/channel spoofing

        if (!(packet instanceof ServerboundCustomPayloadPacket customPayloadPacket)) {
            return;
        }

        CustomPacketPayload payload = customPayloadPacket.payload();
        //? if >=1.21.11 {
        /*Identifier payloadId = payload.type().id();*/
        //?} else if >=1.20.5 {
        ResourceLocation payloadId = payload.type().id();
        //?} else {
        /*ResourceLocation payloadId = payload.id();
        *///?}

        // ALWAYS track channels from minecraft:register packets for whitelist support
        // This runs regardless of spoofing settings so /opsec channels is accurate
        //? if >=1.20.5 {
        if (payload instanceof RegistrationPayload registrationPayload) {
            String namespace = payloadId.getNamespace();
            String path = payloadId.getPath();
            if (MINECRAFT.equals(namespace) && REGISTER.equals(path)) {
                opsec$trackChannelsFromPayload(registrationPayload.channels());
            }
        }
        //?} else {
        /*if (MINECRAFT.equals(payloadId.getNamespace()) && REGISTER.equals(payloadId.getPath())) {
            opsec$trackChannelsFromPayload(backrup.opsecv2.protection.RawRegisterPayload.readChannels(payload));
        }
        *///?}

        OpsecConfig config = OpsecConfig.getInstance();
        if (!config.shouldSpoofChannels()) {
            return;
        }

        if (payload instanceof BrandPayload) {
            return;
        }
        
        if (config.getSettings().isVanillaMode()) {
            Opsec.LOGGER.debug("[OpSec] VANILLA MODE - Blocking: {}", payloadId);
            ci.cancel();
            return;
        }
        
        if (config.getSettings().isFabricMode()) {
            String namespace = payloadId.getNamespace();
            String path = payloadId.getPath();
            
            if (MINECRAFT.equals(namespace) && (REGISTER.equals(path) || UNREGISTER.equals(path))) {
                //? if >=1.20.5 {
                if (payload instanceof RegistrationPayload registrationPayload) {
                    opsec$handleMinecraftRegisterForFabric(registrationPayload, ci, connection);
                } else {
                    Opsec.LOGGER.warn("[OpSec] Blocking unknown {}: {}",
                        payloadId, payload.getClass().getName());
                    ci.cancel();
                }
                //?} else {
                /*List<ResourceLocation> filtered = backrup.opsecv2.protection.RawRegisterPayload.readChannels(payload)
                    .stream().filter(ModRegistry::isWhitelistedChannel).toList();
                Opsec.LOGGER.debug("[OpSec] FABRIC MODE - Filtered {}: {} channels kept", path, filtered.size());
                ci.cancel();
                if (!filtered.isEmpty()) {
                    opsec$sending.set(true);
                    try {
                        connection.send(new ServerboundCustomPayloadPacket(
                            backrup.opsecv2.protection.RawRegisterPayload.of(payloadId, filtered)));
                    } finally {
                        opsec$sending.set(false);
                    }
                }
                *///?}
                return;
            }

            if (MINECRAFT.equals(namespace) && MCO.equals(path)) {
                Opsec.LOGGER.debug("[OpSec] Blocking minecraft:mco to match stock Fabric");
                ci.cancel();
                return;
            }
            
            // Everything else gates on isWhitelistedChannel, incl. minecraft: masquerading mods
            // (e.g. fancymenu_packet_bridge) — never short-circuit minecraft: to allow.
            if (ModRegistry.isWhitelistedChannel(payloadId)) {
                return;
            }

            Opsec.LOGGER.debug("[OpSec] FABRIC MODE - Blocking mod channel: {}", payloadId);
            ci.cancel();
            return;
        }
        //?}
    }


    //? if >=1.20.5 {
    @Unique
    private void opsec$handleMinecraftRegisterForFabric(RegistrationPayload original, CallbackInfo ci, Connection connection) {
        //? if >=1.21.11 {
        /*List<Identifier> originalChannels = original.channels();*/
        //?} else {
        List<ResourceLocation> originalChannels = original.channels();
        //?}
        
        // Track ALL channels before filtering - this is what the server would see
        opsec$trackAllChannels(originalChannels);
        
        // Use ModRegistry.isWhitelistedChannel which handles:
        // - minecraft:* channels
        // - Whitelisted mod channels (including fabric API modules via DEFAULT_FABRIC_MODS)
        //? if >=1.21.11 {
        /*List<Identifier> filteredChannels = originalChannels.stream()*/
        //?} else {
        List<ResourceLocation> filteredChannels = originalChannels.stream()
        //?}
            .filter(ModRegistry::isWhitelistedChannel)
            .toList();
        
        Opsec.LOGGER.debug("[OpSec] FABRIC MODE - Filtered channels: {} -> {}", 
            originalChannels.size(), filteredChannels.size());
        
        ci.cancel();
        
        if (filteredChannels.isEmpty()) {
            return;
        }
        
        RegistrationPayload filteredPayload = opsec$createRegistrationPayload(original, new ArrayList<>(filteredChannels));
        if (filteredPayload == null) {
            Opsec.LOGGER.error("[OpSec] Could not create filtered RegistrationPayload");
            return;
        }
        
        opsec$sending.set(true);
        try {
            connection.send(new ServerboundCustomPayloadPacket(filteredPayload));
        } finally {
            opsec$sending.set(false);
        }
    }
    //?}

    @Unique
    private static boolean opsec$isVanillaSpoofing() {
        OpsecConfig config = OpsecConfig.getInstance();
        return config.shouldSpoofChannels() && config.getSettings().isVanillaMode();
    }

    /**
     * Track ALL channels from the minecraft:register packet.
     * This is the authoritative source - exactly what the server would see.
     */
    @Unique
    //? if >=1.21.11 {
    /*private void opsec$trackAllChannels(List<Identifier> channels) {*/
    //?} else {
    private void opsec$trackAllChannels(List<ResourceLocation> channels) {
    //?}
        opsec$trackChannelsFromPayload(channels);
    }

    //? if <1.20.2 {
    /*// Parse a 1.20.1 minecraft:register/unregister payload — null-byte-separated
    // raw UTF-8 channel IDs. Read non-destructively so the source packet still
    // serializes correctly if we let it through.
    @Unique
    private static List<ResourceLocation> opsec$readRegisterPayload(net.minecraft.network.FriendlyByteBuf data) {
        int readable = data.readableBytes();
        if (readable <= 0) return java.util.Collections.emptyList();
        byte[] bytes = new byte[readable];
        data.getBytes(data.readerIndex(), bytes);
        String joined = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        List<ResourceLocation> result = new ArrayList<>();
        for (String token : joined.split("\0")) {
            if (token.isEmpty()) continue;
            ResourceLocation parsed = ResourceLocation.tryParse(token);
            if (parsed != null) result.add(parsed);
        }
        return result;
    }

    @Unique
    private static net.minecraft.network.FriendlyByteBuf opsec$writeRegisterPayload(List<ResourceLocation> channels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < channels.size(); i++) {
            if (i > 0) sb.append('\0');
            sb.append(channels.get(i).toString());
        }
        byte[] bytes = sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        net.minecraft.network.FriendlyByteBuf buf =
            new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer(bytes.length));
        buf.writeBytes(bytes);
        return buf;
    }
    *///?}
    
    /**
     * Static method to track channels - can be called from both instance and static contexts.
     */
    @Unique
    //? if >=1.21.11 {
    /*private static void opsec$trackChannelsFromPayload(List<Identifier> channels) {*/
    //?} else {
    private static void opsec$trackChannelsFromPayload(List<ResourceLocation> channels) {
    //?}
        if (channels == null || channels.isEmpty()) return;
        Opsec.LOGGER.debug("[OpSec] Tracking {} channels from minecraft:register packet", channels.size());
        //? if >=1.21.11 {
        /*for (Identifier channel : channels) {*/
        //?} else {
        for (ResourceLocation channel : channels) {
        //?}
            String namespace = channel.getNamespace();

            // Forge "common" alias is never a fingerprint.
            if ("c".equals(namespace)) {
                continue;
            }

            // Attribute mods masquerading under minecraft: (e.g. fancymenu_packet_bridge) by path.
            if ("minecraft".equals(namespace)) {
                String owner = ModRegistry.resolveOwningModForChannel(namespace, channel.getPath());
                if (owner != null) {
                    ModRegistry.recordChannel(owner, channel);
                }
                continue;
            }

            // Resolve namespace to actual mod ID(s).
            // NOTE: Do NOT use ModIdResolver.getModIdFromStacktrace() here -- this runs during
            // packet processing, not mod registration, so the stack trace would show Netty/MC/OpSec
            // frames, not the registering mod's frames.
            Set<String> resolvedModIds = ModRegistry.resolveModIdsForNamespace(namespace);
            if (!resolvedModIds.isEmpty()) {
                for (String modId : resolvedModIds) {
                    ModRegistry.recordChannel(modId, channel);
                }
            } else {
                // Fall back to namespace as mod ID (backwards compat)
                ModRegistry.recordChannel(namespace, channel);
            }
        }
    }
    
    //? if >=1.20.5 {
    @Unique
    //? if >=1.21.11 {
    /*private static RegistrationPayload opsec$createRegistrationPayload(RegistrationPayload original, List<Identifier> channels) {*/
    //?} else {
    private static RegistrationPayload opsec$createRegistrationPayload(RegistrationPayload original, List<ResourceLocation> channels) {
    //?}
        try {
            for (Constructor<?> constructor : RegistrationPayload.class.getDeclaredConstructors()) {
                if (constructor.getParameterCount() == 2) {
                    constructor.setAccessible(true);
                    try {
                        //? if >=26.1 {
                        /*return (RegistrationPayload) constructor.newInstance(original.type(), channels);*/
                        //?} else {
                        return (RegistrationPayload) constructor.newInstance(original.id(), channels);
                        //?}
                    } catch (Exception e1) {
                        try {
                            //? if >=26.1 {
                            /*return (RegistrationPayload) constructor.newInstance(channels, original.type());*/
                            //?} else {
                            return (RegistrationPayload) constructor.newInstance(channels, original.id());
                            //?}
                        } catch (Exception e2) {
                            Opsec.LOGGER.debug("[OpSec] Failed parameter order attempt: {}", e2.getMessage());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Opsec.LOGGER.error("[OpSec] Failed to create RegistrationPayload: {}", e.getMessage(), e);
        }
        Opsec.LOGGER.warn("[OpSec] Unable to create RegistrationPayload - no compatible constructor found");
        return null;
    }
    //?}
}
