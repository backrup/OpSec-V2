package backrup.opsecv2.mixin.client;

//? if >=1.20.3 && <1.20.5 {
/*import backrup.opsecv2.protection.OpsecComponentCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// 1.20.3-1.20.4: packet components are decoded on the netty thread, before PacketContext is
// set, so tag them here. Other versions are covered by ComponentSerializationMixin.
@Mixin(FriendlyByteBuf.class)
public class FriendlyByteBufMixin {

    @Inject(method = {"readComponent", "readComponentTrusted"}, at = @At("RETURN"))
    private void opsec$tagPacketComponent(CallbackInfoReturnable<Component> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.hasSingleplayerServer()) return;
        OpsecComponentCodec.markTree(cir.getReturnValue());
    }
}
*///?} else {
import net.minecraft.network.protocol.PacketUtils;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PacketUtils.class)
public class FriendlyByteBufMixin {
}
//?}
