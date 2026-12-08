package backrup.opsecv2.mixin.client;

import backrup.opsecv2.config.OpsecConfig;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Sends a default locale and skin-part mask when Normalize Client Settings is on. Both are
 * stable per player and can link alts; view distance, main hand and chat settings are left
 * alone since the server relies on them.
 */
@Mixin(Options.class)
public class ClientInformationMixin {

    //? if >=1.21.2 {
    @Unique private static final String OPSEC_TARGET = "Lnet/minecraft/server/level/ClientInformation;<init>(Ljava/lang/String;ILnet/minecraft/world/entity/player/ChatVisiblity;ZILnet/minecraft/world/entity/HumanoidArm;ZZLnet/minecraft/server/level/ParticleStatus;)V";
    //?} elif >=1.20.2 {
    /*@Unique private static final String OPSEC_TARGET = "Lnet/minecraft/server/level/ClientInformation;<init>(Ljava/lang/String;ILnet/minecraft/world/entity/player/ChatVisiblity;ZILnet/minecraft/world/entity/HumanoidArm;ZZ)V";*/
    //?} else {
    /*@Unique private static final String OPSEC_TARGET = "Lnet/minecraft/network/protocol/game/ServerboundClientInformationPacket;<init>(Ljava/lang/String;ILnet/minecraft/world/entity/player/ChatVisiblity;ZILnet/minecraft/world/entity/HumanoidArm;ZZ)V";*/
    //?}

    //? if >=1.20.2 {
    @ModifyArg(method = "buildPlayerInformation", at = @At(value = "INVOKE", target = OPSEC_TARGET), index = 0)
    //?} else {
    /*@ModifyArg(method = "broadcastOptions", at = @At(value = "INVOKE", target = OPSEC_TARGET), index = 0)*/
    //?}
    private String opsec$normalizeLanguage(String language) {
        return OpsecConfig.getInstance().getSettings().isNormalizeClientInfo() ? "en_us" : language;
    }

    //? if >=1.20.2 {
    @ModifyArg(method = "buildPlayerInformation", at = @At(value = "INVOKE", target = OPSEC_TARGET), index = 4)
    //?} else {
    /*@ModifyArg(method = "broadcastOptions", at = @At(value = "INVOKE", target = OPSEC_TARGET), index = 4)*/
    //?}
    private int opsec$normalizeModelParts(int modelCustomisation) {
        // 0x7F = every skin layer shown, the default
        return OpsecConfig.getInstance().getSettings().isNormalizeClientInfo() ? 0x7F : modelCustomisation;
    }
}
