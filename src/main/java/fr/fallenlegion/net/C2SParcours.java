package fr.fallenlegion.net;

import fr.fallenlegion.Parcours;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu PARCOURS : open ou play. */
public class C2SParcours {
    public final String action;

    public C2SParcours(String action) {
        this.action = action == null ? "" : action;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(action, 16);
    }

    public static C2SParcours decode(FriendlyByteBuf buf) {
        return new C2SParcours(buf.readUtf(16));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            Parcours.handle(p, action);
        }
        ctx.get().setPacketHandled(true);
    }
}
