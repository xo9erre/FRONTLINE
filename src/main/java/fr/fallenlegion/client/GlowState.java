package fr.fallenlegion.client;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.client.Minecraft;

/**
 * Surbrillance du radar, cote client uniquement : seul le joueur qui a le radar voit ses ennemis
 * en contour rouge. Aucune donnee de l'entite n'est modifiee sur le serveur.
 */
public final class GlowState {
    private GlowState() {
    }

    public static final int COLOR = 0xFF3B3B;
    private static final Int2IntOpenHashMap UNTIL = new Int2IntOpenHashMap();
    /** Tick a partir duquel l'entite s'allume (radar pulse : quand l'onde l'atteint). */
    private static final Int2IntOpenHashMap FROM = new Int2IntOpenHashMap();

    private static int now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? 0 : mc.player.tickCount;
    }

    public static void set(int[] ids, int ticks) {
        UNTIL.clear();
        FROM.clear();
        int end = now() + ticks;
        for (int id : ids) {
            UNTIL.put(id, end);
        }
    }

    /** Allume l'entite dans {@code delay} ticks pour {@code ticks} ticks (sans eteindre les autres). */
    public static void reveal(int id, int delay, int ticks) {
        int start = now() + delay;
        int end = start + ticks;
        int old = UNTIL.getOrDefault(id, Integer.MIN_VALUE);
        if (old != Integer.MIN_VALUE && old >= now() && old - 400 <= now()) {
            // Deja allume : on prolonge sans faire clignoter.
            UNTIL.put(id, Math.max(old, end));
            return;
        }
        FROM.put(id, start);
        UNTIL.put(id, end);
    }

    public static boolean glowing(int id) {
        if (UNTIL.isEmpty()) {
            return false;
        }
        int end = UNTIL.getOrDefault(id, Integer.MIN_VALUE);
        if (end == Integer.MIN_VALUE) {
            return false;
        }
        if (now() > end || now() < end - 400) {
            UNTIL.remove(id);
            FROM.remove(id);
            return false;
        }
        return now() >= FROM.getOrDefault(id, Integer.MIN_VALUE);
    }
}
