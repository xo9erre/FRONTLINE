package fr.frontlinemain;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Palier "tenu" d'un joueur. On monte des qu'on atteint un seuil ; on ne redescend que si on passe
 * sous le seuil du palier tenu moins une marge (rankProtection x la marche precedente). Evite de
 * perdre son rang, et donc ses recompenses, pour une seule mort.
 */
public final class Ranks {
    private Ranks() {
    }

    public static int held(StatsStore.PlayerStats p) {
        if (p == null) {
            return 0;
        }
        BrConfig cfg = BrConfig.get();
        int[] t = cfg.rankThresholds();
        int idx = cfg.rankIndex(p.points);
        if (p.rankHeld == null || idx >= p.rankHeld) {
            return idx;
        }
        int stored = Math.max(0, Math.min(t.length - 1, p.rankHeld));
        if (stored <= idx) {
            return idx;
        }
        int step = stored > 0 ? t[stored] - t[stored - 1] : 0;
        int floor = t[stored] - (int) Math.round(step * Math.max(0, Math.min(1, cfg.rankProtection)));
        return p.points >= floor ? stored : idx;
    }

    public static int held(UUID uuid) {
        return held(StatsStore.peek(uuid));
    }

    /** A appeler apres un changement de points : {palier avant, palier apres}. */
    public static int[] apply(StatsStore.PlayerStats p, int newPoints) {
        int before = held(p);
        p.rankHeld = before;
        p.points = newPoints;
        int after = held(p);
        p.rankHeld = after;
        if (p.seasonBest == null || after > p.seasonBest) {
            p.seasonBest = after;
        }
        return new int[]{before, after};
    }

    /** Position au classement (1 = premier), 0 si pas classe. */
    public static int topPosition(UUID uuid) {
        List<Map.Entry<String, StatsStore.PlayerStats>> board = StatsStore.leaderboard();
        String key = uuid.toString();
        for (int i = 0; i < board.size(); i++) {
            if (board.get(i).getKey().equals(key)) {
                return i + 1;
            }
        }
        return 0;
    }

    public static String name(StatsStore.PlayerStats p) {
        return BrConfig.get().rankName(held(p));
    }
}
