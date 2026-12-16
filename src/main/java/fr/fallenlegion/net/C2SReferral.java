package fr.fallenlegion.net;

import fr.fallenlegion.Referrals;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu PARRAINAGE : demande de l'etat (code vide) ou saisie du code d'un parrain. */
public class C2SReferral {
    private final String code;

    public C2SReferral(String code) {
        this.code = code == null ? "" : code;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(code.length() > 24 ? code.substring(0, 24) : code, 24);
    }

    public static C2SReferral decode(FriendlyByteBuf b) {
        return new C2SReferral(b.readUtf(24));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            if (code.isBlank()) {
                Referrals.sendMenu(p, null, false);
            } else {
                String err = Referrals.submit(p, code);
                Referrals.sendMenu(p, err == null ? "Code accepté." : err, err == null);
            }
        }
        ctx.get().setPacketHandled(true);
    }
}
