package fr.fallenlegion.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Animations de fond du menu Echap. "relief" (lignes de niveau du menu principal) est offerte ; les autres se debloquent en caisse
 * (lot "anim", deblocage "anim:<id>") et se choisissent dans le menu HUD.
 */
@OnlyIn(Dist.CLIENT)
public final class PauseAnims {
    private PauseAnims() {
    }

    public static final String FREE = "relief";
    public static final String[] IDS = {"relief", "glitch", "radar", "braises", "douilles", "ravitaillement", "neige", "aurore", "cadeaux", "aucune"};
    private static final String[] NAMES = {"Relief", "Glitch", "Scan radar", "Braises", "Pluie de douilles", "Ravitaillement", "Chute de neige", "Aurore boréale", "Chute de cadeaux", "Aucune"};
    private static final Set<String> UNLOCKED = new HashSet<>(Set.of(FREE, "aucune"));

    public static void setUnlocked(List<String> ids) {
        UNLOCKED.clear();
        UNLOCKED.add(FREE);
        UNLOCKED.add("aucune");
        UNLOCKED.addAll(ids);
    }

    private static final String[] SOURCES = {"Offerte", "Caisse série 7 jours", "Caisse série 30 jours", "Caisse série 30 jours",
            "Caisse série 7 jours", "Caisse série 7 jours", "Event de Noël (calendrier, caisse de Noël)",
            "Event de Noël : top 1 du classement", "Event de Noël : top 3 du classement", "Offerte"};

    public static boolean unlocked(String id) {
        return UNLOCKED.contains(id);
    }

