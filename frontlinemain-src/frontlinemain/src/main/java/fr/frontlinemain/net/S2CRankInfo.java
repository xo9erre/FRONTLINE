package fr.frontlinemain.net;

import fr.frontlinemain.BrConfig;
import fr.frontlinemain.RankView;
import fr.frontlinemain.Ranks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Noms des paliers + palier tenu + position au classement du joueur (pour les recompenses). */
public class S2CRankInfo {
    public final List<String> paliers;
    public final int divisions;
    public final int held;
    public final int top;

    public S2CRankInfo(List<String> paliers, int divisions, int held, int top) {
        this.paliers = paliers;
        this.divisions = divisions;
        this.held = held;
        this.top = top;
    }

    public static S2CRankInfo build(ServerPlayer player) {
        BrConfig cfg = BrConfig.get();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < cfg.rankThresholds().length; i++) {
            names.add(cfg.rankName(i));
        }
        return new S2CRankInfo(names, cfg.divisions(), Ranks.held(player.getUUID()), Ranks.topPosition(player.getUUID()));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(paliers.size());
        for (String s : paliers) {
            buf.writeUtf(s);
        }
        buf.writeVarInt(divisions);
        buf.writeVarInt(held);
        buf.writeVarInt(top);
    }

    public static S2CRankInfo decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            names.add(buf.readUtf());
        }
        return new S2CRankInfo(names, buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        RankView.paliers = paliers;
        RankView.divisions = divisions;
        RankView.held = held;
        RankView.top = top;
        ctx.get().setPacketHandled(true);
    }
}
