package fr.fallenlegion.net;

import fr.fallenlegion.PlayMenu;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu PLAY : open, ou join avec la carte et le mode choisis. */
public class C2SPlay {
    public final String action;
    public final String map;
    public final String mode;

    public C2SPlay(String action, String map, String mode) {
        this.action = action == null ? "" : action;
        this.map = map == null ? "" : map;
        this.mode = mode == null ? "" : mode;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(action, 16);
        buf.writeUtf(map, 64);
        buf.writeUtf(mode, 32);
    }

    public static C2SPlay decode(FriendlyByteBuf buf) {
        return new C2SPlay(buf.readUtf(16), buf.readUtf(64), buf.readUtf(32));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                PlayMenu.handle(p, action, map, mode);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
