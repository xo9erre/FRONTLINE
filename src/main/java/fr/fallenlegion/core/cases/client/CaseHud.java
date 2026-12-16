package fr.fallenlegion.core.cases.client;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.cases.S2CCaseOpenPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/** Roulette d'ouverture de caisse, facon CS:GO : une bande de cartes qui defile et ralentit jusqu'au lot gagne. */
public class CaseHud implements IGuiOverlay {

    private static final int CW = 84;      // largeur d'une carte
    private static final int PITCH = 88;   // ecart entre deux cartes
    private static final int CH = 44;      // hauteur d'une carte

    private boolean failed;

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int w, int h) {
        if (failed) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.options.hideGui) {
                return;
            }
            S2CCaseOpenPacket p = CaseClientCache.get();
            if (p == null) {
                return;
            }
            Font font = mc.font;
            long el = CaseClientCache.elapsedMs();
            int cx = w / 2;
            int y = h / 2 - 70;

            g.fill(0, y - 24, w, y + CH + 16, 0xC0101018);
            g.drawCenteredString(font, p.caseName, cx, y - 17, 0xFFFFFFFF);

            double prog = Math.min(1.0, el / (double) p.durationMs);
            double ease = 1.0 - Math.pow(1.0 - prog, 4);
            double jitter = (p.offsetPermille / 1000.0 - 0.5) * (CW * 0.8);
            double startLeft = cx - CW / 2.0;
            double finalLeft = cx - (p.winnerIndex * PITCH + CW / 2.0 + jitter);
            double left0 = startLeft + (finalLeft - startLeft) * ease;

            for (int i = 0; i < p.cards.size(); i++) {
                int x = (int) Math.round(left0 + i * PITCH);
                if (x > w || x + CW < 0) {
                    continue;
                }
                S2CCaseOpenPacket.Card c = p.cards.get(i);
                int dark = 0xFF000000 | (((c.rgb >> 16 & 255) * 30 / 100) << 16) | (((c.rgb >> 8 & 255) * 30 / 100) << 8) | ((c.rgb & 255) * 30 / 100);
                g.fill(x, y, x + CW, y + CH, dark);
                g.fill(x, y + CH - 4, x + CW, y + CH, 0xFF000000 | c.rgb);
                String[] lines = wrap(font, c.label, CW - 8);
                if (lines.length == 1) {
                    g.drawCenteredString(font, lines[0], x + CW / 2, y + 15, 0xFFFFFFFF);
                } else {
                    g.drawCenteredString(font, lines[0], x + CW / 2, y + 8, 0xFFFFFFFF);
                    g.drawCenteredString(font, lines[1], x + CW / 2, y + 21, 0xFFFFFFFF);
                }
            }
            // repere central
            g.fill(cx - 1, y - 8, cx + 1, y + CH + 8, 0xFFFFD83A);

            if (el >= p.durationMs) {
                int ry = y + CH + 22;
                g.fill(cx - 150, ry - 4, cx + 150, ry + 34, 0xD0101018);
                g.fill(cx - 150, ry + 30, cx + 150, ry + 34, 0xFF000000 | p.resultRgb);
                g.drawCenteredString(font, "Tu as obtenu :", cx, ry, 0xFFFFFFFF);
                g.drawCenteredString(font, fit(font, p.resultLabel, 290) + "  [" + p.resultTier + "]", cx, ry + 14, 0xFF000000 | p.resultRgb);
            }
        } catch (Throwable t) {
            failed = true;
            LrBridge.LOGGER.warn("[FallenLegion] Animation de caisse desactivee apres une erreur : {}", String.valueOf(t));
        }
    }

    /** Coupe un libelle trop long en deux lignes (au dernier espace qui tient), chaque ligne etant raccourcie si besoin. */
    private static String[] wrap(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return new String[]{text};
        }
        int cut = -1;
        for (int i = 1; i < text.length(); i++) {
            if (text.charAt(i) == ' ' && font.width(text.substring(0, i)) <= maxWidth) {
                cut = i;
            }
        }
        if (cut < 0) {
            return new String[]{fit(font, text, maxWidth)};
        }
        return new String[]{fit(font, text.substring(0, cut), maxWidth), fit(font, text.substring(cut + 1), maxWidth)};
    }

    private static String fit(Font font, String text, int maxWidth) {
        String t = text;
        boolean cut = false;
        while (font.width(t) > maxWidth && t.length() > 3) {
            t = t.substring(0, t.length() - 1);
            cut = true;
        }
        return cut ? t.substring(0, Math.max(1, t.length() - 1)) + ".." : t;
    }
}
