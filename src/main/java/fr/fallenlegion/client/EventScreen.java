package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SNoel;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCrates;
import fr.fallenlegion.net.S2CEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu EVENEMENT (Noel) : points et place, bouton du calendrier, defis de Noel en direct, classement,
 * et une vitrine qui fait defiler les recompenses (classement, series, caisse de Noel).
 * Rafraichi toutes les 2 s tant qu'il est ouvert ; le serveur pousse aussi chaque progression.
 */
@OnlyIn(Dist.CLIENT)
public class EventScreen extends Screen {
    static final int RED = 0xFFE23B3B;
    static final int GOLD = 0xFFFFC94A;
    static final int GREEN = 0xFF55D66B;
    private static final int PANEL = 0xC0101418;
    private static final int[] PODIUM = {0xFFFFD24A, 0xFFD2DAE6, 0xFFD68C50};
    private static final long SLIDE_MS = 4500;

    private static S2CEvent last;
    private static List<S2CEvent.Reward> rewards = List.of();
    private static List<S2CEvent.Reward> streaks = List.of();
    private static List<S2CCrates.Loot> loots = List.of();
    private static List<String> rules = List.of();
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private final Screen parent;
    private int ticks;
    /** Progression affichee (glisse vers la vraie) et instant du dernier gain, par defi. */
    private final Map<String, Float> shown = new HashMap<>();
    private final Map<String, Long> gained = new HashMap<>();
    private long slideStart = System.currentTimeMillis();
    private int slideOffset;
    private int carX0;
    private int carY0;
    private int carX1;
    private int carY1;

    public EventScreen(Screen parent) {
        super(Component.literal("Événement"));
        this.parent = parent;
    }

    public static void receive(S2CEvent msg) {
        S2CEvent before = last;
        last = msg;
        if (msg.full) {
            rewards = msg.rewards;
            streaks = msg.streaks;
            loots = msg.loots;
            rules = msg.pointRules;
        }
        EventHud.onUpdate(before, msg);
        if (Minecraft.getInstance().screen instanceof EventScreen s) {
            s.layout();
        }
    }

    public static S2CEvent state() {
        return last;
    }

