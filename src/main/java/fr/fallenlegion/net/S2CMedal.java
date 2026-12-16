package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Medaille obtenue (nom affiche, XP gagnee, couleur RGB). */
public class S2CMedal {
    public final String name;
    public final int xp;
    public final int color;

    public S2CMedal(String name, int xp, int color) {
        this.name = name;
        this.xp = xp;
        this.color = color;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(name, 64);
        buf.writeVarInt(xp);
        buf.writeInt(color);
    }

    public static S2CMedal decode(FriendlyByteBuf buf) {
        return new S2CMedal(buf.readUtf(64), buf.readVarInt(), buf.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.MedalHud.add(name, xp, color));
        ctx.get().setPacketHandled(true);
    }
}
