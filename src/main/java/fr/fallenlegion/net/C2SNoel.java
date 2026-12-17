package fr.fallenlegion.net;

import fr.fallenlegion.Noel;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu du calendrier de Noel : 0 = demande de l'etat, 1 = ouvrir la case du jour, 2/3 = menu EVENEMENT (complet / rafraichi). */
public class C2SNoel {
    private final int action;

    public C2SNoel(int action) {
        this.action = action;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(action);
    }

    public static C2SNoel decode(FriendlyByteBuf b) {
        return new C2SNoel(b.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            if (action >= 2) {
                // 2 = menu EVENEMENT complet, 3 = rafraichissement.
                Noel.sendEvent(p, action == 2);
            } else {
                int revealed = action == 1 ? Noel.claim(p) : -1;
                Noel.sendMenu(p, false, revealed);
                if (revealed >= 0) {
                    Noel.sendEvent(p, false);
                }
            }
        }
        ctx.get().setPacketHandled(true);
    }
}
