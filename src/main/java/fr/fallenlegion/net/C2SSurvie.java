package fr.fallenlegion.net;

import fr.fallenlegion.SurvieLobby;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu SURVIE : action du joueur (open, create, join, diff, buy) et son argument. */
public class C2SSurvie {
    public final String action;
    public final String a;

    public C2SSurvie(String action, String a) {
        this.action = action == null ? "" : action;
        this.a = a == null ? "" : a;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(action, 16);
        buf.writeUtf(a, 64);
    }

    public static C2SSurvie decode(FriendlyByteBuf buf) {
        return new C2SSurvie(buf.readUtf(16), buf.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            SurvieLobby.handle(p, action, a);
        }
        ctx.get().setPacketHandled(true);
    }
}
