package backrup.opsecv2.protection;

//? if >=1.20.2 && <1.20.5 {
/*import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// Rebuilt minecraft:register/unregister body; Fabric has no typed RegistrationPayload before 1.20.5
public record RawRegisterPayload(ResourceLocation id, byte[] data) implements CustomPacketPayload {

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBytes(data);
    }

    public static List<ResourceLocation> readChannels(CustomPacketPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            payload.write(buf);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            List<ResourceLocation> result = new ArrayList<>();
            for (String token : new String(bytes, StandardCharsets.UTF_8).split("\0")) {
                ResourceLocation parsed = token.isEmpty() ? null : ResourceLocation.tryParse(token);
                if (parsed != null) result.add(parsed);
            }
            return result;
        } finally {
            buf.release();
        }
    }

    public static RawRegisterPayload of(ResourceLocation id, List<ResourceLocation> channels) {
        List<String> ids = new ArrayList<>(channels.size());
        for (ResourceLocation channel : channels) ids.add(channel.toString());
        return new RawRegisterPayload(id, String.join("\0", ids).getBytes(StandardCharsets.UTF_8));
    }
}
*///?}