    static ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec == null ? "" : spec, k -> {
            ItemStack s = k.isEmpty() ? ItemStack.EMPTY : ClientCrates.parse(k);
            return s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.PAPER) : s;
        });
    }

    @Override
    protected void init() {
        FlNetwork.sendToServer(new C2SNoel(2));
        layout();
    }

    private void layout() {
        clearWidgets();
        int[] c = cols();
        int bx = c[0] + 8;
        int bw = c[1] - c[0] - 16;
        boolean gift = CalendarScreen.available();
        String label = gift ? "OUVRIR LA CASE DU JOUR" : "CALENDRIER DE L'AVENT";
        addRenderableWidget(new FlPauseScreen.FlButton(bx, topY() + 74, bw, 18, label, gift ? GREEN : GOLD,
                b -> Minecraft.getInstance().setScreen(new CalendarScreen(this))));
        addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 75, height - 22, 150, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
    }

    @Override
    public void tick() {
        if (++ticks % 40 == 0) {
            FlNetwork.sendToServer(new C2SNoel(3));
        }
    }

    // ------------------------------------------------------------------ mise en page

    private int topY() {
        return 28;
    }

    private int carouselH() {
        return Mth.clamp(height / 4, 58, 84);
    }

    /** x des bords des 3 colonnes : {x0, x1, x2, x3}. */
    private int[] cols() {
        int w = Math.min(width - 16, 620);
        int x0 = (width - w) / 2;
        int a = x0 + (int) (w * 0.30f);
        int b = x0 + (int) (w * 0.66f);
        return new int[]{x0, a, b, x0 + w};
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        long now = System.currentTimeMillis();
        g.fillGradient(0, 0, width, height, 0xE00A1428, 0xE0120A18);
        snow(g, now);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, RED);
        g.drawCenteredString(font, "ÉVÉNEMENT DE NOËL", width / 2, 7, GOLD);
        if (last == null || !last.active) {
            g.drawCenteredString(font, last == null ? "Chargement..." : "Pas d'événement en cours.", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        String left = "fin dans " + last.daysLeft;
        // Pas sur le titre centre.
        int roomLeft = width / 2 - font.width("ÉVÉNEMENT DE NOËL") / 2 - 16;
        if (roomLeft >= 30) {
            Txt.right(g, font, left, width - 8, 7, roomLeft, 0xFFBBBBBB, false);
        }

        int[] c = cols();
        int y0 = topY();
        int y1 = height - 26 - carouselH() - 6;
        me(g, c[0], y0, c[1] - 4, y1, now);
        challenges(g, c[1] + 4, y0, c[2] - 4, y1, now);
        board(g, c[2] + 4, y0, c[3], y1);
        carX0 = c[0];
        carX1 = c[3];
        carY0 = y1 + 6;
        carY1 = carY0 + carouselH();
        carousel(g, carX0, carY0, carX1, carY1, now, mx, my);
        super.render(g, mx, my, partial);
    }

    private void panel(GuiGraphics g, int x0, int y0, int x1, int y1, String title, int accent) {
        g.fill(x0, y0, x1, y1, PANEL);
        g.fill(x0, y0, x1, y0 + 1, accent);
        Txt.draw(g, font, title, x0 + 8, y0 + 6, x1 - x0 - 16, accent, false);
    }

    private void me(GuiGraphics g, int x0, int y0, int x1, int y1, long now) {
        panel(g, x0, y0, x1, y1, "MES POINTS", GOLD);
        String pts = String.valueOf(last.myPoints);
        g.pose().pushPose();
        g.pose().translate(x0 + 8, y0 + 20, 0);
        g.pose().scale(2.5f, 2.5f, 1);
        g.drawString(font, pts, 0, 0, 0xFFFFFFFF, true);
        g.pose().popPose();
        g.drawString(font, "pts", x0 + 12 + (int) (font.width(pts) * 2.5f), y0 + 32, 0xFF999999, false);
        String r = last.rank > 0 ? "#" + last.rank + " sur " + last.players : "pas encore classé";
        Txt.draw(g, font, r, x0 + 8, y0 + 46, x1 - x0 - 16, last.rank > 0 && last.rank <= 3 ? PODIUM[last.rank - 1] : 0xFFD8D8D8, false);
        Txt.draw(g, font, "Calendrier : case " + last.opened + "/" + last.total, x0 + 8, y0 + 59, x1 - x0 - 16, 0xFFBBBBBB, false);
        // bouton du calendrier a y0 + 74
        int y = y0 + 98;
        if (!rules.isEmpty() && y + 10 < y1) {
            g.drawString(font, "BARÈME", x0 + 8, y, 0xFF888888, false);
            y += 11;
            for (String l : rules) {
                if (y + 9 > y1) {
                    break;
                }
                Txt.draw(g, font, l, x0 + 8, y, x1 - x0 - 14, 0xFF9AA3AA, false);
                y += 10;
            }
        }
    }

    private void challenges(GuiGraphics g, int x0, int y0, int x1, int y1, long now) {
        panel(g, x0, y0, x1, y1, "DÉFIS DE NOËL", RED);
        String reset = "nouveaux dans " + last.resetIn;
        // A cote du titre du panneau, sans le chevaucher.
        int roomReset = x1 - x0 - 8 - Math.min(font.width("DÉFIS DE NOËL"), x1 - x0 - 16) - 16;
        if (roomReset >= 40) {
            Txt.right(g, font, reset, x1 - 6, y0 + 6, roomReset, 0xFF888888, false);
        }
        int y = y0 + 20;
        if (last.challenges.isEmpty()) {
            Txt.draw(g, font, "Aucun défi aujourd'hui.", x0 + 8, y, x1 - x0 - 16, 0xFF999999, false);
            return;
        }
        int ch = Math.min(40, (y1 - y - 4) / Math.max(1, last.challenges.size()));
        for (S2CEvent.Challenge c : last.challenges) {
            float target = c.progress();
            float cur = shown.getOrDefault(c.text(), target);
            if (target > cur + 0.01f) {
                gained.put(c.text(), now);
            }
            cur = cur + (target - cur) * 0.12f;
            if (Math.abs(target - cur) < 0.02f) {
                cur = target;
            }
            shown.put(c.text(), cur);
            boolean done = c.progress() >= c.target();
            long since = now - gained.getOrDefault(c.text(), 0L);
            int bg = done ? 0x80143018 : 0x80202020;
            g.fill(x0 + 6, y, x1 - 6, y + ch - 4, bg);
            if (since < 900) {
                int a = (int) (120 * (1 - since / 900f));
                g.fill(x0 + 6, y, x1 - 6, y + ch - 4, (a << 24) | 0xFFD24A);
            }
            int tw = x1 - x0 - 20;
            String xp = "+" + c.xp() + " XP";
            Txt.draw(g, font, (done ? "✔ " : "") + c.text(), x0 + 10, y + 4, tw - font.width(xp) - 8, done ? GREEN : 0xFFE8ECF0, false);
            g.drawString(font, xp, x1 - 10 - font.width(xp), y + 4, 0xFFB08CF0, false);
            int by = y + 16;
            String prog = Math.min(c.progress(), c.target()) + "/" + c.target();
            int bw = Math.max(16, tw - font.width(prog) - 6);
            float p = c.target() <= 0 ? 1 : Math.min(1f, cur / c.target());
            g.fill(x0 + 10, by, x0 + 10 + bw, by + 5, 0xFF333333);
            g.fill(x0 + 10, by, x0 + 10 + (int) (bw * p), by + 5, done ? GREEN : RED);
            g.drawString(font, prog, x1 - 10 - font.width(prog), by - 1, done ? GREEN : 0xFFCCCCCC, false);
            y += ch;
        }
    }

    private void board(GuiGraphics g, int x0, int y0, int x1, int y1) {
        panel(g, x0, y0, x1, y1, "CLASSEMENT", 0xFF6EC6FF);
        String me = Minecraft.getInstance().player == null ? "" : Minecraft.getInstance().player.getGameProfile().getName();
        int y = y0 + 20;
        int row = Math.max(10, Math.min(13, (y1 - y - 14) / Math.max(10, last.top.size() + 1)));
        boolean inTop = false;
        for (int i = 0; i < last.top.size(); i++) {
            S2CEvent.Entry e = last.top.get(i);
            if (y + row > y1 - 2) {
                break;
            }
            boolean mine = e.name().equals(me);
            inTop |= mine;
            if (mine) {
                g.fill(x0 + 4, y - 2, x1 - 4, y + row - 2, 0x506EC6FF);
            }
            int col = i < 3 ? PODIUM[i] : 0xFFD8D8D8;
            g.drawString(font, (i + 1) + ".", x0 + 8, y, col, false);
            String p = e.points() + " pts";
            Txt.draw(g, font, e.name(), x0 + 24, y, x1 - x0 - 24 - 14 - font.width(p), mine ? 0xFFFFFFFF : col, false);
            g.drawString(font, p, x1 - 8 - font.width(p), y, col, false);
            y += row;
        }
        if (last.top.isEmpty()) {
            Txt.draw(g, font, "Personne encore : lance-toi !", x0 + 8, y, x1 - x0 - 16, 0xFF999999, false);
        } else if (!inTop && last.rank > 0 && y + row <= y1) {
            g.drawString(font, "...", x0 + 8, y - 4, 0xFF777777, false);
            y += row - 4;
            g.fill(x0 + 4, y - 2, x1 - 4, y + row - 2, 0x506EC6FF);
            g.drawString(font, last.rank + ".", x0 + 8, y, 0xFFFFFFFF, false);
            String p = last.myPoints + " pts";
            Txt.draw(g, font, me, x0 + 24, y, x1 - x0 - 24 - 14 - font.width(p), 0xFFFFFFFF, false);
            g.drawString(font, p, x1 - 8 - font.width(p), y, 0xFFFFFFFF, false);
        }
    }

    // ------------------------------------------------------------------ vitrine des recompenses

    /** Diapositive : titre, sous-titre (couleur), icones, lignes. */
    private record Slide(String kicker, String title, int color, List<ItemStack> icons, List<String> lines) {
    }

    private List<Slide> slides() {
        List<Slide> out = new ArrayList<>();
        for (S2CEvent.Reward r : rewards) {
            out.add(new Slide("RÉCOMPENSE DU CLASSEMENT", r.title(), GOLD, List.of(icon(r.icon())), r.lines()));
        }
        if (!loots.isEmpty()) {
            List<S2CCrates.Loot> best = new ArrayList<>(loots);
            best.sort((a, b) -> Double.compare(a.pct(), b.pct()));
            List<ItemStack> ic = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < best.size() && i < 8; i++) {
                ic.add(ClientCrates.icon(best.get(i)));
                if (i < 3) {
                    names.add(best.get(i).label() + " (" + best.get(i).tier() + ")");
                }
            }
            out.add(new Slide("CAISSE DE NOËL", "Défis de Noël et calendrier", RED, ic, names));
        }
        for (S2CEvent.Reward r : streaks) {
            out.add(new Slide("SÉRIE DE NOËL", r.title(), GREEN, List.of(icon(r.icon())), r.lines()));
        }
        return out;
    }

    private void carousel(GuiGraphics g, int x0, int y0, int x1, int y1, long now, int mx, int my) {
        List<Slide> list = slides();
        g.fill(x0, y0, x1, y1, PANEL);
        g.fill(x0, y0, x1, y0 + 1, GOLD);
        if (list.isEmpty()) {
            g.drawCenteredString(font, "Récompenses : chargement...", (x0 + x1) / 2, (y0 + y1) / 2 - 4, 0xFF888888);
            return;
        }
        long t = now - slideStart;
        int idx = Math.floorMod((int) (t / SLIDE_MS) + slideOffset, list.size());
        float in = (t % SLIDE_MS) / 400f;
        Slide s = list.get(idx);
        int h = y1 - y0;
        float slide = in < 1 ? (1 - easeOut(in)) * 30 : 0;
        float alpha = Mth.clamp(in, 0.15f, 1f);

        g.enableScissor(x0, y0, x1, y1);
        // Lueur derriere l'icone principale.
        int cx = x0 + 10 + h / 2;
        int cy = y0 + h / 2;
        for (int r = h / 2; r > 4; r -= 3) {
            int a = (int) (40 * (1 - r / (h / 2f)) * alpha);
            g.fill(cx - r, cy - r / 2, cx + r, cy + r / 2, (a << 24) | (s.color() & 0xFFFFFF));
        }
        g.pose().pushPose();
        g.pose().translate(slide, 0, 0);
        float bob = (float) Math.sin(now / 400.0) * 2;
        if (s.icons().size() == 1) {
            float sc = Math.min(3.5f, (h - 14) / 16f);
            g.pose().pushPose();
            g.pose().translate(cx - 8 * sc, cy - 8 * sc + bob, 0);
            g.pose().scale(sc, sc, 1);
            g.renderItem(s.icons().get(0), 0, 0);
            g.pose().popPose();
        } else {
            int n = s.icons().size();
            int cols = Math.min(4, n);
            int sz = 18;
            int gx = cx - cols * sz / 2;
            int gy = cy - ((n + cols - 1) / cols) * sz / 2;
            for (int i = 0; i < n; i++) {
                int ix = gx + (i % cols) * sz;
                int iy = gy + (i / cols) * sz + (int) (Math.sin(now / 350.0 + i) * 1.5);
                g.renderItem(s.icons().get(i), ix, iy);
            }
        }
        int tx = x0 + 20 + h;
        int col = ((int) (alpha * 255) << 24) | 0xFFFFFF;
        // Texte arrete avant les fleches (x1 - 38).
        int room = x1 - tx - 44;
        Txt.draw(g, font, s.kicker(), tx, y0 + 8, room, ((int) (alpha * 255) << 24) | (s.color() & 0xFFFFFF), false);
        g.pose().pushPose();
        g.pose().translate(tx, y0 + 19, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        Txt.draw(g, font, s.title(), 0, 0, (int) (room / 1.5f), col, true);
        g.pose().popPose();
        int ly = y0 + 35;
        for (String l : s.lines()) {
            if (ly + 9 > y1 - 4) {
                break;
            }
            Txt.draw(g, font, "• " + l, tx, ly, room, ((int) (alpha * 230) << 24) | 0xD8D8D8, false);
            ly += 10;
        }
        g.pose().popPose();
        g.disableScissor();
        // Points de pagination + fleches.
        int dots = list.size();
        int dx = (x0 + x1) / 2 - dots * 4;
        for (int i = 0; i < dots; i++) {
            g.fill(dx + i * 8, y1 - 5, dx + i * 8 + 5, y1 - 3, i == idx ? GOLD : 0xFF555555);
        }
        arrow(g, x1 - 22, y0 + h / 2 - 6, "›", mx, my);
        arrow(g, x1 - 38, y0 + h / 2 - 6, "‹", mx, my);
        // Barre de temps de la diapositive.
        float p = (t % SLIDE_MS) / (float) SLIDE_MS;
        g.fill(x0, y1 - 1, x0 + (int) ((x1 - x0) * p), y1, (s.color() & 0xFFFFFF) | 0xA0000000);
    }

    private void arrow(GuiGraphics g, int x, int y, String s, int mx, int my) {
        boolean hot = mx >= x && mx < x + 14 && my >= y && my < y + 14;
        g.fill(x, y, x + 14, y + 14, hot ? 0xC0FFC94A : 0x80303030);
        g.drawCenteredString(font, s, x + 7, y + 3, hot ? 0xFF000000 : 0xFFFFFFFF);
    }

    private static float easeOut(float x) {
        float t = Mth.clamp(x, 0, 1);
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int h = carY1 - carY0;
        int ay = carY0 + h / 2 - 6;
        if (button == 0 && my >= ay && my < ay + 14) {
            if (mx >= carX1 - 22 && mx < carX1 - 8) {
                step(1);
                return true;
            }
            if (mx >= carX1 - 38 && mx < carX1 - 24) {
                step(-1);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    private void step(int d) {
        long t = System.currentTimeMillis() - slideStart;
        slideOffset += d + (int) (t / SLIDE_MS);
        slideStart = System.currentTimeMillis();
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.4f));
    }

    private void snow(GuiGraphics g, long now) {
        for (int k = 0; k < 70; k++) {
            long hh = k * 2654435761L;
            float speed = 8 + (hh >>> 8 & 15);
            float x = (hh >>> 4 & 0xFFFF) / 65535f * width + (float) Math.sin(now / 1500.0 + k) * 6;
            float y = ((now / 1000f) * speed + (hh >>> 20 & 0x3FF)) % (height + 6) - 3;
            int a = 60 + (int) (hh >>> 12 & 80);
            int sz = (hh & 3) == 0 ? 2 : 1;
            g.fill((int) x, (int) y, (int) x + sz, (int) y + sz, (a << 24) | 0xFFFFFF);
        }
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
