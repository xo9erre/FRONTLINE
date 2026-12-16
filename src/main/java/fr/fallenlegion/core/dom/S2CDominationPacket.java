package fr.fallenlegion.core.dom;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat de la domination envoye a chaque joueur du match (points, scores, equipe). */
public class S2CDominationPacket {

    /** Un point tel que le client le voit. */
    public static class PointInfo {
        public final String name;
        public final String dimension;
        public final int x;
        public final int y;
        public final int z;
        public final int radius;
        /** 0 = neutre, 1 = rouge, 2 = bleu. */
        public final int owner;
        /** Progression de capture x1000 : +1000 = tout rouge, -1000 = tout bleu. */
        public final int progress;
        public final boolean contested;

        public PointInfo(String name, String dimension, int x, int y, int z, int radius, int owner, int progress, boolean contested) {
            this.name = name;
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.owner = owner;
            this.progress = progress;
            this.contested = contested;
        }
    }

    public final boolean active;
    /** 0 = rouge, 1 = bleu. */
    public final int myTeam;
    public final int redScore;
    public final int blueScore;
    public final int scoreLimit;
    public final List<PointInfo> points;

    public S2CDominationPacket(boolean active, int myTeam, int redScore, int blueScore, int scoreLimit, List<PointInfo> points) {
        this.active = active;
        this.myTeam = myTeam;
        this.redScore = redScore;
        this.blueScore = blueScore;
        this.scoreLimit = scoreLimit;
        this.points = points;
    }

    public static void encode(S2CDominationPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.active ? 1 : 0);
        buf.writeInt(msg.myTeam);
        buf.writeInt(msg.redScore);
        buf.writeInt(msg.blueScore);
        buf.writeInt(msg.scoreLimit);
        buf.writeInt(msg.points.size());
        for (PointInfo p : msg.points) {
            buf.writeUtf(p.name);
            buf.writeUtf(p.dimension);
            buf.writeInt(p.x);
            buf.writeInt(p.y);
            buf.writeInt(p.z);
            buf.writeInt(p.radius);
            buf.writeInt(p.owner);
            buf.writeInt(p.progress);
            buf.writeInt(p.contested ? 1 : 0);
        }
    }

    public static S2CDominationPacket decode(FriendlyByteBuf buf) {
        boolean active = buf.readInt() == 1;
        int myTeam = buf.readInt();
        int red = buf.readInt();
        int blue = buf.readInt();
        int limit = buf.readInt();
        int n = buf.readInt();
        List<PointInfo> points = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String name = buf.readUtf();
            String dim = buf.readUtf();
            int x = buf.readInt();
            int y = buf.readInt();
            int z = buf.readInt();
            int r = buf.readInt();
            int owner = buf.readInt();
            int progress = buf.readInt();
            boolean contested = buf.readInt() == 1;
            points.add(new PointInfo(name, dim, x, y, z, r, owner, progress, contested));
        }
        return new S2CDominationPacket(active, myTeam, red, blue, limit, points);
    }

    public static void handle(S2CDominationPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.core.dom.client.DomClientCache.update(msg)));
        ctx.get().setPacketHandled(true);
    }
}
