package fr.frontlinemain.net;

import fr.frontlinemain.RankedManager;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

public class C2SJoinRanked {
    public void encode(FriendlyByteBuf buf) {
    }

    public static C2SJoinRanked decode(FriendlyByteBuf buf) {
        return new C2SJoinRanked();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            RankedManager.joinRanked(p);
        }
        ctx.get().setPacketHandled(true);
    }
}
