package fr.frontlinemain.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

public class C2SRequestStats {
    public void encode(FriendlyByteBuf buf) {
    }

    public static C2SRequestStats decode(FriendlyByteBuf buf) {
        return new C2SRequestStats();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            FlNetwork.sendTo(p, S2CStats.build(p));
        }
        ctx.get().setPacketHandled(true);
    }
}
