package fr.frontlinemain.net;

import fr.frontlinemain.CaseBridge;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu des caisses : demande de l'etat (open = false) ou ouverture d'une caisse. */
public class C2SCrates {
    private final boolean open;
    private final String caseId;

    public C2SCrates(boolean open, String caseId) {
        this.open = open;
        this.caseId = caseId == null ? "" : caseId;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(open);
        b.writeUtf(caseId, 64);
    }

    public static C2SCrates decode(FriendlyByteBuf b) {
        return new C2SCrates(b.readBoolean(), b.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            if (open) {
                CaseBridge.open(p, caseId);
            } else {
                CaseBridge.sync(p, false);
            }
        }
        ctx.get().setPacketHandled(true);
    }
}
