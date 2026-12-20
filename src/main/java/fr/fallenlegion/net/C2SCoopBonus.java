package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Survie, menu cartes + boutique : "card:ID", "buy:ARTICLE", "ready", "force" ou "open". */
public class C2SCoopBonus {
    public final String id;

    public C2SCoopBonus(String id) {
        this.id = id == null ? "" : id;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(id, 48);
    }

    public static C2SCoopBonus decode(FriendlyByteBuf b) {
        return new C2SCoopBonus(b.readUtf(48));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            fr.fallenlegion.SurvieShop.action(p, id);
        }
        ctx.get().setPacketHandled(true);
    }
}
