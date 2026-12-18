package fr.fallenlegion.net;

import fr.fallenlegion.Clans;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu CLAN : action du joueur (open, create, invite, accept, decline, leave, kick, lead, disband, chat). */
public class C2SClan {
    public final String action;
    public final String a;
    public final String b;

    public C2SClan(String action, String a, String b) {
        this.action = action == null ? "" : action;
        this.a = a == null ? "" : a;
        this.b = b == null ? "" : b;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(action, 16);
        buf.writeUtf(a, 64);
        buf.writeUtf(b, 256);
    }

    public static C2SClan decode(FriendlyByteBuf buf) {
        return new C2SClan(buf.readUtf(16), buf.readUtf(64), buf.readUtf(256));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            Clans.handle(p, action, a, b);
        }
        ctx.get().setPacketHandled(true);
    }
}
