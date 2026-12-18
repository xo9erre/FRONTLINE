package fr.fallenlegion.client;

import net.minecraft.ChatFormatting;

import fr.fallenlegion.net.C2SCrates;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCrateRoll;
import fr.fallenlegion.net.S2CCrates;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu des caisses : liste a gauche (APERCU puis stock), a droite l'apercu de toutes les caisses
 * (raretes et icones) ou le contenu de la caisse choisie (icone, nom, rarete, chance) avec OUVRIR,
 * infos des sources en bas. A l'ouverture : roulette avec icones.
 */
@OnlyIn(Dist.CLIENT)
public class CratesScreen extends Screen {
    private static final int ACCENT = 0xFFFFAA00;
    private static final int ROW_H = 22;
    private static final int TILE_W = 56;
    private static final int TILE_H = 58;
    private static final int CARD_W = 76;
    private static final int CARD_H = 84;
    private static final int GAP = 4;
    private static final String OVERVIEW = "__apercu";
    private static final int ICON = 18;

    private String selected = OVERVIEW;
    private int scroll;
    /** Defilement de la colonne MES CAISSES (molette au-dessus de la liste). */
    private int listScroll;

    private S2CCrateRoll roll;
    private long rollStart;
    private int lastTickCard = -1;
    private boolean rollDone;

    public CratesScreen() {
        super(Component.literal("Caisses"));
    }

    @Override
    protected void init() {
        FlNetwork.sendToServer(new C2SCrates(false, ""));
    }

    // ------------------------------------------------------------------ geometrie

    private int listW() {
        return Mth.clamp(width / 4, 110, 170);
    }

    private static final int LIST_TOP = 42;

    private int listBottom() {
        return height - 90;
    }

    /** Hauteur totale de la liste (APERCU + caisses) moins la place visible. */
    private int listMaxScroll(S2CCrates s) {
        int total = (s.cases.size() + 1) * ROW_H;
        return Math.max(0, total - (listBottom() - LIST_TOP));
    }

    private boolean inList(double mx, double my) {
        return mx >= 10 && mx < 10 + listW() && my >= LIST_TOP && my < listBottom();
    }

