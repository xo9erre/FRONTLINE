package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Radar : entites a mettre en surbrillance pour ce joueur seulement, pendant {@code ticks}. */
public class S2CGlow {
    public final int[] ids;
    public final int ticks;

    public S2CGlow(int[] ids, int ticks) {
        this.ids = ids;
        this.ticks = ticks;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarIntArray(ids);
        buf.writeVarInt(ticks);
    }

    public static S2CGlow decode(FriendlyByteBuf buf) {
        return new S2CGlow(buf.readVarIntArray(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.GlowState.set(ids, ticks));
        ctx.get().setPacketHandled(true);
    }
}