    /** Nom sans mention de verrou. */
    public static String label(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return NAMES[i];
            }
        }
        return id;
    }

    /** Ou l'obtenir. */
    public static String source(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return SOURCES[i];
            }
        }
        return "";
    }

    public static String name(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return NAMES[i] + (UNLOCKED.contains(id) ? "" : " (verrouillée)");
            }
        }
        return "Relief";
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
        return FREE;
    }

    // ------------------------------------------------------------------ rendu

    private static final Random RNG = new Random();
    private static long last;
    private static final List<float[]> PARTS = new ArrayList<>();
    private static String partsFor = "";
    private static int lastW;
    private static int lastH;

    /**
     * Dessine l'animation choisie sur tout l'ecran (0,0)-(w,h). panelW = largeur du panneau de boutons
     * (le centre visuel est a droite de celui-ci). Vide la profondeur a la fin : le panneau passe devant.
     */
    public static void render(GuiGraphics g, int w, int h, int panelW) {
        String id = ClientSettings.get().pauseAnim;
        if (!UNLOCKED.contains(id)) {
            id = FREE;
        }
        long now = System.currentTimeMillis();
        float dt = last == 0 || now - last > 500 ? 0.016f : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        if (!id.equals(partsFor) || w != lastW || h != lastH) {
            PARTS.clear();
            partsFor = id;
            lastW = w;
            lastH = h;
        }
        float t = (now % 1_000_000L) / 1000f;
        if (!"aucune".equals(id)) {
            // Fond noir opaque sous toutes les animations : le jeu ne transparait plus derriere.
            g.fill(0, 0, w, h, 0xFF000000);
        }
        switch (id) {
            case "radar" -> radar(g, w, h, panelW, t, dt);
            case "braises" -> embers(g, w, h, t, dt);
            case "douilles" -> shells(g, w, h, dt);
            case "ravitaillement" -> ammoBoxes(g, w, h, dt);
            case "neige" -> snow(g, w, h, t, dt);
            case "aurore" -> aurora(g, w, h, t);
            case "cadeaux" -> gifts(g, w, h, t, dt);
            case "glitch" -> glitch(g, w, h, t);
            case "aucune" -> {
            }
            default -> relief(g, w, h, panelW, t);
        }
        g.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    // ---------------------------------------------------------- primitives

    private static VertexConsumer begin(GuiGraphics g) {
        g.flush();
        RenderSystem.disableCull();
        return g.bufferSource().getBuffer(RenderType.gui());
    }

    private static void end(GuiGraphics g) {
        g.flush();
        RenderSystem.enableCull();
    }

    private static void v(VertexConsumer vc, Matrix4f m, float x, float y, int argb) {
        vc.vertex(m, x, y, 0).color((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, (argb >>> 24) & 255).endVertex();
    }

    /** Triangle (quad degenere). */
    private static void tri(VertexConsumer vc, Matrix4f m, float x1, float y1, int c1, float x2, float y2, int c2, float x3, float y3, int c3) {
        v(vc, m, x1, y1, c1);
        v(vc, m, x2, y2, c2);
        v(vc, m, x3, y3, c3);
        v(vc, m, x3, y3, c3);
    }

    /** Disque doux : couleur pleine au centre, transparent au bord. */
    private static void glow(VertexConsumer vc, Matrix4f m, float cx, float cy, float r, int center, int edge) {
        int seg = r > 30 ? 28 : 16;
        for (int i = 0; i < seg; i++) {
            double a1 = i * Math.PI * 2 / seg;
            double a2 = (i + 1) * Math.PI * 2 / seg;
            tri(vc, m, cx, cy, center, cx + (float) Math.cos(a1) * r, cy + (float) Math.sin(a1) * r, edge,
                    cx + (float) Math.cos(a2) * r, cy + (float) Math.sin(a2) * r, edge);
        }
    }

    /** Anneau fin. */
    private static void ring(VertexConsumer vc, Matrix4f m, float cx, float cy, float r, float thick, int col) {
        int seg = Math.max(48, (int) (r / 4));
        for (int i = 0; i < seg; i++) {
            double a1 = i * Math.PI * 2 / seg;
            double a2 = (i + 1) * Math.PI * 2 / seg;
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);
            float c2 = (float) Math.cos(a2);
            float s2 = (float) Math.sin(a2);
            v(vc, m, cx + c1 * r, cy + s1 * r, col);
            v(vc, m, cx + c1 * (r + thick), cy + s1 * (r + thick), col);
            v(vc, m, cx + c2 * (r + thick), cy + s2 * (r + thick), col);
            v(vc, m, cx + c2 * r, cy + s2 * r, col);
        }
    }

    /** Quad tourne autour de son centre. */
    private static void rotRect(VertexConsumer vc, Matrix4f m, float cx, float cy, float hw, float hh, float ang, int col) {
        float c = Mth.cos(ang);
        float s = Mth.sin(ang);
        float[][] pts = {{-hw, -hh}, {-hw, hh}, {hw, hh}, {hw, -hh}};
        for (float[] p : pts) {
            v(vc, m, cx + p[0] * c - p[1] * s, cy + p[0] * s + p[1] * c, col);
        }
    }

    private static int argb(float a, int rgb) {
        return ((int) (Mth.clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    // ---------------------------------------------------------- relief (comme le menu principal)

    private static final ResourceLocation TOPO = new ResourceLocation("fallenlegion", "textures/gui/pause_topo.png");
    private static final int TOPO_W = 400;
    private static final int TOPO_H = 225;
    private static final int TOPO_FRAMES = 16;
    private static final int ACID = 0xBEF232;
    private static boolean topoLinear;

    private static final ResourceLocation BASE = new ResourceLocation("fallenlegion", "textures/gui/pause_base.png");

    /** Relief recouvre tout l'ecran (fond opaque du menu principal). */
    public static boolean opaque() {
        String id = ClientSettings.get().pauseAnim;
        return !UNLOCKED.contains(id) ? true : !"aucune".equals(id);
    }

    /** Copie du fond anime du menu principal : fond fixe + lignes de niveau qui glissent (alpha 38/255). */
    private static void relief(GuiGraphics g, int w, int h, int panelW, float t) {
        if (!topoLinear) {
            Minecraft.getInstance().getTextureManager().getTexture(TOPO).setFilter(true, false);
            Minecraft.getInstance().getTextureManager().getTexture(BASE).setFilter(true, false);
            topoLinear = true;
        }
        // Image 16/9 qui couvre l'ecran (rognee si besoin), comme FancyMenu.
        float scale = Math.max(w / 960f, h / 540f);
        int bw = (int) Math.ceil(960 * scale);
        int bh = (int) Math.ceil(540 * scale);
        int bx = (w - bw) / 2;
        int by = (h - bh) / 2;
        g.blit(BASE, bx, by, bw, bh, 0, 0, 960, 540, 960, 540);

        // Le GIF du menu principal fait glisser les lignes d'un niveau en 32 x 140 ms = 4,48 s.
        float f = (t / 4.48f % 1f) * TOPO_FRAMES;
        int a = (int) f;
        int b = (a + 1) % TOPO_FRAMES;
        float mix = f - a;
        RenderSystem.enableBlend();
        float r = ((ACID >> 16) & 255) / 255f;
        float gg = ((ACID >> 8) & 255) / 255f;
        float bb = (ACID & 255) / 255f;
        float alpha = 38f / 255f;
        RenderSystem.setShaderColor(r, gg, bb, alpha * (1 - mix));
        g.blit(TOPO, bx, by, bw, bh, 0, a * TOPO_H, TOPO_W, TOPO_H, TOPO_W, TOPO_H * TOPO_FRAMES);
        RenderSystem.setShaderColor(r, gg, bb, alpha * mix);
        g.blit(TOPO, bx, by, bw, bh, 0, b * TOPO_H, TOPO_W, TOPO_H, TOPO_W, TOPO_H * TOPO_FRAMES);
        RenderSystem.setShaderColor(1, 1, 1, 1);

        // La grille du GIF "respire" entre 10 et 16 d'alpha : on ajoute la difference.
        int extra = (int) (6 * (0.5f + 0.5f * Mth.sin(t * (float) Math.PI * 2 / 2.24f)));
        if (extra > 0) {
            int step = Math.max(8, Math.round(64 * scale * 960 / 1920f));
            for (int x = bx; x < w; x += step) {
                g.fill(x, 0, x + 1, h, (extra << 24) | 0xFFFFFF);
            }
            for (int y = by; y < h; y += step) {
                g.fill(0, y, w, y + 1, (extra << 24) | 0xFFFFFF);
            }
        }
    }

    // ---------------------------------------------------------- glitch

    private static void glitch(GuiGraphics g, int w, int h, float t) {
        // Bandes lumineuses qui descendent.
        for (int i = 0; i < 4; i++) {
            float y = ((t * (40 + i * 25) + i * 137) % (h + 60)) - 30;
            int a = 0x14 + i * 6;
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
            for (int i = 0; i < 7; i++) {
                int y = RNG.nextInt(Math.max(1, h));
                int hh = 2 + RNG.nextInt(8);
                int off = RNG.nextInt(13) - 6;
                g.fill(Math.max(0, off), y, w + off, y + hh, 0x40FF2050);
                g.fill(Math.max(0, -off), y + 1, w - off, y + hh + 1, 0x4020E0FF);
            }
        }
    }

    // ---------------------------------------------------------- radar plein ecran

    private static void radar(GuiGraphics g, int w, int h, int panelW, float t, float dt) {
        float cx = (panelW + w) / 2f;
        float cy = h / 2f;
        // Rayon : jusqu'au coin le plus eloigne, le balayage couvre tout l'ecran.
        float R = (float) Math.max(Math.hypot(cx, cy), Math.hypot(w - cx, cy));
        float step = Math.min(w - panelW, h) / 6f;
        Matrix4f m = g.pose().last().pose();

        // Quadrillage discret.
        for (int x = (int) (cx % 32); x < w; x += 32) {
            g.fill(x, 0, x + 1, h, 0x0A40FF80);
        }
        for (int y = (int) (cy % 32); y < h; y += 32) {
            g.fill(0, y, w, y + 1, 0x0A40FF80);
        }

        VertexConsumer vc = begin(g);
        // Anneaux de distance.
        for (float r = step; r < R; r += step) {
            ring(vc, m, cx, cy, r, 1f, 0x3040FF80);
        }
        // Graduations sur le 2e anneau.
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI * 2 / 72;
            float len = i % 6 == 0 ? 10 : 4;
            float r0 = step * 2;
            float c = (float) Math.cos(a);
            float s = (float) Math.sin(a);
            rotRect(vc, m, cx + c * (r0 + len / 2), cy + s * (r0 + len / 2), len / 2, 0.5f, (float) a, 0x6040FF80);
        }
        // Axes.
        rotRect(vc, m, cx, cy, R, 0.5f, 0, 0x2040FF80);
        rotRect(vc, m, cx, cy, R, 0.5f, (float) (Math.PI / 2), 0x2040FF80);

        // Balayage : eventail degrade qui suit l'aiguille.
        double sweep = (t * 0.9) % (Math.PI * 2);
        int steps = 40;
        double trail = 1.1;
        for (int k = 0; k < steps; k++) {
            double a1 = sweep - trail * k / steps;
            double a2 = sweep - trail * (k + 1) / steps;
            float al1 = 0.30f * (1 - (float) k / steps);
            float al2 = 0.30f * (1 - (float) (k + 1) / steps);
            tri(vc, m, cx, cy, argb(al1 * 0.6f, 0x40FF80),
                    cx + (float) Math.cos(a1) * R, cy + (float) Math.sin(a1) * R, argb(al1, 0x40FF80),
                    cx + (float) Math.cos(a2) * R, cy + (float) Math.sin(a2) * R, argb(al2, 0x40FF80));
        }
        // Aiguille.
        float sc = (float) Math.cos(sweep);
        float ss = (float) Math.sin(sweep);
        rotRect(vc, m, cx + sc * R / 2, cy + ss * R / 2, R / 2, 1f, (float) sweep, 0xC080FFA0);

        // Echos : s'allument au passage de l'aiguille puis s'eteignent, et changent de place.
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 16; i++) {
                PARTS.add(blip(w, h, panelW, cx, cy));
            }
        }
        for (int i = 0; i < PARTS.size(); i++) {
            float[] p = PARTS.get(i);
            double ang = Math.atan2(p[1] - cy, p[0] - cx);
            double diff = Mth.positiveModulo(sweep - ang, Math.PI * 2);
            if (diff < 0.06 && p[3] == 0) {
                p[2] = 1f;
                p[3] = 1;
            }
            if (diff > 0.5) {
                p[3] = 0;
            }
            p[2] = Math.max(0, p[2] - dt * 0.35f);
            if (p[2] > 0) {
                int col = p[4] == 0 ? 0xFF4040 : 0x40C0FF;
                glow(vc, m, p[0], p[1], 14, argb(p[2] * 0.5f, col), argb(0, col));
                glow(vc, m, p[0], p[1], 4, argb(p[2], col), argb(p[2] * 0.6f, col));
            } else if (p[3] == 0 && RNG.nextFloat() < 0.01f) {
                float[] n = blip(w, h, panelW, cx, cy);
                System.arraycopy(n, 0, p, 0, p.length);
            }
        }
        glow(vc, m, cx, cy, 6, 0xFF80FFA0, 0x0040FF80);
        end(g);
    }

    /** x, y, eclat, deja vu ce tour, couleur (0 ennemi, 1 allie). */
    private static float[] blip(int w, int h, int panelW, float cx, float cy) {
        float x = panelW + 20 + RNG.nextFloat() * Math.max(1, w - panelW - 40);
        float y = 20 + RNG.nextFloat() * Math.max(1, h - 40);
        return new float[]{x, y, 0, 0, RNG.nextFloat() < 0.75f ? 0 : 1};
    }

    // ---------------------------------------------------------- braises (vue tres rapprochee)

    // p : 0 x, 1 y, 2 vx, 3 vy, 4 age, 5 vie, 6 taille, 7 profondeur, 8 type (0 braise, 1 cendre, 2 flou), 9 phase, 10 rotation
    /** Flocon : {x, y, vitesse de chute, taille, phase, plan (0 loin, 1 milieu, 2 flou devant)}. */
    private static float[] flake(int w, int h, boolean anywhere) {
        float layer = RNG.nextFloat() < 0.08f ? 2 : RNG.nextFloat() < 0.45f ? 1 : 0;
        float size = layer == 2 ? 7 + RNG.nextFloat() * 6 : layer == 1 ? 1.6f + RNG.nextFloat() * 1.2f : 0.8f + RNG.nextFloat() * 0.6f;
        float speed = (layer == 2 ? 60 : layer == 1 ? 32 : 16) * (0.8f + RNG.nextFloat() * 0.4f);
        return new float[] {RNG.nextFloat() * (w + 80) - 40, anywhere ? RNG.nextFloat() * h : -size * 2 - RNG.nextFloat() * 20,
                speed, size, RNG.nextFloat() * 6.28f, layer};
    }

    private static void snow(GuiGraphics g, int w, int h, float t, float dt) {
        int target = Math.max(120, w * h / 2600);
        if (PARTS.isEmpty()) {
            for (int i = 0; i < target; i++) {
                PARTS.add(flake(w, h, true));
            }
        }
        while (PARTS.size() < target) {
            PARTS.add(flake(w, h, false));
        }
        // Nuit froide : bleu nuit en haut, brume claire au sol.
        g.fillGradient(0, 0, w, h, 0x900A1626, 0x70182A40);
        g.fillGradient(0, h * 3 / 4, w, h, 0x00C8DCF0, 0x30C8DCF0);
        float wind = 10 + 8 * Mth.sin(t * 0.21f);
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = begin(g);
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            float depth = 0.5f + p[5] * 0.5f;
            p[1] += p[2] * dt;
            p[0] += (wind * depth + Mth.sin(t * 1.3f + p[4]) * 9 * depth) * dt;
            if (p[1] > h + p[3] * 2 || p[0] > w + 60) {
                it.remove();
                continue;
            }
            if (p[5] == 2) {
                glow(vc, m, p[0], p[1], p[3], argb(0.22f, 0xEEF6FF), argb(0, 0xEEF6FF));
            } else {
                float a = p[5] == 1 ? 0.9f : 0.55f;
                glow(vc, m, p[0], p[1], p[3] * 1.8f, argb(a * 0.35f, 0xFFFFFF), argb(0, 0xDDEEFF));
                rotRect(vc, m, p[0], p[1], p[3] * 0.6f, p[3] * 0.6f, p[4] + t * 0.5f, argb(a, 0xFFFFFF));
            }
        }
        end(g);
    }

    // Braises : feu hors champ en bas de l'ecran. Rien de regulier : rafales de vent, gerbes d'etincelles
    // quand une buche craque, etincelles etirees par leur vitesse qui s'eteignent au hasard, cendres
    // irregulieres, fumee, lit de braises dont chaque point vit a son rythme.
    // p : 0 x, 1 y, 2 vx, 3 vy, 4 age, 5 vie, 6 taille, 7 profondeur, 8 type (0 etincelle, 1 cendre, 2 flou,
    //     3 fumee), 9 graine, 10 rotation, 11 vitesse de scintillement, 12 chaleur (0 froid .. 1 blanc)
    private static float emberGust;
    private static float emberNextPop;

    /** Bruit doux 1D (valeur interpolee), entre 0 et 1. */
    private static float n1(float x) {
        int i = Mth.floor(x);
        float f = x - i;
        float u = f * f * (3 - 2 * f);
        return Mth.lerp(u, hash(i), hash(i + 1));
    }

    private static float n2(float x, float y) {
        int i = Mth.floor(x);
        int j = Mth.floor(y);
        float fx = x - i;
        float fy = y - j;
        float ux = fx * fx * (3 - 2 * fx);
        float uy = fy * fy * (3 - 2 * fy);
        float a = Mth.lerp(ux, hash(i * 7919 + j * 104729), hash((i + 1) * 7919 + j * 104729));
        float b = Mth.lerp(ux, hash(i * 7919 + (j + 1) * 104729), hash((i + 1) * 7919 + (j + 1) * 104729));
        return Mth.lerp(uy, a, b);
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        n = n * (n * n * 15731 + 789221) + 1376312589;
        return (n & 0x7fffffff) / (float) 0x7fffffff;
    }

    /** Couleur d'une braise selon sa chaleur : blanc jaune -> orange -> rouge sombre. */
    private static int heat(float k) {
        k = Mth.clamp(k, 0, 1);
        int r;
        int gg;
        int b;
        if (k > 0.7f) {
            float u = (k - 0.7f) / 0.3f;
            r = 255;
            gg = (int) Mth.lerp(u, 170, 236);
            b = (int) Mth.lerp(u, 60, 170);
        } else if (k > 0.35f) {
            float u = (k - 0.35f) / 0.35f;
            r = 255;
            gg = (int) Mth.lerp(u, 84, 170);
            b = (int) Mth.lerp(u, 20, 60);
        } else {
            float u = k / 0.35f;
            r = (int) Mth.lerp(u, 120, 255);
            gg = (int) Mth.lerp(u, 18, 84);
            b = (int) Mth.lerp(u, 8, 20);
        }
        return (r << 16) | (gg << 8) | b;
    }

    private static void embers(GuiGraphics g, int w, int h, float t, float dt) {
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 70; i++) {
                PARTS.add(ember(w, h, true, RNG.nextFloat() * w));
            }
            emberNextPop = t + 1;
        }
        // Debit irregulier : le feu respire, par a-coups.
        float breath = n1(t * 0.35f) * 0.7f + n1(t * 1.7f + 11) * 0.3f;
        float want = 55 + 70 * breath;
        while (PARTS.size() < want && RNG.nextFloat() < 0.35f + breath * 0.4f) {
            PARTS.add(ember(w, h, false, sourceX(w, t)));
        }
        // Une buche craque : gerbe d'etincelles rapides depuis un point.
        if (t > emberNextPop) {
            float x = sourceX(w, t);
            int n = 12 + RNG.nextInt(28);
            for (int i = 0; i < n; i++) {
                float[] p = ember(w, h, false, x + (RNG.nextFloat() - 0.5f) * 30);
                p[8] = 0;
                p[3] *= 1.6f + RNG.nextFloat() * 1.4f;
                p[2] = (RNG.nextFloat() - 0.5f) * 160;
                p[5] = 0.6f + RNG.nextFloat() * RNG.nextFloat() * 4;
                p[12] = 0.85f + RNG.nextFloat() * 0.15f;
                PARTS.add(p);
            }
            emberNextPop = t + 0.8f + RNG.nextFloat() * RNG.nextFloat() * 7;
        }
        // Rafales : un vent lateral qui se leve et retombe sans rythme.
        float gustTarget = (n1(t * 0.23f + 3) - 0.5f) * 140 + (n1(t * 0.9f) - 0.5f) * 40;
        emberGust += (gustTarget - emberGust) * Math.min(1, dt * 1.5f);

        // Lit de braises hors champ : des foyers qui palpitent chacun a leur rythme.
        g.fillGradient(0, h / 2, w, h, 0x00FF4A10, argb(0.10f + 0.06f * breath, 0xFF4A10));
        g.fillGradient(0, 0, w, h / 3, 0x60000000, 0x00000000);
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = begin(g);
        int beds = 9;
        for (int i = 0; i < beds; i++) {
            float bx = w * (i + 0.5f) / beds + (n1(i * 3.7f + t * 0.05f) - 0.5f) * w / beds;
            float k = n1(i * 5.3f + t * (0.4f + i * 0.07f)) * 0.75f + n1(i * 9.1f + t * 2.3f) * 0.25f;
            float r = h * (0.22f + 0.18f * n1(i * 1.9f + t * 0.11f));
            glow(vc, m, bx, h + r * 0.35f, r, argb(0.10f + 0.22f * k * k, heat(0.3f + k * 0.4f)), argb(0, 0xFF3A08));
        }

        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            p[4] += dt;
            float d = p[7];
            // Champ de vent turbulent (bruit 2D qui derive) + rafale globale.
            float field = (n2(p[0] * 0.006f, p[1] * 0.006f - t * 0.25f) - 0.5f) * 2;
            float fieldFine = (n2(p[0] * 0.03f + 40, p[1] * 0.03f - t * 0.9f) - 0.5f) * 2;
            int type = (int) p[8];
            if (type == 0) {
                p[2] += (field * 160 + fieldFine * 90 * d + emberGust * d) * dt;
                p[3] += (-28 * (1 - p[4] / p[5]) + fieldFine * 30) * dt;
                p[2] *= 1 - 1.4f * dt;
                p[3] *= 1 - 0.5f * dt;
                if (RNG.nextFloat() < dt * 0.9f) {
                    p[2] += (RNG.nextFloat() - 0.5f) * 140;
                }
                p[12] -= dt * (0.12f + 0.25f * (1 - d)) * (0.6f + RNG.nextFloat() * 0.8f);
            } else if (type == 1) {
                p[2] += (field * 60 + emberGust * 0.6f * d) * dt;
                p[2] *= 1 - 0.9f * dt;
                p[3] += (fieldFine * 25) * dt;
                p[3] = Mth.clamp(p[3], 4, 80);
                p[10] += dt * (1.5f + fieldFine * 3) * (p[9] > 3 ? 1 : -1);
            } else if (type == 3) {
                p[2] += (field * 25 + emberGust * 0.25f) * dt;
                p[2] *= 1 - 0.5f * dt;
                p[6] += dt * 18;
            } else {
                p[2] += (field * 12) * dt;
            }
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            float s = p[6];
            if (p[4] > p[5] || (type == 0 && p[12] <= 0.02f) || p[1] < -s * 4 || p[1] > h + s * 4 || p[0] < -s * 6
                    || p[0] > w + s * 6) {
                it.remove();
                continue;
            }
            float life = p[4] / p[5];
            float fade = Math.min(1, Math.min(p[4] * 2.5f, (1 - life) * 4));
            float flick = 0.35f + 0.65f * n1(p[9] * 13 + t * p[11]);
            switch (type) {
                case 2 -> glow(vc, m, p[0], p[1], s * (0.85f + 0.3f * n1(p[9] + t * 0.3f)),
                        argb(0.13f * fade * (0.5f + 0.5f * flick), heat(p[12])), argb(0, 0xFF5A10));
                case 3 -> glow(vc, m, p[0], p[1], s, argb(0.07f * fade, 0x18120F), argb(0, 0x18120F));
                case 1 -> {
                    // Cendre : deux lambeaux decales, certaines rougeoient encore au bord.
                    int col = p[9] > 4.2f ? 0x8E8882 : p[9] > 2 ? 0x5C5853 : 0x3A3633;
                    float edge = 0.35f + 0.65f * Math.abs(Mth.sin(p[10]));
                    rotRect(vc, m, p[0], p[1], s * edge, s * 0.45f, p[10], argb(0.7f * fade, col));
                    rotRect(vc, m, p[0] + s * 0.3f, p[1] - s * 0.2f, s * 0.5f * edge, s * 0.35f, p[10] * 1.3f + 0.7f,
                            argb(0.55f * fade, col));
                    if (p[12] > 0.5f) {
                        glow(vc, m, p[0] - s * 0.4f * edge, p[1], s * 0.5f, argb(0.8f * fade * flick, heat(p[12] - 0.3f)),
                                argb(0, 0xFF4A10));
                    }
                }
                default -> {
                    // Etincelle etiree dans le sens du mouvement, plus longue quand elle file.
                    float sp = Mth.sqrt(p[2] * p[2] + p[3] * p[3]);
                    float ang = (float) Math.atan2(p[3], p[2]);
                    float len = s * (1.2f + sp * 0.045f);
                    int c = heat(p[12]);
                    float a = Mth.clamp(fade * flick * (0.4f + p[12]), 0, 1);
                    float cx = Mth.cos(ang);
                    float sy = Mth.sin(ang);
                    float tx = p[0] - cx * len;
                    float ty = p[1] - sy * len;
                    float wx = -sy * s * 0.5f;
                    float wy = cx * s * 0.5f;
                    tri(vc, m, p[0] + wx, p[1] + wy, argb(a, c), p[0] - wx, p[1] - wy, argb(a, c), tx, ty, argb(0, c));
                    glow(vc, m, p[0], p[1], s * (2 + 2 * p[12]), argb(0.22f * a, c), argb(0, 0xFF4A10));
                    glow(vc, m, p[0], p[1], s * 0.8f, argb(a, heat(Math.min(1, p[12] + 0.2f))), argb(0.3f * a, c));
                }
            }
        }
        end(g);
    }

    /** Point de depart au bas de l'ecran : plusieurs foyers qui se deplacent lentement. */
    private static float sourceX(int w, float t) {
        int k = RNG.nextInt(4);
        float base = n1(k * 17.3f + t * 0.07f);
        return base * w + (RNG.nextFloat() - 0.5f) * w * 0.25f;
    }

    private static float[] ember(int w, int h, boolean anywhere, float x) {
        float roll = RNG.nextFloat();
        int type = roll < 0.6f ? 0 : roll < 0.86f ? 1 : roll < 0.93f ? 2 : 3;
        // Profondeur tres inegale : beaucoup de petites lointaines, quelques grosses toutes proches.
        float d = (float) Math.pow(RNG.nextFloat(), 2.2f) * 0.9f + 0.1f;
        float size;
        float vy;
        float y;
        float life;
        float heatK = 0.5f + RNG.nextFloat() * 0.5f;
        if (type == 0) {
            size = 0.6f + d * d * 5.5f + RNG.nextFloat() * 0.6f;
            vy = -(25 + d * 110) * (0.5f + RNG.nextFloat());
            y = anywhere ? RNG.nextFloat() * h : h + 4 + RNG.nextFloat() * 20;
            life = 1.2f + (float) -Math.log(1 - RNG.nextFloat() * 0.98f) * 3.5f;
        } else if (type == 1) {
            size = 1.2f + d * d * 9f;
            vy = 6 + d * 40;
            y = anywhere ? RNG.nextFloat() * h : -size * 3;
            x = RNG.nextFloat() * w;
            life = 10 + RNG.nextFloat() * 14;
            heatK = RNG.nextFloat() < 0.18f ? 0.6f + RNG.nextFloat() * 0.4f : 0;
        } else if (type == 2) {
            size = 25 + d * 80;
            vy = -(4 + RNG.nextFloat() * 14);
            y = anywhere ? RNG.nextFloat() * h : h + size;
            life = 9 + RNG.nextFloat() * 12;
        } else {
            size = 40 + RNG.nextFloat() * 60;
            vy = -(8 + RNG.nextFloat() * 14);
            y = anywhere ? RNG.nextFloat() * h : h + size * 0.5f;
            life = 12 + RNG.nextFloat() * 10;
        }
        return new float[]{x, y, (RNG.nextFloat() - 0.5f) * 30, vy, 0, life, size, d, type, RNG.nextFloat() * 6.28f,
                RNG.nextFloat() * 6.28f, 2 + RNG.nextFloat() * 10, heatK};
    }

    // ---------------------------------------------------------- ravitaillement (boites de munitions TaCZ, ralenti)

    private static final String[] AMMO = {"tacz:556x45", "tacz:762x39", "tacz:308", "tacz:57x28", "tacz:46x30", "tacz:50ae",
            "tacz:338", "tacz:762x54", "tacz:50bmg", "tacz:12g"};
    private static List<ItemStack> ammoStacks;

    private static List<ItemStack> ammo() {
        if (ammoStacks == null) {
            ammoStacks = new ArrayList<>();
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("tacz", "ammo"));
            if (item != null && item != net.minecraft.world.item.Items.AIR) {
                for (String id : AMMO) {
                    ItemStack st = new ItemStack(item);
                    st.getOrCreateTag().putString("AmmoId", id);
                    ammoStacks.add(st);
                }
            }
        }
        return ammoStacks;
    }

    // p : 0 x, 1 y, 2 vx, 3 vy, 4 rx, 5 ry, 6 rz, 7 wx, 8 wy, 9 wz, 10 taille, 11 type, 12 temps sous l'ecran
    private static void ammoBoxes(GuiGraphics g, int w, int h, float dt) {
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 14; i++) {
                float[] p = ammoBox(w);
                p[1] = RNG.nextFloat() * h;
                PARTS.add(p);
            }
        }
        if (PARTS.size() < 26 && RNG.nextFloat() < 0.06f) {
            PARTS.add(ammoBox(w));
        }
        List<ItemStack> stacks = ammo();
        Minecraft mc = Minecraft.getInstance();
        PoseStack ps = g.pose();
        if (!stacks.isEmpty()) {
            Lighting.setupFor3DItems();
        }
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            // Ralenti : gravite faible et vitesse limite basse.
            p[3] = Math.min(p[3] + 14 * dt, 55 + p[10] * 0.3f);
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            p[4] += p[7] * dt;
            p[5] += p[8] * dt;
            p[6] += p[9] * dt;
            // Pas de sol : une fois sortie par le bas, la boite disparait 1 s plus tard.
            if (p[1] - p[10] > h) {
                p[12] += dt;
                if (p[12] >= 1f) {
                    it.remove();
                }
                continue;
            }
            if (stacks.isEmpty()) {
                int x = (int) p[0];
                int y = (int) p[1];
                g.fill(x, y, x + 3, y + 8, 0xD0D4A24C);
                g.fill(x, y, x + 3, y + 2, 0xD0F0D080);
                continue;
            }
            ps.pushPose();
            ps.translate(p[0], p[1], 150);
            ps.scale(p[10], -p[10], p[10]);
            ps.mulPose(Axis.XP.rotationDegrees(p[4]));
            ps.mulPose(Axis.YP.rotationDegrees(p[5]));
            ps.mulPose(Axis.ZP.rotationDegrees(p[6]));
            ItemStack st = stacks.get((int) p[11] % stacks.size());
            mc.getItemRenderer().renderStatic(st, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps,
                    g.bufferSource(), mc.level, 0);
            ps.popPose();
        }
        g.flush();
    }


    private static float[] ammoBox(int w) {
        float[] p = shell(w);
        p[11] = RNG.nextInt(AMMO.length);
        return p;
    }

    // ---------------------------------------------------------- pluie de douilles (douilles 3D dessinees, ralenti)
    // L'item tacz:ammo s'affiche comme une boite de munitions : on dessine donc nos propres douilles.

    /** Profils de revolution {z, rayon, teinte} : 0 laiton, 1 culot, 2 plastique rouge, 3 culot de cartouche. */
    private static final float[][][] CASINGS = {
            // fusil (epaulement + goulot)
            {{0, .17f, 1}, {.05f, .17f, 1}, {.05f, .135f, 1}, {.09f, .135f, 1}, {.11f, .17f, 0}, {.62f, .165f, 0},
                    {.72f, .11f, 0}, {1f, .105f, 0}},
            // pistolet (droite, courte)
            {{0, .17f, 1}, {.05f, .17f, 1}, {.05f, .14f, 1}, {.08f, .14f, 1}, {.10f, .165f, 0}, {.55f, .16f, 0}},
            // cartouche de chasse (culot laiton, corps rouge)
            {{0, .22f, 1}, {.04f, .22f, 1}, {.04f, .2f, 3}, {.22f, .2f, 3}, {.22f, .195f, 2}, {.85f, .195f, 2}},
            // gros calibre (long goulot)
            {{0, .15f, 1}, {.04f, .15f, 1}, {.04f, .12f, 1}, {.08f, .12f, 1}, {.10f, .15f, 0}, {.7f, .14f, 0},
                    {.8f, .09f, 0}, {1.1f, .085f, 0}},
    };
    private static final int[] TINTS = {0xD9A441, 0xB0802E, 0xB3261E, 0xC9A24A};
    private static final int SEGS = 14;
    private static final float DEG = (float) (Math.PI / 180);
    private static final org.joml.Vector3f LIGHT = new org.joml.Vector3f(-0.5f, -0.6f, -0.6f).normalize();
    private static final org.joml.Vector3f HALF = new org.joml.Vector3f(LIGHT).add(0, 0, -1).normalize();

    // p : 0 x, 1 y, 2 vx, 3 vy, 4 rx, 5 ry, 6 rz, 7 wx, 8 wy, 9 wz, 10 taille, 11 type, 12 temps sous l'ecran
    private static void shells(GuiGraphics g, int w, int h, float dt) {
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 14; i++) {
                float[] p = shell(w);
                p[1] = RNG.nextFloat() * h;
                PARTS.add(p);
            }
        }
        if (PARTS.size() < 26 && RNG.nextFloat() < 0.06f) {
            PARTS.add(shell(w));
        }
        // Les petites (lointaines) d'abord : les grosses passent devant.
        PARTS.sort((x, y) -> Float.compare(x[10], y[10]));
        List<float[]> faces = new ArrayList<>();
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            // Ralenti : gravite faible et vitesse limite basse.
            p[3] = Math.min(p[3] + 14 * dt, 55 + p[10] * 0.3f);
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            p[4] += p[7] * dt;
            p[5] += p[8] * dt;
            p[6] += p[9] * dt;
            // Pas de sol : une fois sortie par le bas, la douille disparait 1 s plus tard.
            if (p[1] - p[10] > h) {
                p[12] += dt;
                if (p[12] >= 1f) {
                    it.remove();
                }
                continue;
            }
            casing(faces, p);
        }
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = begin(g);
        for (float[] f : faces) {
            int c = (int) f[9] | 0xFF000000;
            quad(vc, m, f[1], f[2], c, f[3], f[4], c, f[5], f[6], c, f[7], f[8], c);
        }
        end(g);
    }

    /** Ajoute les faces visibles d'une douille, triees de la plus lointaine a la plus proche. */
    private static void casing(List<float[]> out, float[] p) {
        int t = (int) p[11] % 10;
        float[][] prof = CASINGS[t < 5 ? 0 : t < 8 ? 1 : t < 9 ? 2 : 3];
        float len = p[10] * 0.55f;
        float half = prof[prof.length - 1][0] / 2;
        org.joml.Quaternionf q = new org.joml.Quaternionf().rotationXYZ(p[4] * DEG, p[5] * DEG, p[6] * DEG);
        org.joml.Vector3f[][] pts = new org.joml.Vector3f[prof.length][SEGS];
        for (int i = 0; i < prof.length; i++) {
            for (int j = 0; j < SEGS; j++) {
                float an = j * Mth.TWO_PI / SEGS;
                pts[i][j] = q.transform(new org.joml.Vector3f(Mth.cos(an) * prof[i][1], Mth.sin(an) * prof[i][1], prof[i][0] - half));
            }
        }
        List<float[]> faces = new ArrayList<>();
        for (int i = 0; i + 1 < prof.length; i++) {
            float dz = prof[i + 1][0] - prof[i][0];
            float dr = prof[i + 1][1] - prof[i][1];
            if (dz == 0 && dr == 0) {
                continue;
            }
            int tint = TINTS[(int) prof[i + 1][2]];
            for (int j = 0; j < SEGS; j++) {
                int j2 = (j + 1) % SEGS;
                float mid = (j + 0.5f) * Mth.TWO_PI / SEGS;
                org.joml.Vector3f n = q.transform(new org.joml.Vector3f(Mth.cos(mid) * dz, Mth.sin(mid) * dz, -dr).normalize());
                face(faces, p, len, n, tint, prof[i + 1][2] != 2, 0, pts[i][j], pts[i][j2], pts[i + 1][j2], pts[i + 1][j]);
            }
        }
        // Culot avec amorce, et bouche sombre.
        org.joml.Vector3f nb = q.transform(new org.joml.Vector3f(0, 0, -1));
        org.joml.Vector3f nm = q.transform(new org.joml.Vector3f(0, 0, 1));
        org.joml.Vector3f cb = q.transform(new org.joml.Vector3f(0, 0, -half));
        org.joml.Vector3f cm = q.transform(new org.joml.Vector3f(0, 0, half));
        int last = prof.length - 1;
        boolean shotgun = prof[last][2] == 2;
        for (int j = 0; j < SEGS; j++) {
            int j2 = (j + 1) % SEGS;
            face(faces, p, len, nb, TINTS[1], true, 0, cb, cb, pts[0][j2], pts[0][j]);
            face(faces, p, len, nm, shotgun ? 0x5A1410 : 0x2A1E0C, false, 0, cm, cm, pts[last][j2], pts[last][j]);
            float a1 = j * Mth.TWO_PI / SEGS;
            float a2 = j2 * Mth.TWO_PI / SEGS;
            float pr = prof[0][1] * 0.38f;
            org.joml.Vector3f e1 = q.transform(new org.joml.Vector3f(Mth.cos(a1) * pr, Mth.sin(a1) * pr, -half));
            org.joml.Vector3f e2 = q.transform(new org.joml.Vector3f(Mth.cos(a2) * pr, Mth.sin(a2) * pr, -half));
            face(faces, p, len, nb, 0xC8C8C8, true, -0.02f, cb, cb, e2, e1);
        }
        faces.sort((x, y) -> Float.compare(y[0], x[0]));
        out.addAll(faces);
    }

    /** Une face eclairee (diffus + reflet metal) ; cachee si elle tourne le dos. bias rapproche la face (amorce). */
    private static void face(List<float[]> out, float[] p, float len, org.joml.Vector3f n, int tint, boolean metal, float bias,
                             org.joml.Vector3f a, org.joml.Vector3f b, org.joml.Vector3f c, org.joml.Vector3f d) {
        if (n.z >= 0) {
            return;
        }
        float diff = Math.max(0, n.dot(LIGHT));
        float spec = (float) Math.pow(Math.max(0, n.dot(HALF)), 24) * (metal ? 0.7f : 0.2f);
        float k = 0.32f + 0.78f * diff;
        int r = Math.min(255, (int) (((tint >> 16) & 255) * k + 255 * spec));
        int gg = Math.min(255, (int) (((tint >> 8) & 255) * k + 240 * spec));
        int bb = Math.min(255, (int) ((tint & 255) * k + 200 * spec));
        out.add(new float[]{(a.z + b.z + c.z + d.z) / 4 + bias,
                p[0] + a.x * len, p[1] + a.y * len, p[0] + b.x * len, p[1] + b.y * len,
                p[0] + c.x * len, p[1] + c.y * len, p[0] + d.x * len, p[1] + d.y * len,
                (r << 16) | (gg << 8) | bb});
    }

    private static float[] shell(int w) {
        // Taille selon la profondeur : quelques douilles tres proches, beaucoup au loin.
        float d = RNG.nextFloat();
        float size = 26 + d * d * 90;
        return new float[]{RNG.nextFloat() * w, -size, (RNG.nextFloat() - 0.5f) * 16, 8 + RNG.nextFloat() * 18,
                RNG.nextFloat() * 360, RNG.nextFloat() * 360, RNG.nextFloat() * 360,
                (RNG.nextFloat() - 0.5f) * 70, (RNG.nextFloat() - 0.5f) * 90, (RNG.nextFloat() - 0.5f) * 50,
                size, RNG.nextInt(10), 0};
    }

    // ---------------------------------------------------------- aurore boreale (top 1 de l'event de Noel)

    private static void aurora(GuiGraphics g, int w, int h, float t) {
        g.fillGradient(0, 0, w, h, 0xF0060B1E, 0xF0020409);
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = begin(g);
        // Etoiles fixes qui scintillent.
        for (int k = 0; k < 160; k++) {
            long hh = k * 2654435761L;
            float x = (hh >>> 4 & 0xFFFF) / 65535f * w;
            float y = (hh >>> 20 & 0xFFFF) / 65535f * h * 0.8f;
            float a = 0.25f + 0.45f * (0.5f + 0.5f * Mth.sin(t * (0.6f + (hh & 7) * 0.25f) + k));
            float r = (hh & 15) == 0 ? 1.3f : 0.7f;
            rotRect(vc, m, x, y, r, r, 0, argb(a, 0xDDE8FF));
        }
        // Trois rideaux : base ondulante, hauteur et intensite qui respirent.
        int[][] cols = {{0x3CFF9A, 0x7A4DFF}, {0x2EE6C8, 0x3C8CFF}, {0x8CFF6A, 0xC24DFF}};
        float step = Math.max(3, w / 220f);
        for (int k = 0; k < 3; k++) {
            int lo = cols[k][0];
            int hi = cols[k][1];
            float px = -1;
            float[] prev = null;
            for (float x = 0; x <= w + step; x += step) {
                float[] c = curtain(x, w, h, t, k);
                if (prev != null) {
                    // c = {base, top, intensite}
                    float i0 = prev[2];
                    float i1 = c[2];
                    float m0 = prev[0] - (prev[0] - prev[1]) * 0.35f;
                    float m1 = c[0] - (c[0] - c[1]) * 0.35f;
                    quad(vc, m, px, prev[1], argb(0, hi), x, c[1], argb(0, hi), x, m1, argb(i1 * 0.35f, mix(lo, hi, 0.45f)),
                            px, m0, argb(i0 * 0.35f, mix(lo, hi, 0.45f)));
                    quad(vc, m, px, m0, argb(i0 * 0.35f, mix(lo, hi, 0.45f)), x, m1, argb(i1 * 0.35f, mix(lo, hi, 0.45f)),
                            x, c[0], argb(i1 * 0.75f, lo), px, prev[0], argb(i0 * 0.75f, lo));
                    quad(vc, m, px, prev[0], argb(i0 * 0.75f, lo), x, c[0], argb(i1 * 0.75f, lo),
                            x, c[0] + h * 0.03f, argb(0, lo), px, prev[0] + h * 0.03f, argb(0, lo));
                }
                prev = c;
                px = x;
            }
        }
        // Lueur verte a l'horizon, pour detacher la crete de sapins.
        float base = h * 0.86f;
        quad(vc, m, 0, h * 0.55f, argb(0, 0x1E6B4A), w, h * 0.55f, argb(0, 0x1E6B4A), w, base, argb(0.32f, 0x1E6B4A),
                0, base, argb(0.32f, 0x1E6B4A));
        quad(vc, m, 0, base, 0xFF03050A, w, base, 0xFF03050A, w, h, 0xFF010204, 0, h, 0xFF010204);
        for (int k = 0; k < Math.max(18, w / 26); k++) {
            long hh = (k + 7) * 0x9E3779B97F4A7C15L;
            float x = (hh >>> 8 & 0xFFFF) / 65535f * w;
            float th = h * (0.06f + (hh >>> 30 & 0xFF) / 255f * 0.10f);
            float tw = th * 0.32f;
            float by = base + h * 0.015f * Mth.sin(x * 0.02f);
            for (int s = 0; s < 3; s++) {
                float sy = by - th * s * 0.3f;
                float sw = tw * (1 - s * 0.25f);
                tri(vc, m, x - sw, sy + 2, 0xFF03050A, x + sw, sy + 2, 0xFF03050A, x, sy - th * 0.55f, 0xFF03050A);
            }
        }
        end(g);
    }

    /** Rideau k a l'abscisse x : {y de base, y du sommet, intensite 0..1}. */
    private static float[] curtain(float x, int w, int h, float t, int k) {
        float u = x / Math.max(1, w);
        float base = h * (0.34f + k * 0.07f + 0.07f * Mth.sin(u * 5.1f + t * 0.17f + k * 1.7f) + 0.035f * Mth.sin(u * 13.3f - t * 0.31f + k));
        float height = h * (0.20f + 0.10f * Mth.sin(u * 3.7f + t * 0.23f + k * 2.1f) + 0.05f * Mth.sin(u * 17f + t * 0.9f));
        float i = 0.55f + 0.30f * Mth.sin(u * 23f + t * 1.1f + k * 3) + 0.15f * Mth.sin(u * 61f - t * 2.3f);
        float edge = Mth.clamp(Math.min(u, 1 - u) * 6, 0, 1);
        return new float[]{base, base - height, Mth.clamp(i, 0, 1) * edge * (k == 0 ? 1f : 0.7f)};
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x1, float y1, int c1, float x2, float y2, int c2,
                             float x3, float y3, int c3, float x4, float y4, int c4) {
        v(vc, m, x1, y1, c1);
        v(vc, m, x2, y2, c2);
        v(vc, m, x3, y3, c3);
        v(vc, m, x4, y4, c4);
    }

    private static int mix(int a, int b, float f) {
        int r = (int) (((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int gg = (int) (((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bb = (int) ((a & 255) * (1 - f) + (b & 255) * f);
        return (r << 16) | (gg << 8) | bb;
    }

    private static int shade(int rgb, float f) {
        int r = Math.min(255, (int) (((rgb >> 16) & 255) * f));
        int gg = Math.min(255, (int) (((rgb >> 8) & 255) * f));
        int b = Math.min(255, (int) ((rgb & 255) * f));
        return 0xFF000000 | (r << 16) | (gg << 8) | b;
    }

    // ---------------------------------------------------------- chute de cadeaux (top 3 de l'event de Noel)

    /** {papier, ruban}. */
    private static final int[][] GIFT_COLORS = {{0xD7263D, 0xF2C14E}, {0x1E8C4E, 0xE8384F}, {0xF2C14E, 0xC0392B},
            {0x2F5FD0, 0xE8E8F0}, {0x8E44AD, 0xF2C14E}, {0xEDEDED, 0xD7263D}, {0x14A3A3, 0xF7F7F7}};
    /** Sommets du cube (demi-hauteur 0.8) et faces : 4 sommets + axe normal (0 x, 1 y, 2 z) et signe. */
    private static final float[][] CUBE = {{-1, -0.8f, -1}, {1, -0.8f, -1}, {1, 0.8f, -1}, {-1, 0.8f, -1},
            {-1, -0.8f, 1}, {1, -0.8f, 1}, {1, 0.8f, 1}, {-1, 0.8f, 1}};
    private static final int[][] FACES = {{0, 1, 2, 3, 2, -1}, {5, 4, 7, 6, 2, 1}, {4, 0, 3, 7, 0, -1}, {1, 5, 6, 2, 0, 1},
            {4, 5, 1, 0, 1, -1}, {3, 2, 6, 7, 1, 1}};
    private static final float RIB = 0.16f;

    // p : 0 x, 1 y, 2 vx, 3 vy, 4 rx, 5 ry, 6 rz, 7 wx, 8 wy, 9 wz, 10 taille, 11 couleur, 12 phase, 13 temps sous l'ecran
    private static void gifts(GuiGraphics g, int w, int h, float t, float dt) {
        g.fillGradient(0, 0, w, h, 0xC0140A1E, 0xC0200C10);
        if (PARTS.isEmpty()) {
            for (int i = 0; i < 12; i++) {
                float[] p = gift(w);
                p[1] = RNG.nextFloat() * h;
                PARTS.add(p);
            }
        }
        if (PARTS.size() < 20 && RNG.nextFloat() < 0.05f) {
            PARTS.add(gift(w));
        }
        PARTS.sort((a, b) -> Float.compare(a[10], b[10]));
        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = begin(g);
        Iterator<float[]> it = PARTS.iterator();
        while (it.hasNext()) {
            float[] p = it.next();
            p[3] = Math.min(p[3] + 12 * dt, 45 + p[10] * 0.35f);
            p[0] += (p[2] + Mth.sin(t * 0.8f + p[12]) * 10) * dt;
            p[1] += p[3] * dt;
            p[4] += p[7] * dt;
            p[5] += p[8] * dt;
            p[6] += p[9] * dt;
            if (p[1] - p[10] > h) {
                p[13] += dt;
                if (p[13] >= 1f) {
                    it.remove();
                }
                continue;
            }
            drawGift(vc, m, p);
        }
        end(g);
    }

    private static float[] gift(int w) {
        float d = RNG.nextFloat();
        float size = 14 + d * d * 46;
        return new float[]{RNG.nextFloat() * w, -size * 2, (RNG.nextFloat() - 0.5f) * 14, 8 + RNG.nextFloat() * 14,
                RNG.nextFloat() * 6.28f, RNG.nextFloat() * 6.28f, RNG.nextFloat() * 6.28f,
                (RNG.nextFloat() - 0.5f) * 1.4f, (RNG.nextFloat() - 0.5f) * 1.8f, (RNG.nextFloat() - 0.5f) * 1.0f,
                size, RNG.nextInt(GIFT_COLORS.length), RNG.nextFloat() * 6.28f, 0};
    }

    /** Rotation X puis Y puis Z d'un point. */
    private static float[] rot(float[] v, float rx, float ry, float rz) {
        float x = v[0];
        float y = v[1];
        float z = v[2];
        float c = Mth.cos(rx);
        float s = Mth.sin(rx);
        float y1 = y * c - z * s;
        float z1 = y * s + z * c;
        c = Mth.cos(ry);
        s = Mth.sin(ry);
        float x2 = x * c + z1 * s;
        float z2 = -x * s + z1 * c;
        c = Mth.cos(rz);
        s = Mth.sin(rz);
        return new float[]{x2 * c - y1 * s, x2 * s + y1 * c, z2};
    }

    /** Cube colore avec ruban en croix et noeud, faces triees de l'arriere vers l'avant. */
    private static void drawGift(VertexConsumer vc, Matrix4f m, float[] p) {
        float sc = p[10] / 2;
        int paper = GIFT_COLORS[(int) p[11]][0];
        int ribbon = GIFT_COLORS[(int) p[11]][1];
        float[][] pts = new float[8][];
        for (int i = 0; i < 8; i++) {
            pts[i] = rot(CUBE[i], p[4], p[5], p[6]);
        }
        // Lumiere venant du haut a gauche, vers l'ecran (z negatif = vers le spectateur).
        float lx = -0.45f;
        float ly = -0.75f;
        float lz = -0.5f;
        List<float[]> order = new ArrayList<>();
        for (int f = 0; f < FACES.length; f++) {
            float[] n = new float[3];
            n[FACES[f][4]] = FACES[f][5];
            float[] rn = rot(n, p[4], p[5], p[6]);
            if (rn[2] >= 0) {
                continue;
            }
            float z = 0;
            for (int k = 0; k < 4; k++) {
                z += pts[FACES[f][k]][2];
            }
            float light = 0.5f + 0.55f * Math.max(0, rn[0] * lx + rn[1] * ly + rn[2] * lz);
            order.add(new float[]{f, z, light});
        }
        order.sort((a, b) -> Float.compare(b[1], a[1]));
        for (float[] o : order) {
            int f = (int) o[0];
            int[] fc = FACES[f];
            float[] a = pts[fc[0]];
            float[] b = pts[fc[1]];
            float[] c = pts[fc[2]];
            float[] d = pts[fc[3]];
            int col = shade(paper, o[2]);
            quad(vc, m, p[0] + a[0] * sc, p[1] + a[1] * sc, col, p[0] + b[0] * sc, p[1] + b[1] * sc, col,
                    p[0] + c[0] * sc, p[1] + c[1] * sc, col, p[0] + d[0] * sc, p[1] + d[1] * sc, col);
            int rc = shade(ribbon, o[2]);
            // Ruban : bandes dans les plans x = 0 et z = 0 (croix sur le dessus et le dessous).
            int axis = fc[4];
            for (int band = 0; band < 3; band += 2) {
                if (band == axis) {
                    continue;
                }
                float[][] q = new float[4][];
                // Coins de la bande : parametrage bilineaire de la face (u le long de a->b, v le long de a->d).
                boolean alongU = Math.abs(CUBE[fc[1]][band] - CUBE[fc[0]][band]) > 0.5f;
                for (int k = 0; k < 4; k++) {
                    float u = alongU ? 0.5f + (k == 0 || k == 3 ? -RIB : RIB) / 2 : (k == 0 || k == 3 ? 0 : 1);
                    float v = alongU ? (k < 2 ? 0 : 1) : 0.5f + (k < 2 ? -RIB : RIB) / 2;
                    q[k] = bilerp(a, b, c, d, u, v);
                }
                quad(vc, m, p[0] + q[0][0] * sc, p[1] + q[0][1] * sc, rc, p[0] + q[1][0] * sc, p[1] + q[1][1] * sc, rc,
                        p[0] + q[2][0] * sc, p[1] + q[2][1] * sc, rc, p[0] + q[3][0] * sc, p[1] + q[3][1] * sc, rc);
            }
        }
        // Noeud : deux boucles au-dessus du couvercle (y = -0.8), visibles si le dessus est tourne vers nous.
        float[] up = rot(new float[]{0, -1, 0}, p[4], p[5], p[6]);
        if (up[2] < 0.25f) {
            // Quatre boucles : deux dans le plan du ruban x, deux dans celui du ruban z.
            for (int loop = 0; loop < 4; loop++) {
                float sgn = loop % 2 == 0 ? 1 : -1;
                boolean inX = loop < 2;
                float[][] lp = {{0, -0.8f}, {0.35f * sgn, -1.35f}, {0.8f * sgn, -1.15f}, {0.45f * sgn, -0.82f}};
                float[][] q = new float[4][];
                for (int k = 0; k < 4; k++) {
                    q[k] = rot(inX ? new float[]{lp[k][0], lp[k][1], 0} : new float[]{0, lp[k][1], lp[k][0]}, p[4], p[5], p[6]);
                }
                int bc = shade(ribbon, inX ? 1.08f : 0.82f);
                quad(vc, m, p[0] + q[0][0] * sc, p[1] + q[0][1] * sc, bc, p[0] + q[1][0] * sc, p[1] + q[1][1] * sc, bc,
                        p[0] + q[2][0] * sc, p[1] + q[2][1] * sc, bc, p[0] + q[3][0] * sc, p[1] + q[3][1] * sc, bc);
            }
        }
    }

    private static float[] bilerp(float[] a, float[] b, float[] c, float[] d, float u, float v) {
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            float ab = a[i] + (b[i] - a[i]) * u;
            float dc = d[i] + (c[i] - d[i]) * u;
            out[i] = ab + (dc - ab) * v;
        }
        return out;
    }
}
