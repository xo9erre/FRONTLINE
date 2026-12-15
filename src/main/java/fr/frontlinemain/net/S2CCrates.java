package fr.frontlinemain.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Menu des caisses : caisses (stock, contenu, chances) et infos des sources. */
public class S2CCrates {
    /** kind : 0 = XP / autre, 1 = arme, 2 = couteau. */
    public record Loot(String label, String tier, int rgb, byte kind, String id, String icon, double pct) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(label);
            b.writeUtf(tier);
            b.writeInt(rgb);
            b.writeByte(kind);
            b.writeUtf(id);
            b.writeUtf(icon);
            b.writeDouble(pct);
        }

        static Loot read(FriendlyByteBuf b) {
            return new Loot(b.readUtf(), b.readUtf(), b.readInt(), b.readByte(), b.readUtf(), b.readUtf(), b.readDouble());
        }
    }

    public record Case(String id, String name, int count, int rgb, List<Loot> loots) {
    }

    public final boolean open;
    public final boolean available;
    public final List<Case> cases;
    public final List<String> info;

    public S2CCrates(boolean open, boolean available, List<Case> cases, List<String> info) {
        this.open = open;
        this.available = available;
        this.cases = cases;
        this.info = info;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(open);
        b.writeBoolean(available);
        b.writeVarInt(cases.size());
        for (Case c : cases) {
            b.writeUtf(c.id());
            b.writeUtf(c.name());
            b.writeVarInt(c.count());
            b.writeInt(c.rgb());
            b.writeVarInt(c.loots().size());
            for (Loot l : c.loots()) {
                l.write(b);
            }
        }
        b.writeVarInt(info.size());
        for (String s : info) {
            b.writeUtf(s);
        }
    }

    public static S2CCrates decode(FriendlyByteBuf b) {
        boolean open = b.readBoolean();
        boolean avail = b.readBoolean();
        int n = b.readVarInt();
        List<Case> cases = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = b.readUtf();
            String name = b.readUtf();
            int count = b.readVarInt();
            int rgb = b.readInt();
            int m = b.readVarInt();
            List<Loot> loots = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                loots.add(Loot.read(b));
            }
            cases.add(new Case(id, name, count, rgb, loots));
        }
        int k = b.readVarInt();
        List<String> info = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            info.add(b.readUtf());
        }
        return new S2CCrates(open, avail, cases, info);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.frontlinemain.client.ClientCrates.onState(this));
        ctx.get().setPacketHandled(true);
    }
}
