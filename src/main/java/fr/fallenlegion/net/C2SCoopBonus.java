package fr.fallenlegion.net;

import fr.fallenlegion.CoopBonuses;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Survie : bonus choisi dans le menu a 3 cartes. */
public class C2SCoopBonus {
    public final String id;

    public C2SCoopBonus(String id) {
        this.id = id == null ? "" : id;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(id, 32);
    }

    public static C2SCoopBonus decode(FriendlyByteBuf b) {
        return new C2SCoopBonus(b.readUtf(32));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            CoopBonuses.choose(p, id);
        }
        ctx.get().setPacketHandled(true);
    }
}