    private int[] openButton() {
        int lx = 10 + listW() + 10;
        int rw = width - lx - 10;
        return new int[]{lx + rw - 130, height - 34, 120, 22};
    }

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private S2CCrates.Case current(S2CCrates s) {
        if (s == null || s.cases.isEmpty()) {
            return null;
        }
        for (S2CCrates.Case c : s.cases) {
            if (c.id().equals(selected)) {
                return c;
            }
        }
        if (!OVERVIEW.equals(selected)) {
            selected = OVERVIEW;
        }
        return null;
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, ACCENT);
        g.drawCenteredString(font, "CAISSES", width / 2, 7, ACCENT);
        S2CCrates s = ClientCrates.state();
        if (s == null) {
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
        } else if (!s.available) {
            g.drawCenteredString(font, "Caisses indisponibles sur le serveur.",
                    width / 2, height / 2, 0xFFFF5555);
        } else if (s.cases.isEmpty()) {
            Txt.center(g, font, "Aucune caisse configuree (config/fallenlegion-cases.json).", width / 2, height / 2, width - 20, 0xFFAAAAAA);
        } else {
            renderList(g, s, mouseX, mouseY);
            S2CCrates.Case c = current(s);
            if (c == null) {
                renderOverview(g, s, mouseX, mouseY);
            } else {
                renderContent(g, c, mouseX, mouseY);
            }
            renderInfo(g, s);
        }
        super.render(g, mouseX, mouseY, partial);
        if (roll != null) {
            renderRoll(g, mouseX, mouseY);
        }
    }

    private void renderList(GuiGraphics g, S2CCrates s, int mx, int my) {
        int x = 10;
        int w = listW();
        int bottom = listBottom();
        g.drawString(font, "MES CAISSES", x, LIST_TOP - 12, 0xFF888888, false);
        int max = listMaxScroll(s);
        listScroll = Mth.clamp(listScroll, 0, max);
        boolean canHover = roll == null && inList(mx, my);
        g.enableScissor(x, LIST_TOP, x + w + 4, bottom);
        int y = LIST_TOP - listScroll;
        boolean ovSel = OVERVIEW.equals(selected);
        boolean ovHover = canHover && mx < x + w && my >= y && my < y + ROW_H - 2;
        g.fill(x, y, x + w, y + ROW_H - 2, ovSel ? 0xE0303030 : ovHover ? 0xE0262626 : 0xD0181818);
        g.fill(x, y, x + 3, y + ROW_H - 2, ACCENT);
        if (ovSel) {
            g.fill(x + w - 1, y, x + w, y + ROW_H - 2, ACCENT);
        }
        g.drawString(font, "APERCU", x + 8, y + 6, ACCENT, false);
        String tot = "x" + ClientCrates.total();
        g.drawString(font, tot, x + w - font.width(tot) - 5 - (max > 0 ? 4 : 0), y + 6, 0xFF888888, false);
        y += ROW_H;
        for (S2CCrates.Case c : s.cases) {
            if (y >= bottom) {
                break;
            }
            if (y + ROW_H > LIST_TOP) {
                boolean sel = c.id().equals(selected);
                boolean hover = canHover && my >= y && my < y + ROW_H - 2;
                boolean empty = c.count() <= 0;
                g.fill(x, y, x + w, y + ROW_H - 2, sel ? 0xE0303030 : hover ? 0xE0262626 : 0xD0181818);
                g.fill(x, y, x + 3, y + ROW_H - 2, 0xFF000000 | c.rgb());
                if (sel) {
                    g.fill(x + w - 1, y, x + w, y + ROW_H - 2, ACCENT);
                }
                String count = "x" + c.count();
                int cw = font.width(count);
                int right = x + w - 5 - (max > 0 ? 4 : 0);
                Txt.draw(g, font, c.name(), x + 8, y + 6, right - cw - x - 11, empty ? 0xFF777777 : 0xFFFFFFFF, false);
                g.drawString(font, count, right - cw, y + 6, empty ? 0xFF555555 : ACCENT, false);
            }
            y += ROW_H;
        }
        g.disableScissor();
        if (max > 0) {
            // Barre de defilement a droite de la liste.
            int trackH = bottom - LIST_TOP;
            int thumbH = Math.max(16, trackH * trackH / (trackH + max));
            int thumbY = LIST_TOP + (trackH - thumbH) * listScroll / max;
            g.fill(x + w - 3, LIST_TOP, x + w - 1, bottom, 0x60FFFFFF);
            g.fill(x + w - 3, thumbY, x + w - 1, thumbY + thumbH, ACCENT);
        }
    }

    private void renderContent(GuiGraphics g, S2CCrates.Case c, int mx, int my) {
        if (c == null) {
            return;
        }
        int lx = 10 + listW() + 10;
        int rw = width - lx - 10;
        int top = 32;
        String sub = c.count() > 0 ? c.count() + " a ouvrir" : "Aucune en stock";
        Txt.draw(g, font, c.name().toUpperCase(Locale.ROOT), lx, top - 2, rw - font.width(sub) - 10, 0xFF000000 | c.rgb(), false);
        g.drawString(font, sub, lx + rw - font.width(sub), top - 2, 0xFF888888, false);
        int gy = top + 12;
        int bottom = height - 92;
        int cols = Math.max(1, (rw + 4) / (TILE_W + 4));
        int rows = (c.loots().size() + cols - 1) / cols;
        int maxScroll = Math.max(0, rows * (TILE_H + 4) - (bottom - gy));
        scroll = Mth.clamp(scroll, 0, maxScroll);
        g.enableScissor(lx, gy, lx + rw, bottom);
        String hoverText = null;
        for (int i = 0; i < c.loots().size(); i++) {
            S2CCrates.Loot l = c.loots().get(i);
            int tx = lx + (i % cols) * (TILE_W + 4);
            int ty = gy + (i / cols) * (TILE_H + 4) - scroll;
            if (ty + TILE_H < gy || ty > bottom) {
                continue;
            }
            drawTile(g, l, tx, ty, TILE_W, TILE_H, true);
            if (roll == null && mx >= tx && mx < tx + TILE_W && my >= ty && my < ty + TILE_H && my >= gy && my < bottom) {
                hoverText = l.label() + "  [" + l.tier() + "]  " + pct(l.pct());
            }
        }
        g.disableScissor();
        if (hoverText != null) {
            g.renderTooltip(font, Component.literal(hoverText), mx, my);
        }
        int[] b = openButton();
        boolean can = c.count() > 0 && roll == null;
        ClientHooks.drawButton(g, font, b, can ? "OUVRIR" : "AUCUNE CAISSE", can ? 0xFF55FF55 : 0xFF666666, can && inside(b, mx, my));
    }

    /** Totaux par rarete d'une caisse, du plus frequent au plus rare : label -> {rgb, pct}. */
    private static List<Map.Entry<String, double[]>> tiersOf(S2CCrates.Case c) {
        Map<String, double[]> m = new LinkedHashMap<>();
        for (S2CCrates.Loot l : c.loots()) {
            double[] v = m.computeIfAbsent(l.tier(), k -> new double[]{l.rgb(), 0});
            v[1] += l.pct();
        }
        List<Map.Entry<String, double[]>> out = new ArrayList<>(m.entrySet());
        out.sort((a, b) -> Double.compare(b.getValue()[1], a.getValue()[1]));
        return out;
    }

    private int overviewBlockH(S2CCrates.Case c, int rw) {
        int perRow = Math.max(1, (rw - 8) / (ICON + 2));
        int rows = (c.loots().size() + perRow - 1) / perRow;
        return 12 + 6 + 12 + rows * (ICON + 2) + 10;
    }

    /** Apercu : chaque caisse avec sa barre de raretes, le detail des chances et les icones de ses lots. */
    private void renderOverview(GuiGraphics g, S2CCrates s, int mx, int my) {
        int lx = 10 + listW() + 10;
        int rw = width - lx - 10;
        int top = 32;
        g.drawString(font, "APERCU DES CAISSES", lx, top - 2, ACCENT, false);
        String hint = "Clique une caisse pour l'ouvrir";
        Txt.right(g, font, hint, lx + rw, top - 2, rw - font.width("APERCU DES CAISSES") - 10, 0xFF888888, false);
        int gy = top + 12;
        int bottom = height - 92;
        int total = 0;
        for (S2CCrates.Case c : s.cases) {
            total += overviewBlockH(c, rw);
        }
        scroll = Mth.clamp(scroll, 0, Math.max(0, total - (bottom - gy)));
        g.enableScissor(lx, gy, lx + rw, bottom);
        String tip = null;
        int y = gy - scroll;
        for (S2CCrates.Case c : s.cases) {
            int bh = overviewBlockH(c, rw);
            if (y + bh >= gy && y <= bottom) {
                boolean hoverHead = roll == null && mx >= lx && mx < lx + rw && my >= y && my < y + 12 && my >= gy && my < bottom;
                g.fill(lx, y, lx + rw, y + bh - 4, hoverHead ? 0xD0262626 : 0xC0161616);
                g.fill(lx, y, lx + 2, y + bh - 4, 0xFF000000 | c.rgb());
                String cnt = c.count() > 0 ? "x" + c.count() : "aucune";
                Txt.draw(g, font, c.name().toUpperCase(Locale.ROOT), lx + 6, y + 3, rw - font.width(cnt) - 18, 0xFF000000 | c.rgb(), false);
                g.drawString(font, cnt, lx + rw - font.width(cnt) - 5, y + 3, c.count() > 0 ? ACCENT : 0xFF555555, false);
                // Barre des raretes
                List<Map.Entry<String, double[]>> tiers = tiersOf(c);
                int bx = lx + 6;
                int bw = rw - 12;
                int by = y + 14;
                double sum = 0;
                for (Map.Entry<String, double[]> t : tiers) {
                    sum += t.getValue()[1];
                }
                int cx = bx;
                for (int i = 0; i < tiers.size(); i++) {
                    double[] v = tiers.get(i).getValue();
                    int segW = i == tiers.size() - 1 ? bx + bw - cx : (int) Math.round(bw * v[1] / Math.max(1e-9, sum));
                    segW = Math.max(2, segW);
                    g.fill(cx, by, Math.min(bx + bw, cx + segW), by + 4, 0xFF000000 | (int) v[0]);
                    if (roll == null && mx >= cx && mx < cx + segW && my >= by - 1 && my < by + 5 && my >= gy && my < bottom) {
                        tip = tiers.get(i).getKey() + " : " + pct(v[1]);
                    }
                    cx += segW;
                }
                // Chances par rarete, en texte
                int tx = bx;
                int ty = y + 20;
                for (Map.Entry<String, double[]> t : tiers) {
                    String lab = t.getKey() + " " + pct(t.getValue()[1]);
                    int lw = font.width(lab);
                    if (tx + lw > bx + bw) {
                        break;
                    }
                    g.drawString(font, lab, tx, ty, 0xFF000000 | (int) t.getValue()[0], false);
                    tx += lw + 8;
                }
                // Icones des lots, du plus rare au plus frequent
                List<S2CCrates.Loot> loots = c.loots();
                int perRow = Math.max(1, (rw - 8) / (ICON + 2));
                for (int i = 0; i < loots.size(); i++) {
                    S2CCrates.Loot l = loots.get(i);
                    int ix = bx + (i % perRow) * (ICON + 2);
                    int iy = y + 31 + (i / perRow) * (ICON + 2);
                    g.fill(ix, iy, ix + ICON, iy + ICON, 0x60000000 | (l.rgb() & 0xFFFFFF));
                    g.fill(ix, iy + ICON - 2, ix + ICON, iy + ICON, 0xFF000000 | l.rgb());
                    g.renderItem(ClientCrates.icon(l), ix + 1, iy + 1);
                    if (roll == null && mx >= ix && mx < ix + ICON && my >= iy && my < iy + ICON && my >= gy && my < bottom) {
                        tip = l.label() + "  [" + l.tier() + "]  " + pct(l.pct());
                    }
                }
            }
            y += bh;
        }
        g.disableScissor();
        if (tip != null) {
            g.renderTooltip(font, Component.literal(tip), mx, my);
        }
    }

    /** Caisse dont l'en-tete est sous la souris dans l'apercu, sinon null. */
    private S2CCrates.Case overviewHit(S2CCrates s, double mx, double my) {
        int lx = 10 + listW() + 10;
        int rw = width - lx - 10;
        int gy = 44;
        int bottom = height - 92;
        if (mx < lx || mx >= lx + rw || my < gy || my >= bottom) {
            return null;
        }
        int y = gy - scroll;
        for (S2CCrates.Case c : s.cases) {
            int bh = overviewBlockH(c, rw);
            if (my >= y && my < y + bh - 4) {
                return c;
            }
            y += bh;
        }
        return null;
    }

    private static String pct(double p) {
        return p >= 10 ? String.format(Locale.ROOT, "%.0f%%", p) : p >= 1 ? String.format(Locale.ROOT, "%.1f%%", p)
                : String.format(Locale.ROOT, "%.2f%%", p);
    }

    /** Tuile d'un lot : fond, icone x2, nom, chance, barre de rarete. */
    private void drawTile(GuiGraphics g, S2CCrates.Loot l, int x, int y, int w, int h, boolean showPct) {
        int rgb = 0xFF000000 | l.rgb();
        g.fillGradient(x, y, x + w, y + h, 0xE01C1C1C, 0x60000000 | (l.rgb() & 0xFFFFFF));
        g.fill(x, y + h - 3, x + w, y + h, rgb);
        ItemStack icon = ClientCrates.icon(l);
        g.pose().pushPose();
        float scale = Math.min(2F, (h - 26) / 16F);
        g.pose().translate(x + w / 2F - 8 * scale, y + 4, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        Txt.center(g, font, l.label(), x + w / 2, y + h - (showPct ? 22 : 13), w - 4, 0xFFFFFFFF);
        if (showPct) {
            g.drawCenteredString(font, pct(l.pct()), x + w / 2, y + h - 12, rgb);
        }
        g.pose().popPose();
    }

    /** Bas de l'ecran : serie de connexions puis une carte par source de caisses. */
    private void renderInfo(GuiGraphics g, S2CCrates s) {
        int x0 = 10;
        int w = width - 20;
        int y = height - 86;
        g.fill(x0, y - 3, x0 + w, y - 2, 0x40FFFFFF);
        List<String[]> cards = new ArrayList<>();
        for (String line : s.info) {
            if (line.startsWith("@serie|")) {
                String[] p = line.split("\\|", -1);
                int streak = parse(p, 1);
                int best = parse(p, 2);
                boolean today = parse(p, 3) == 1;
                g.drawString(font, Component.literal("CONNEXIONS").withStyle(ChatFormatting.BOLD), x0, y, ACCENT, false);
                String txt = streak + (streak > 1 ? " jours" : " jour") + " d'affilée · record " + best + (today ? " · aujourd'hui OK" : "");
                int txtMax = w - 70 - 80;
                Txt.draw(g, font, txt, x0 + 70, y, txtMax, 0xFFDDDDDD, false);
                // Les 7 jours de la semaine en cours de serie.
                int dx = x0 + 70 + Txt.width(font, txt, txtMax) + 10;
                int inWeek = streak == 0 ? 0 : ((streak - 1) % 7) + 1;
                for (int i = 0; i < 7; i++) {
                    int c = i < inWeek ? 0xFF55D66B : 0xFF333333;
                    g.fill(dx + i * 10, y, dx + i * 10 + 8, y + 8, c);
                }
            } else if (line.startsWith("#")) {
                cards.add(line.substring(1).split("\\|", -1));
            } else if (!line.isBlank()) {
                cards.add(new String[]{"", line.trim(), "", "0", "0", ""});
            }
        }
        if (cards.isEmpty()) {
            return;
        }
        int cols = Mth.clamp(w / 150, 2, 4);
        int gap = 4;
        int cw = (w - (cols - 1) * gap) / cols;
        int ch = 24;
        int top = y + 12;
        for (int i = 0; i < cards.size(); i++) {
            String[] c = cards.get(i);
            int cx = x0 + (i % cols) * (cw + gap);
            int cy = top + (i / cols) * (ch + 2);
            if (cy + ch > height) {
                break;
            }
            int rgb = 0xFF000000 | caseRgb(s, c[0]);
            int cur = parse(c, 3);
            int max = parse(c, 4);
            boolean done = max > 0 && cur >= max;
            g.fill(cx, cy, cx + cw, cy + ch, done ? 0xD0182214 : 0xD0161616);
            g.fill(cx, cy, cx + 2, cy + ch, rgb);
            String state = c.length > 5 ? c[5] : "";
            int sw = font.width(state);
            Txt.draw(g, font, c[1], cx + 6, cy + 3, cw - sw - 14, rgb, false);
            g.drawString(font, state, cx + cw - sw - 4, cy + 3, done ? 0xFF55D66B : 0xFFBBBBBB, false);
            Txt.draw(g, font, c.length > 2 ? c[2] : "", cx + 6, cy + 13, cw - 10, 0xFF8A8A8A, false);
            if (max > 0) {
                int bw = (int) ((cw - 2) * Math.min(1f, cur / (float) max));
                g.fill(cx + 2, cy + ch - 2, cx + cw, cy + ch, 0xFF262626);
                g.fill(cx + 2, cy + ch - 2, cx + 2 + bw, cy + ch, done ? 0xFF55D66B : rgb);
            }
        }
    }

    private static int parse(String[] p, int i) {
        try {
            return i < p.length ? Integer.parseInt(p[i].trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int caseRgb(S2CCrates s, String id) {
        for (S2CCrates.Case c : s.cases) {
            if (c.id().equalsIgnoreCase(id)) {
                return c.rgb() & 0xFFFFFF;
            }
        }
        return 0xBEF232;
    }

    // ------------------------------------------------------------------ roulette

    public void startRoll(S2CCrateRoll r) {
        roll = r;
        rollStart = System.currentTimeMillis();
        lastTickCard = -1;
        rollDone = false;
    }

    private static float ease(float t) {
        float u = 1 - t;
        return 1 - u * u * u * u;
    }

    private void renderRoll(GuiGraphics g, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, width, height, 0xE0000000);
        int cy = height / 2;
        Txt.center(g, font, roll.caseName.toUpperCase(Locale.ROOT), width / 2, cy - CARD_H / 2 - 22, width - 20, ACCENT);

        float t = Math.min(1F, (System.currentTimeMillis() - rollStart) / (float) Math.max(1, roll.durationMs));
        int step = CARD_W + GAP;
        // Position finale : l'aiguille (centre de l'ecran) tombe dans la carte gagnante, pas forcement au milieu.
        float target = roll.winIndex * step + 6 + (CARD_W - 12) * (roll.offset / 1000F);
        float pos = target * ease(t);
        int card = (int) (pos / step);
        if (card != lastTickCard) {
            lastTickCard = card;
            if (t < 1F) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.6F, 0.25F));
            }
        }
        int stripX = (int) (width / 2F - pos);
        int top = cy - CARD_H / 2;
        g.fill(0, top - 4, width, top + CARD_H + 4, 0xFF0C0C0C);
        g.enableScissor(0, top - 4, width, top + CARD_H + 4);
        List<S2CCrates.Loot> cards = roll.cards;
        for (int i = 0; i < cards.size(); i++) {
            int x = stripX + i * step;
            if (x + CARD_W < 0 || x > width) {
                continue;
            }
            drawTile(g, cards.get(i), x, top, CARD_W, CARD_H, false);
            if (rollDone && i == roll.winIndex) {
                int c = 0xFF000000 | roll.tierRgb;
                g.fill(x - 2, top - 2, x + CARD_W + 2, top, c);
                g.fill(x - 2, top + CARD_H, x + CARD_W + 2, top + CARD_H + 2, c);
                g.fill(x - 2, top, x, top + CARD_H, c);
                g.fill(x + CARD_W, top, x + CARD_W + 2, top + CARD_H, c);
            }
        }
        g.disableScissor();
        // Aiguille
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(width / 2 - 1, top - 8, width / 2 + 1, top + CARD_H + 8, 0xFFFFD040);
        g.pose().popPose();

        if (t >= 1F && !rollDone) {
            rollDone = true;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.0F, 0.6F));
        }
        if (rollDone) {
            int y = top + CARD_H + 16;
            Txt.center(g, font, roll.result, width / 2, y, width - 20, 0xFF000000 | roll.tierRgb);
            g.drawCenteredString(font, roll.tierLabel.toUpperCase(Locale.ROOT), width / 2, y + 12, 0xFFAAAAAA);
            S2CCrates.Case c = current(ClientCrates.state());
            int[][] b = rollButtons();
            if (c != null && c.count() > 0) {
                ClientHooks.drawButton(g, font, b[0], "ENCORE (" + c.count() + ")", 0xFF55FF55, inside(b[0], mx, my));
            }
            ClientHooks.drawButton(g, font, b[1], "RETOUR", 0xFFFFFFFF, inside(b[1], mx, my));
        } else {
            g.drawCenteredString(font, "...", width / 2, top + CARD_H + 16, 0xFF888888);
        }
        g.pose().popPose();
    }

    private int[][] rollButtons() {
        int y = height / 2 + CARD_H / 2 + 44;
        return new int[][]{{width / 2 - 124, y, 120, 20}, {width / 2 + 4, y, 120, 20}};
    }

    // ------------------------------------------------------------------ entrees

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        if (roll != null) {
            if (rollDone) {
                int[][] b = rollButtons();
                S2CCrates.Case c = current(ClientCrates.state());
                if (c != null && c.count() > 0 && inside(b[0], mx, my)) {
                    roll = null;
                    FlNetwork.sendToServer(new C2SCrates(true, c.id()));
                } else if (inside(b[1], mx, my)) {
                    roll = null;
                }
            }
            return true;
        }
        S2CCrates s = ClientCrates.state();
        if (s == null || !s.available) {
            return super.mouseClicked(mx, my, button);
        }
        int x = 10;
        int y = LIST_TOP - listScroll;
        int w = listW();
        boolean onList = inList(mx, my);
        if (onList && my >= y && my < y + ROW_H - 2) {
            selected = OVERVIEW;
            scroll = 0;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
            return true;
        }
        y += ROW_H;
        for (S2CCrates.Case c : s.cases) {
            if (onList && my >= y && my < y + ROW_H - 2) {
                selected = c.id();
                scroll = 0;
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
                return true;
            }
            y += ROW_H;
        }
        S2CCrates.Case c = current(s);
        if (c == null) {
            S2CCrates.Case hit = overviewHit(s, mx, my);
            if (hit != null) {
                selected = hit.id();
                scroll = 0;
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
                return true;
            }
        }
        if (c != null && c.count() > 0 && inside(openButton(), mx, my)) {
            FlNetwork.sendToServer(new C2SCrates(true, c.id()));
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (roll == null) {
            S2CCrates s = ClientCrates.state();
            if (s != null && mx < 10 + listW() + 5) {
                // Molette au-dessus de la colonne de gauche : on fait defiler la liste des caisses.
                listScroll = Mth.clamp(listScroll - (int) (delta * ROW_H), 0, listMaxScroll(s));
            } else {
                scroll -= (int) (delta * 20);
            }
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        // Echap pendant la roulette : on revient au menu (le gain est deja donne).
        if (key == 256 && roll != null) {
            roll = null;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
