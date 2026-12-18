package fr.fallenlegion.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Texte borne a une largeur : un texte trop long est d'abord reduit (jusqu'a 75 %), puis coupe
 * avec « … ». Evite les textes qui sortent des cases ou chevauchent leur voisin.
 */
@OnlyIn(Dist.CLIENT)
public final class Txt {
    private Txt() {
    }

    /** Echelle minimale avant de couper le texte. */
    private static final float MIN_SCALE = 0.75f;
    private static final String ELLIPSIS = "…";

    /** Le texte coupe avec « … » pour tenir dans maxW pixels. */
    public static String fit(Font font, String s, int maxW) {
        if (s == null) {
            return "";
        }
        if (maxW <= 0) {
            return "";
        }
        if (font.width(s) <= maxW) {
            return s;
        }
        int ew = font.width(ELLIPSIS);
        if (maxW <= ew) {
            return font.plainSubstrByWidth(s, maxW);
        }
        return font.plainSubstrByWidth(s, maxW - ew).stripTrailing() + ELLIPSIS;
    }

    /** Largeur affichee par draw() pour ce texte borne a maxW. */
    public static int width(Font font, String s, int maxW) {
        int w = font.width(s == null ? "" : s);
        return Math.min(w, maxW);
    }

    /** Texte aligne a gauche en (x, y), borne a maxW. */
    public static void draw(GuiGraphics g, Font font, String s, int x, int y, int maxW, int color, boolean shadow) {
        if (s == null || s.isEmpty() || maxW <= 0) {
            return;
        }
        int w = font.width(s);
        if (w <= maxW) {
            g.drawString(font, s, x, y, color, shadow);
            return;
        }
        float scale = Math.max(MIN_SCALE, maxW / (float) w);
        String t = fit(font, s, (int) (maxW / scale));
        g.pose().pushPose();
        // Centre verticalement la ligne reduite sur la ligne d'origine (8 px de haut).
        g.pose().translate(x, y + (8 - 8 * scale) / 2f, 0);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, t, 0, 0, color, shadow);
        g.pose().popPose();
    }

    public static void draw(GuiGraphics g, Font font, Component c, int x, int y, int maxW, int color, boolean shadow) {
        if (c == null || maxW <= 0) {
            return;
        }
        int w = font.width(c);
        if (w <= maxW) {
            g.drawString(font, c, x, y, color, shadow);
            return;
        }
        float scale = Math.max(MIN_SCALE, maxW / (float) w);
        g.pose().pushPose();
        g.pose().translate(x, y + (8 - 8 * scale) / 2f, 0);
        g.pose().scale(scale, scale, 1f);
        int room = (int) (maxW / scale);
        if (w * scale <= maxW + 0.5f) {
            g.drawString(font, c, 0, 0, color, shadow);
        } else {
            // Style garde (gras...) sur la partie visible.
            var seq = font.split(c, Math.max(1, room - font.width(ELLIPSIS)));
            if (!seq.isEmpty()) {
                g.drawString(font, seq.get(0), 0, 0, color, shadow);
                g.drawString(font, ELLIPSIS, font.width(seq.get(0)), 0, color, shadow);
            }
        }
        g.pose().popPose();
    }

    /** Texte centre sur cx, borne a maxW. */
    public static void center(GuiGraphics g, Font font, String s, int cx, int y, int maxW, int color) {
        if (s == null || s.isEmpty()) {
            return;
        }
        int w = width(font, s, maxW);
        draw(g, font, s, cx - w / 2, y, maxW, color, true);
    }

    public static void center(GuiGraphics g, Font font, Component c, int cx, int y, int maxW, int color) {
        int w = Math.min(font.width(c), maxW);
        draw(g, font, c, cx - w / 2, y, maxW, color, true);
    }

    /** Texte aligne a droite sur right, borne a maxW. */
    public static void right(GuiGraphics g, Font font, String s, int right, int y, int maxW, int color, boolean shadow) {
        if (s == null || s.isEmpty()) {
            return;
        }
        int w = width(font, s, maxW);
        draw(g, font, s, right - w, y, maxW, color, shadow);
    }
}
