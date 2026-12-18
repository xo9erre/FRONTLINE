package fr.fallenlegion.net;

import fr.fallenlegion.SeasonPass;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu PASSE : demande de l'etat du passe de saison. */
public class C2SPass {
    public C2SPass() {
    }

    public void encode(FriendlyByteBuf b) {
    }

    public static C2SPass decode(FriendlyByteBuf b) {
        return new C2SPass();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            SeasonPass.send(p);
        }
        ctx.get().setPacketHandled(true);
    }
}
