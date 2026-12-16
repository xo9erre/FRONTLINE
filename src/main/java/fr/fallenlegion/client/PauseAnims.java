package fr.fallenlegion.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Animations de fond du menu Echap. "glitch" est offerte ; les autres se debloquent en caisse
 * (lot "anim", deblocage "anim:<id>") et se choisissent dans le menu HUD.
 */
@OnlyIn(Dist.CLIENT)
public final class PauseAnims {
    private PauseAnims() {
    }

    public static final String[] IDS = {"glitch", "radar", "braises", "douilles", "aucune"};
    private static final String[] NAMES = {"Glitch", "Scan radar", "Braises", "Pluie de douilles", "Aucune"};
    private static final Set<String> UNLOCKED = new HashSet<>(Set.of("glitch", "aucune"));

    public static void setUnlocked(List<String> ids) {
        UNLOCKED.clear();
        UNLOCKED.add("glitch");
        UNLOCKED.add("aucune");
        UNLOCKED.addAll(ids);
    }

    public static String name(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return NAMES[i] + (UNLOCKED.contains(id) ? "" : " (verrouillée)");
            }
        }
        return "Glitch";
    }

    /** Animation suivante parmi celles debloquees. */
    public static String next(String cur) {
        int start = 0;
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(cur)) {
                start = i;
            }
        }
        for (int k = 1; k <= IDS.length; k++) {
            String id = IDS[(start + k) % IDS.length];
            if (UNLOCKED.contains(id)) {
                return id;
            }
        }
        return "glitch";
    }

    // ------------------------------------------------------------------ rendu

    private static final Random RNG = new Random();
    private static long last;
    private static final List<float[]> PARTS = new ArrayList<>();
    private static String partsFor = "";

    /** Dessine l'animation choisie dans le panneau (0,0)-(w,h). */
    public static void render(GuiGraphics g, int w, int h) {
        String id = ClientSettings.get().pauseAnim;
        if (!UNLOCKED.contains(id)) {
            id = "glitch";
        }
        long now = System.currentTimeMillis();
        float dt = last == 0 ? 0.016f : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        if (!id.equals(partsFor)) {
            PARTS.clear();
            partsFor = id;
        }
        float t = (now % 1_000_000L) / 1000f;
        g.enableScissor(0, 0, w, h);
        switch (id) {
            case "radar" -> radar(g, w, h, t, dt);
            case "braises" -> embers(g, w, h, dt);
            case "douilles" -> shells(g, w, h, dt);
            case "aucune" -> {
            }
            default -> glitch(g, w, h, t);
        }
        g.disableScissor();
    }

    private static void glitch(GuiGraphics g, int w, int h, float t) {
        // Bandes lumineuses qui descendent.
        for (int i = 0; i < 3; i++) {
            float y = ((t * (40 + i * 25) + i * 137) % (h + 60)) - 30;
            int a = 0x18 + i * 6;
            g.fill(0, (int) y, w, (int) y + 2 + i, (a << 24) | 0xFFAA00);
        }
        // Lignes de balayage.
        for (int y = 0; y < h; y += 3) {
            g.fill(0, y, w, y + 1, 0x08FFFFFF);
        }
        // Flash RGB de temps en temps.
        float phase = t % 4f;
        if (phase < 0.18f) {
            RNG.setSeed((long) (t * 20));
            for (int i = 0; i < 5; i++) {
                int y = RNG.nextInt(Math.max(1, h));
                int hh = 2 + RNG.nextInt(6);
                int off = RNG.nextInt(9) - 4;
                g.fill(Math.max(0, off), y, w + off, y + hh, 0x40FF2050);
                g.fill(Math.max(0, -off), y + 1, w - off, y + hh + 1, 0x4020E0FF);
            }
        }
    }

    private static void radar(GuiGraphics g, int w, int h, float t, float dt) {
        // En haut a droite du panneau, a cote du titre (ne passe pas derriere les boutons).
        int r = 30;
        int cx = w - r - 10;
        int cy = r + 12;
        for (int ring = 1; ring <= 3; ring++) {
            int rr = r * ring / 3;
            for (int i = 0; i < 90; i++) {
                double a = i * Math.PI * 2 / 90;
                int x = cx + (int) Math.round(Math.cos(a) * rr);
                int y = cy + (int) Math.round(Math.sin(a) * rr);
                g.fill(x, y, x + 1, y + 1, 0x5040FF80);
            }
        }
        g.fill(cx - r, cy, cx + r, cy + 1, 0x2040FF80);
        g.fill(cx, cy - r, cx + 1, cy + r, 0x2040FF80);
        double sweep = (t * 1.6) % (Math.PI * 2);
        for (int k = 0; k < 14; k++) {
            double a = sweep - k * 0.05;
            int alpha = Math.max(0, 0x90 - k * 9);
            for (int d = 2; d < r; d += 2) {
                int x = cx + (int) Math.round(Math.cos(a) * d);
                int y = cy + (int) Math.round(Math.sin(a) * d);
                g.fill(x, y, x + 1, y + 1, (alpha << 24) | 0x40FF80);
            }
        }
        // Points : apparaissent quand le balayage passe, puis s'eteignent.
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 6; i++) {
                PARTS.add(new float[]{(float) (RNG.nextDouble() * Math.PI * 2), RNG.nextFloat() * (r - 8) + 6, 0});
            }
        }
        for (float[] p : PARTS) {
            double diff = Mth.positiveModulo(sweep - p[0], Math.PI * 2);
            if (diff < 0.08) {
                p[2] = 1f;
            }
            p[2] = Math.max(0, p[2] - dt * 0.5f);
            if (p[2] > 0) {
                int x = cx + (int) Math.round(Math.cos(p[0]) * p[1]);
                int y = cy + (int) Math.round(Math.sin(p[0]) * p[1]);
                int a = (int) (p[2] * 255);
                g.fill(x - 1, y - 1, x + 2, y + 2, (a << 24) | 0xFF4040);
            }
        }
    }

    private static void embers(GuiGraphics g, int w, int h, float dt) {
        if (PARTS.size() < 70 && RNG.nextFloat() < 0.6f) {
            // x, y, vy, vie, taille
            PARTS.add(new float[]{RNG.nextFloat() * w, h + 2, -(12 + RNG.nextFloat() * 30), 1f, 1 + RNG.nextInt(2)});
        }
        // Lueur au bas du panneau.
        g.fillGradient(0, h - 90, w, h, 0x00FF5A1F, 0x40FF5A1F);
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            p[1] += p[2] * dt;
            p[0] += (float) Math.sin(p[1] * 0.05f) * 6 * dt;
            p[3] -= dt * 0.22f;
            if (p[3] <= 0 || p[1] < -4) {
                it.remove();
                continue;
            }
            int a = (int) (Math.min(1f, p[3]) * 230);
            int col = p[3] > 0.6f ? 0xFFC040 : 0xFF6A20;
            int s = (int) p[4];
            g.fill((int) p[0], (int) p[1], (int) p[0] + s, (int) p[1] + s, (a << 24) | col);
        }
    }

    private static void shells(GuiGraphics g, int w, int h, float dt) {
        if (PARTS.size() < 40 && RNG.nextFloat() < 0.25f) {
            // x, y, vx, vy, rebonds, angle(0/1)
            PARTS.add(new float[]{RNG.nextFloat() * w, -6, (RNG.nextFloat() - 0.5f) * 30, 20 + RNG.nextFloat() * 40, 0, RNG.nextInt(2)});
        }
        int floor = h - 6;
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            p[3] += 220 * dt;
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            if (p[1] >= floor) {
                p[1] = floor;
                p[3] = -p[3] * 0.35f;
                p[2] *= 0.6f;
                p[4]++;
                p[5] = 1 - p[5];
            }
            if (p[4] > 3 || p[0] < -6 || p[0] > w + 6) {
                it.remove();
                continue;
            }
            int x = (int) p[0];
            int y = (int) p[1];
            if (p[5] == 0) {
                g.fill(x, y, x + 2, y + 5, 0xD0D4A24C);
                g.fill(x, y, x + 2, y + 1, 0xD0F0D080);
            } else {
                g.fill(x, y, x + 5, y + 2, 0xD0D4A24C);
                g.fill(x, y, x + 1, y + 2, 0xD0F0D080);
            }
        }
    }
}
