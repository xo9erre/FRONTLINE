package fr.fallenlegion.net;

import fr.fallenlegion.Chat;
import fr.fallenlegion.Trims;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Trims d'armure : demande de l'etat (slot = -1) ou choix d'un motif/materiau pour une piece ("*" = toutes). */
public class C2STrims {
    private final int slot;
    private final String piece;
    private final String pattern;
    private final String material;

    public C2STrims(int slot, String piece, String pattern, String material) {
        this.slot = slot;
        this.piece = piece == null ? "" : piece;
        this.pattern = pattern == null ? "" : pattern;
        this.material = material == null ? "" : material;
    }

    public static C2STrims request() {
        return new C2STrims(-1, "", "", "");
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(slot);
        b.writeUtf(piece, 8);
        b.writeUtf(pattern, 64);
        b.writeUtf(material, 64);
    }

    public static C2STrims decode(FriendlyByteBuf b) {
        return new C2STrims(b.readVarInt(), b.readUtf(8), b.readUtf(64), b.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            if (slot >= 0) {
                String err = Trims.set(p, slot, piece, pattern, material);
                if (err != null) {
                    Chat.send(p, Chat.Tag.DEBLOCAGE, err);
                }
            }
            Trims.sync(p);
        }
        ctx.get().setPacketHandled(true);
    }
}
