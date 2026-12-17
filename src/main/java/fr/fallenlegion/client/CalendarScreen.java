package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SNoel;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CNoel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu CALENDRIER DE L'AVENT : une case par jour, a ouvrir d'un clic. Les cases passees montrent
 * leur cadeau, celle du jour brille, les suivantes restent emballees (survol = contenu).
 * Le serveur decide de tout ; l'ecran affiche l'etat et envoie la demande d'ouverture.
 */
@OnlyIn(Dist.CLIENT)
public class CalendarScreen extends Screen {
    private static final int RED = 0xFFE23B3B;
    private static final int GOLD = 0xFFFFC94A;
    private static final int GREEN = 0xFF55D66B;
    private static final int COLS = 7;
    private static final int GAP = 5;
    private static final long REVEAL_MS = 1100;

    private static S2CNoel last;
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private final Screen parent;
    private int revealIdx = -1;
    private long revealAt;
    private long requestAt;
    private int tile;
    private int gridX;
    private int gridY;

    public CalendarScreen(Screen parent) {
        super(Component.literal("Calendrier de l'Avent"));
        this.parent = parent;
    }

    /** Etat recu du serveur : met a jour le menu ouvert, ou l'ouvre si demande. */
    public static void receive(S2CNoel msg) {
        last = msg;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof CalendarScreen s) {
            if (msg.revealed >= 0) {
                s.revealIdx = msg.revealed;
                s.revealAt = System.currentTimeMillis();
            }
            s.requestAt = 0;
            s.rebuildWidgets();
        } else if (msg.open) {
            mc.setScreen(new CalendarScreen(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen ? null : mc.screen));
        }
    }

    /** Event en cours (dernier etat connu) : le menu Echap affiche le bouton NOEL. */
    public static boolean eventActive() {
        return last != null && last.active;
    }

    /** Une case attend d'etre ouverte aujourd'hui. */
    public static boolean available() {
        return last != null && last.active && !last.openedToday && last.opened < last.rows.size();
    }

    private static ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec, k -> {
            ItemStack s = ClientCrates.parse(k);
            return s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.PAPER) : s;
        });
    }

    @Override
    protected void init() {
        int n = last == null ? 0 : last.rows.size();
        int rows = Math.max(1, (n + COLS - 1) / COLS);
        int byW = (width - 40 - GAP * (COLS - 1)) / COLS;
        int byH = (height - 44 - 62) / rows - GAP;
        tile = Mth.clamp(Math.min(byW, byH), 24, 52);
        gridX = (width - (COLS * tile + (COLS - 1) * GAP)) / 2;
        gridY = 44;
        int by = height - 26;
        if (available()) {
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 154, by, 150, 18,
                    "OUVRIR LA CASE " + (last.opened + 1), GOLD, b -> claim()));
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 + 4, by, 150, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        } else {
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 75, by, 150, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        }
    }

    private void claim() {
        if (!available() || System.currentTimeMillis() - requestAt < 1500) {
            return;
        }
        requestAt = System.currentTimeMillis();
        FlNetwork.sendToServer(new C2SNoel(1));
    }

    private int[] cell(int i) {
        return new int[] {gridX + (i % COLS) * (tile + GAP), gridY + (i / COLS) * (tile + GAP)};
    }

    private int hovered(double mx, double my) {
        if (last == null) {
            return -1;
        }
        for (int i = 0; i < last.rows.size(); i++) {
            int[] c = cell(i);
            if (mx >= c[0] && mx < c[0] + tile && my >= c[1] && my < c[1] + tile) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && last != null && hovered(mx, my) == last.opened && available()) {
            claim();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        long now = System.currentTimeMillis();
        snow(g, now);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, RED);
        g.drawCenteredString(font, "CALENDRIER DE L'AVENT", width / 2, 7, GOLD);
        if (last == null) {
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        if (!last.active) {
            g.drawCenteredString(font, "Pas d'event de Noël en cours.", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int n = last.rows.size();
        String sub = "Case " + Math.min(last.opened, n) + "/" + n + "  ·  fin de l'event dans " + last.daysLeft;
        g.drawCenteredString(font, sub, width / 2, 29, 0xFFB8B8B8);

        int hov = hovered(mx, my);
        for (int i = 0; i < n; i++) {
            drawTile(g, i, i == hov, now);
        }

        int infoY = gridY + ((n + COLS - 1) / COLS) * (tile + GAP) + 4;
        String pk = last.parkourDone ? "Parcours du jour : fait ✔" : "Parcours du jour : à faire (+" + last.parkourXp + " XP)";
        g.drawString(font, pk, gridX, infoY, last.parkourDone ? GREEN : 0xFFD8D8D8, false);
        String ch = "Défis de Noël : menu DÉFIS";
        g.drawString(font, ch, gridX + COLS * tile + (COLS - 1) * GAP - font.width(ch), infoY, 0xFFD8D8D8, false);
        String hint = available() ? "Clique sur la case qui brille pour l'ouvrir."
                : last.opened >= n ? "Calendrier terminé, joyeux Noël !" : "Prochaine case demain.";
        g.drawCenteredString(font, hint, width / 2, infoY + 13, available() ? GOLD : 0xFF9A9A9A);

        revealBanner(g, now);
        super.render(g, mx, my, partial);
        if (hov >= 0) {
            tooltip(g, hov, mx, my);
        }
    }

    private void drawTile(GuiGraphics g, int i, boolean hot, long now) {
        int[] c = cell(i);
        int x = c[0];
        int y = c[1];
        int n = last.rows.size();
        boolean opened = i < last.opened;
        boolean today = i == last.opened && available();
        boolean exclusive = i == n - 1;
        float pulse = (float) (0.5 + 0.5 * Math.sin(now / 260.0));

        float scale = 1f;
        boolean revealing = i == revealIdx && now - revealAt < REVEAL_MS;
        if (revealing) {
            float t = (now - revealAt) / (float) REVEAL_MS;
            scale = 1f + 0.22f * (float) Math.sin(Math.PI * Math.min(1f, t * 1.6f));
        } else if (hot && (opened || today)) {
            scale = 1.05f;
        }
        g.pose().pushPose();
        g.pose().translate(x + tile / 2f, y + tile / 2f, 0);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-tile / 2f, -tile / 2f, 0);

        int bg = opened ? 0xE0142A1A : today ? 0xE05A1219 : 0xD0161616;
        int border = opened ? 0xFF3F8F4F : today ? lerp(0xFFB8862A, 0xFFFFE08A, pulse) : exclusive ? 0xFF8A6A22 : 0xFF2C2C2C;
        g.fill(0, 0, tile, tile, bg);
        frame(g, 0, 0, tile, tile, border);
        if (today) {
            frame(g, -1, -1, tile + 1, tile + 1, (((int) (pulse * 120)) << 24) | 0xFFD45A);
        }

        if (opened) {
            g.pose().pushPose();
            float s = tile / 26f;
            g.pose().translate(tile / 2f - 8 * s, tile / 2f - 8 * s + 2, 0);
            g.pose().scale(s, s, 1f);
            g.renderItem(icon(last.rows.get(i).icon()), 0, 0);
            g.pose().popPose();
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, "✔", tile - font.width("✔") - 2, 2, GREEN, false);
            g.pose().popPose();
        } else {
            boolean tomorrow = i == last.opened && last.openedToday;
            int box = today ? RED : tomorrow ? 0xFF6A2A2E : 0xFF3A3A3A;
            int ribbon = today ? GOLD : exclusive ? 0xFFB08A30 : tomorrow ? 0xFF8A7A50 : 0xFF5A5A5A;
            gift(g, tile / 2, tile / 2 + 2, Math.max(8, tile / 2 - 2), box, ribbon);
            if (today && tile >= 30) {
                small(g, "OUVRIR", tile / 2, tile - 7, GOLD);
            } else if (tomorrow && tile >= 30) {
                small(g, "DEMAIN", tile / 2, tile - 7, 0xFFB0B0B0);
            }
            if (exclusive) {
                g.drawString(font, "★", tile - font.width("★") - 2, 2, GOLD, false);
            }
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.drawString(font, String.valueOf(i + 1), 3, 3, opened ? 0xFF9AD6A6 : today ? 0xFFFFFFFF : 0xFF8A8A8A, false);
        g.pose().popPose();

        if (revealing) {
            float t = (now - revealAt) / (float) REVEAL_MS;
            int a = (int) (200 * Math.max(0f, 1f - t * 2.2f));
            if (a > 0) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 250);
                g.fill(0, 0, tile, tile, (a << 24) | 0xFFFFFF);
                g.pose().popPose();
            }
        }
        g.pose().popPose();

        if (revealing) {
            sparks(g, x + tile / 2f, y + tile / 2f, (now - revealAt) / (float) REVEAL_MS);
        }
    }

    /** Paquet cadeau dessine : boite, ruban en croix et noeud. */
    private static void gift(GuiGraphics g, int cx, int cy, int half, int box, int ribbon) {
        int top = cy - half + half / 3;
        g.fill(cx - half, top, cx + half, cy + half, box);
        g.fill(cx - half - 1, top - 3, cx + half + 1, top + 1, darker(box));
        int rw = Math.max(1, half / 4);
        g.fill(cx - rw, top - 3, cx + rw, cy + half, ribbon);
        g.fill(cx - half, cy + 1 - rw, cx + half, cy + 1 + rw, ribbon);
        int bow = Math.max(2, half / 3);
        g.fill(cx - bow - rw, top - 3 - bow, cx - rw, top - 3, ribbon);
        g.fill(cx + rw, top - 3 - bow, cx + bow + rw, top - 3, ribbon);
    }

    private void small(GuiGraphics g, String s, int cx, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, y, 200);
        g.pose().scale(0.5f, 0.5f, 1f);
        g.drawString(font, s, -font.width(s) / 2, 0, color, false);
        g.pose().popPose();
    }

    private static void frame(GuiGraphics g, int x0, int y0, int x1, int y1, int c) {
        g.fill(x0, y0, x1, y0 + 1, c);
        g.fill(x0, y1 - 1, x1, y1, c);
        g.fill(x0, y0, x0 + 1, y1, c);
        g.fill(x1 - 1, y0, x1, y1, c);
    }

    private static void sparks(GuiGraphics g, float cx, float cy, float t) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        for (int k = 0; k < 18; k++) {
            double ang = k * (Math.PI * 2 / 18) + k * 0.37;
            float dist = 6 + t * (28 + (k % 4) * 9);
            int px = (int) (cx + Math.cos(ang) * dist);
            int py = (int) (cy + Math.sin(ang) * dist + t * t * 14);
            int a = (int) (255 * Math.max(0f, 1f - t));
            int col = (k % 3 == 0 ? 0xFFFFFF : k % 3 == 1 ? 0xFFD45A : 0xFF5A5A);
            int sz = k % 2 == 0 ? 2 : 1;
            g.fill(px, py, px + sz, py + sz, (a << 24) | col);
        }
        g.pose().popPose();
    }

    private void snow(GuiGraphics g, long now) {
        for (int k = 0; k < 70; k++) {
            long h = k * 2654435761L;
            float speed = 12 + (h >>> 8 & 15);
            float x = (h >>> 4 & 0xFFFF) / 65535f * width + (float) Math.sin(now / 1400.0 + k) * 6;
            float y = ((now / 1000f) * speed + (h >>> 20 & 0x3FF)) % (height + 10) - 5;
            int a = 60 + (int) (h >>> 12 & 63);
            int sz = (h & 3) == 0 ? 2 : 1;
            g.fill((int) x, (int) y, (int) x + sz, (int) y + sz, (a << 24) | 0xFFFFFF);
        }
    }

    private void revealBanner(GuiGraphics g, long now) {
        if (revealIdx < 0 || revealIdx >= last.rows.size()) {
            return;
        }
        long dt = now - revealAt;
        if (dt < 350 || dt > 5500) {
            return;
        }
        float a = Math.min(1f, (dt - 350) / 250f) * Math.min(1f, (5500 - dt) / 500f);
        int alpha = (int) (a * 235);
        S2CNoel.Row r = last.rows.get(revealIdx);
        String title = "Case " + (revealIdx + 1) + " : " + r.label();
        String det = String.join("  ·  ", r.details());
        int w = Math.max(font.width(title), font.width(det)) + 24;
        int bx = width / 2 - w / 2;
        int by = height - 58;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(bx, by, bx + w, by + 26, (alpha << 24) | 0x1A0C0E);
        int edge = ((int) (a * 255) << 24) | (GOLD & 0xFFFFFF);
        frame(g, bx, by, bx + w, by + 26, edge);
        if (alpha > 8) {
            g.drawCenteredString(font, title, width / 2, by + 4, ((int) (a * 255) << 24) | (GOLD & 0xFFFFFF));
            g.drawCenteredString(font, det, width / 2, by + 15, ((int) (a * 255) << 24) | 0xE0E0E0);
        }
        g.pose().popPose();
    }

    private void tooltip(GuiGraphics g, int i, int mx, int my) {
        S2CNoel.Row r = last.rows.get(i);
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal("Case " + (i + 1) + " : " + r.label()).withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
        for (String d : r.details()) {
            lines.add(Component.literal(d).withStyle(Style.EMPTY.withColor(0xD8D8D8)));
        }
        String st;
        int col;
        if (i < last.opened) {
            st = "Ouverte";
            col = GREEN;
        } else if (i == last.opened && available()) {
            st = "À ouvrir aujourd'hui : clic gauche";
            col = GOLD;
        } else {
            int days = i - last.opened + (last.openedToday ? 1 : 0);
            st = days <= 1 ? "Demain" : "Dans " + days + " jours";
            col = 0x9A9A9A;
        }
        lines.add(Component.literal(st).withStyle(Style.EMPTY.withColor(col & 0xFFFFFF)));
        if (i == last.rows.size() - 1) {
            lines.add(Component.literal("★ Exclusif de l'event").withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
        }
        g.renderComponentTooltip(font, lines, mx, my);
    }

    private static int lerp(int a, int b, float t) {
        int ar = a >> 16 & 255;
        int ag = a >> 8 & 255;
        int ab = a & 255;
        int r = (int) (ar + ((b >> 16 & 255) - ar) * t);
        int gg = (int) (ag + ((b >> 8 & 255) - ag) * t);
        int bb = (int) (ab + ((b & 255) - ab) * t);
        return 0xFF000000 | r << 16 | gg << 8 | bb;
    }

    private static int darker(int c) {
        return 0xFF000000 | ((c >> 16 & 255) * 3 / 4) << 16 | ((c >> 8 & 255) * 3 / 4) << 8 | (c & 255) * 3 / 4;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}
