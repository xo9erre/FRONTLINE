package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Etat de l'event de Noel pour le menu EVENEMENT et le suivi en partie : points, classement,
 * defis de Noel du jour. full = avec la vitrine (recompenses du classement, series, caisse de Noel, bareme).
 */
public class S2CEvent {
    public record Entry(String name, int points) {
    }

    public record Challenge(String text, int progress, int target, int xp) {
    }

    public record Reward(String title, String icon, List<String> lines) {
        void write(FriendlyByteBuf b) {
            b.writeUtf(title, 128);
            b.writeUtf(icon, 256);
            b.writeVarInt(lines.size());
            for (String l : lines) {
                b.writeUtf(l, 256);
            }
        }

        static Reward read(FriendlyByteBuf b) {
            String t = b.readUtf(128);
            String i = b.readUtf(256);
            int n = Math.min(b.readVarInt(), 16);
            List<String> l = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                l.add(b.readUtf(256));
            }
            return new Reward(t, i, l);
        }
    }

    public final boolean active;
    public final String daysLeft;
    public final String resetIn;
    public final int opened;
    public final int total;
    public final boolean openedToday;
    public final int myPoints;
    /** 0 = pas encore classe. */
    public final int rank;
    public final int players;
    public final List<Entry> top;
    public final List<Challenge> challenges;
    public boolean full;
    public List<Reward> rewards = new ArrayList<>();
    public List<Reward> streaks = new ArrayList<>();
    public List<S2CCrates.Loot> loots = new ArrayList<>();
    public List<String> pointRules = new ArrayList<>();

    public S2CEvent(boolean active, String daysLeft, String resetIn, int opened, int total, boolean openedToday, int myPoints,
                    int rank, int players, List<Entry> top, List<Challenge> challenges) {
        this.active = active;
        this.daysLeft = daysLeft;
        this.resetIn = resetIn;
        this.opened = opened;
        this.total = total;
        this.openedToday = openedToday;
        this.myPoints = myPoints;
        this.rank = rank;
        this.players = players;
        this.top = top;
        this.challenges = challenges;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(active);
        b.writeUtf(daysLeft, 32);
        b.writeUtf(resetIn, 32);
        b.writeVarInt(opened);
        b.writeVarInt(total);
        b.writeBoolean(openedToday);
        b.writeVarInt(myPoints);
        b.writeVarInt(rank);
        b.writeVarInt(players);
        b.writeVarInt(top.size());
        for (Entry e : top) {
            b.writeUtf(e.name, 64);
            b.writeVarInt(e.points);
        }
        b.writeVarInt(challenges.size());
        for (Challenge c : challenges) {
            b.writeUtf(c.text, 128);
            b.writeVarInt(c.progress);
            b.writeVarInt(c.target);
            b.writeVarInt(c.xp);
        }
        b.writeBoolean(full);
        if (!full) {
            return;
        }
        b.writeVarInt(rewards.size());
        rewards.forEach(r -> r.write(b));
        b.writeVarInt(streaks.size());
        streaks.forEach(r -> r.write(b));
        b.writeVarInt(loots.size());
        loots.forEach(l -> l.write(b));
        b.writeVarInt(pointRules.size());
        pointRules.forEach(s -> b.writeUtf(s, 128));
    }

    public static S2CEvent decode(FriendlyByteBuf b) {
        boolean active = b.readBoolean();
        String left = b.readUtf(32);
        String reset = b.readUtf(32);
        int opened = b.readVarInt();
        int total = b.readVarInt();
        boolean today = b.readBoolean();
        int pts = b.readVarInt();
        int rank = b.readVarInt();
        int players = b.readVarInt();
        int n = Math.min(b.readVarInt(), 32);
        List<Entry> top = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            top.add(new Entry(b.readUtf(64), b.readVarInt()));
        }
        n = Math.min(b.readVarInt(), 16);
        List<Challenge> ch = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ch.add(new Challenge(b.readUtf(128), b.readVarInt(), b.readVarInt(), b.readVarInt()));
        }
        S2CEvent m = new S2CEvent(active, left, reset, opened, total, today, pts, rank, players, top, ch);
        m.full = b.readBoolean();
        if (m.full) {
            n = Math.min(b.readVarInt(), 16);
            for (int i = 0; i < n; i++) {
                m.rewards.add(Reward.read(b));
            }
            n = Math.min(b.readVarInt(), 16);
            for (int i = 0; i < n; i++) {
                m.streaks.add(Reward.read(b));
            }
            n = Math.min(b.readVarInt(), 128);
            for (int i = 0; i < n; i++) {
                m.loots.add(S2CCrates.Loot.read(b));
            }
            n = Math.min(b.readVarInt(), 16);
            for (int i = 0; i < n; i++) {
                m.pointRules.add(b.readUtf(128));
            }
        }
        return m;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.EventScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
