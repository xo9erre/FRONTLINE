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
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu CALENDRIER DE L'AVENT, facon vrai calendrier : un panneau illustre (nuit d'hiver) couvert de
 * portes numerotees dans le desordre, de tailles et couleurs differentes. La porte du jour brille ;
 * un clic la fait pivoter sur sa charniere et revele le cadeau. Les portes ouvertes restent entrouvertes.
 * Le serveur decide de tout ; l'ecran affiche l'etat et envoie la demande d'ouverture.
 */
@OnlyIn(Dist.CLIENT)
public class CalendarScreen extends Screen {
    private static final int RED = 0xFFE23B3B;
    private static final int GOLD = 0xFFFFC94A;
    private static final int GREEN = 0xFF55D66B;
    private static final int GAP = 7;
    private static final int UNITS = 14;
    private static final long OPEN_MS = 900;
    private static final long SHAKE_MS = 420;
    /** Angle final d'une porte ouverte (degres) : au-dela de 90, on voit le dos rabattu a gauche. */
    private static final float OPEN_DEG = 100f;

    /** Calendrier de 21 cases : largeur des portes (sur 14 unites) par rangee, et numero de chaque porte. */
    private static final int[][] ROWS_21 = {{2, 3, 2, 2, 3, 2}, {3, 2, 4, 2, 3}, {2, 2, 3, 2, 3, 2}, {4, 3, 3, 4}};
    private static final int[][] NUMS_21 = {{7, 14, 3, 19, 10, 1}, {12, 5, 21, 16, 8}, {2, 17, 11, 6, 20, 13}, {9, 4, 18, 15}};
    private static final int[] PAPER = {0xFFB3262E, 0xFF1F6B3A, 0xFFE8D9B5, 0xFF2B4C7E, 0xFF7A2E5A};
    private static final int EXCLUSIVE = 0xFFD9A83A;

    private static S2CNoel last;
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private final Screen parent;
    /** Porte i (index de case) -> rectangle {x, y, w, h}. */
    private final Map<Integer, int[]> doors = new HashMap<>();
    private int bx0;
    private int by0;
    private int bx1;
    private int by1;
    private int revealIdx = -1;
    private long revealAt;
    private int shakeIdx = -1;
    private long shakeAt;
    private long requestAt;
    private int chimedFor = -1;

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
                sound(SoundEvents.WOODEN_TRAPDOOR_OPEN, 1.2f);
            }
            s.requestAt = 0;
            s.rebuildWidgets();
        } else if (msg.open) {
            mc.setScreen(new CalendarScreen(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen ? null : mc.screen));
        }
    }

    /** Event en cours (dernier etat connu) : le menu Echap affiche le bouton. */
    public static boolean eventActive() {
        return last != null && last.active;
    }

    /** Une case attend d'etre ouverte aujourd'hui. */
    public static boolean available() {
        return last != null && last.active && last.today >= 0 && last.today < last.rows.size() && !last.days.contains(last.today);
    }

    /** Cadeau a condition dont une case requise est deja ratee : seulement l'XP. -1 si toujours possible. */
    private static int conditionLost(int i) {
        if (last == null || i >= last.rows.size() || last.rows.get(i).requireFrom() <= 0 || last.days.contains(i)) {
            return -1;
        }
        for (int j = Math.max(0, last.rows.get(i).requireFrom() - 1); j < i; j++) {
            if (missed(j)) {
                return j;
            }
        }
        return -1;
    }

    /** Case passee jamais ouverte : perdue. */
    private static boolean missed(int i) {
        return last != null && !last.days.contains(i) && (last.today >= 0 ? i < last.today : last.active);
    }

    private static ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec, k -> {
            ItemStack s = ClientCrates.parse(k);
            return s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.PAPER) : s;
        });
    }

    private static void sound(SoundEvent e, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(e, pitch));
    }

    // ------------------------------------------------------------------ mise en page

    @Override
    protected void init() {
        int bw = Math.min(width - 24, 540);
        int bh = Math.min(height - 23 - 6 - 46, 320);
        bx0 = (width - bw) / 2;
        bx1 = bx0 + bw;
        by0 = 28;
        by1 = by0 + bh;
        layoutDoors();

        int by = height - 26;
        if (available()) {
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 154, by, 150, 18,
                    "OUVRIR LA CASE " + (last.today + 1), GOLD, b -> claim()));
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 + 4, by, 150, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        } else {
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 75, by, 150, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        }
    }

    /** Place les portes : modele fait main pour 21 cases, sinon rangees regulieres de largeurs alternees. */
    private void layoutDoors() {
        doors.clear();
        int n = last == null ? 0 : last.rows.size();
        if (n == 0) {
            return;
        }
        int[][] rows;
        int[][] nums;
        if (n == 21) {
            rows = ROWS_21;
            nums = NUMS_21;
        } else {
            int perRow = Math.max(3, (int) Math.ceil(Math.sqrt(n * 1.6)));
            int rowCount = (n + perRow - 1) / perRow;
            rows = new int[rowCount][];
            nums = new int[rowCount][];
            int k = 0;
            for (int r = 0; r < rowCount; r++) {
                int c = Math.min(perRow, n - k);
                rows[r] = new int[c];
                nums[r] = new int[c];
                for (int j = 0; j < c; j++) {
                    rows[r][j] = (r + j) % 3 == 0 ? 3 : 2;
                    nums[r][j] = ++k;
                }
            }
        }
        int ix0 = bx0 + 12;
        int ix1 = bx1 - 12;
        int iy0 = by0 + 17;
        int iy1 = by1 - 20;
        int rh = (iy1 - iy0 - GAP * (rows.length - 1)) / rows.length;
        for (int r = 0; r < rows.length; r++) {
            int units = 0;
            for (int u : rows[r]) {
                units += u;
            }
            int avail = ix1 - ix0 - GAP * (rows[r].length - 1);
            float x = ix0;
            int y = iy0 + r * (rh + GAP);
            // Petit decalage vertical par porte : un vrai calendrier n'est jamais parfaitement aligne.
            for (int j = 0; j < rows[r].length; j++) {
                int w = Math.round(avail * rows[r][j] / (float) units);
                int jitter = ((r * 7 + j * 3) % 3) - 1;
                int h = rh - 2 - Math.abs(jitter) * 2;
                doors.put(nums[r][j] - 1, new int[] {(int) x, y + 1 + Math.abs(jitter), w, h});
                x += w + GAP;
            }
        }
    }

    private void claim() {
        if (!available() || System.currentTimeMillis() - requestAt < 1500) {
            return;
        }
        requestAt = System.currentTimeMillis();
        FlNetwork.sendToServer(new C2SNoel(1));
    }

    private int hovered(double mx, double my) {
        for (Map.Entry<Integer, int[]> e : doors.entrySet()) {
            int[] d = e.getValue();
            if (mx >= d[0] && mx < d[0] + d[2] && my >= d[1] && my < d[1] + d[3]) {
                return e.getKey();
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = button == 0 && last != null ? hovered(mx, my) : -1;
        if (i >= 0) {
            if (i == last.today && available()) {
                claim();
            } else if (!last.days.contains(i)) {
                shakeIdx = i;
                shakeAt = System.currentTimeMillis();
                sound(SoundEvents.CHEST_LOCKED, 1.4f);
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        long now = System.currentTimeMillis();
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, RED);
        g.drawCenteredString(font, "CALENDRIER DE L'AVENT", width / 2, 7, GOLD);
        if (last == null || !last.active) {
            g.drawCenteredString(font, last == null ? "Chargement..." : "Pas d'event de Noël en cours.", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int n = last.rows.size();

        board(g, now);
        String sub = "Cases ouvertes " + last.days.size() + "/" + n + "  ·  une case ratée est perdue  ·  fin de l'event dans " + last.daysLeft;
        Txt.center(g, font, sub, width / 2, by0 + 5, bx1 - bx0 - 12, 0xFFF3E6C8);

        int hov = hovered(mx, my);
        // Portes fermees d'abord, puis les ouvertes (leur battant deborde sur la voisine de gauche).
        for (int i = 0; i < n; i++) {
            if (!isOpen(i, now)) {
                closedDoor(g, i, i == hov, now);
            }
        }
        for (int i = 0; i < n; i++) {
            if (isOpen(i, now)) {
                openDoor(g, i, i == hov, now);
            }
        }
        snowfall(g, now);

        int infoY = by1 + 5;
        String pk = last.parkourDone ? "Parcours du jour : fait ✔" : "Parcours du jour : à faire (+" + last.parkourXp + " XP)";
        String ch = last.today < 0 || last.today >= n ? "Calendrier terminé, joyeux Noël !" : "Défis de Noël : menu ÉVÉNEMENT";
        // Deux textes sur la meme ligne : chacun garde sa moitie.
        int half = (bx1 - bx0) / 2 - 6;
        Txt.draw(g, font, pk, bx0, infoY, half, last.parkourDone ? GREEN : 0xFFD8D8D8, false);
        Txt.right(g, font, ch, bx1, infoY, half, 0xFFD8D8D8, false);

        revealBanner(g, now);
        super.render(g, mx, my, partial);
        if (hov >= 0) {
            tooltip(g, hov, mx, my);
        }
    }

    /** Ouverte cote serveur (la porte en cours d'animation compris). */
    private boolean isOpen(int i, long now) {
        return last.days.contains(i);
    }

    /** Panneau du calendrier : cadre, ciel de nuit, lune, etoiles, collines enneigees et sapins. */
    private void board(GuiGraphics g, long now) {
        int x0 = bx0;
        int y0 = by0;
        int x1 = bx1;
        int y1 = by1;
        g.fill(x0 - 4, y0 - 4, x1 + 4, y1 + 4, 0xFF4A1014);
        g.fill(x0 - 3, y0 - 3, x1 + 3, y1 + 3, 0xFF7A1C22);
        frame(g, x0 - 2, y0 - 2, x1 + 2, y1 + 2, 0xFFC8962E);
        g.fillGradient(x0, y0, x1, y1, 0xFF0B1630, 0xFF23406E);

        // Etoiles qui scintillent.
        for (int k = 0; k < 60; k++) {
            long h = (k + 11) * 2654435761L;
            int sx = x0 + (int) ((h >>> 3 & 0xFFFF) / 65535f * (x1 - x0));
            int sy = y0 + (int) ((h >>> 19 & 0xFFFF) / 65535f * (y1 - y0) * 0.7f);
            int a = 90 + (int) (110 * (0.5 + 0.5 * Math.sin(now / 500.0 + k * 1.7)));
            g.fill(sx, sy, sx + 1, sy + 1, (a << 24) | 0xFFFFFF);
        }
        // Lune.
        int mr = Math.max(5, (y1 - y0) / 22);
        int mcx = x1 - mr * 3;
        int mcy = y0 + mr + 3;
        for (int dy = -mr; dy <= mr; dy++) {
            int half = (int) Math.sqrt(mr * mr - dy * dy);
            g.fill(mcx - half, mcy + dy, mcx + half, mcy + dy + 1, 0xFFF3EBC8);
        }
        for (int dy = -mr; dy <= mr; dy++) {
            int half = (int) Math.sqrt(mr * mr - dy * dy);
            int yy = mcy + dy - mr / 3;
            int sky = lerp(0xFF0B1630, 0xFF23406E, (yy - y0) / (float) (y1 - y0));
            g.fill(mcx - half + mr / 2, yy, mcx + half + mr / 2, yy + 1, sky);
        }
        // Collines enneigees.
        int hillBase = y1 - (y1 - y0) / 5;
        for (int x = x0; x < x1; x++) {
            double t = (x - x0) / (double) (x1 - x0);
            int top = hillBase + (int) (Math.sin(t * 7.0) * 5 + Math.sin(t * 2.3 + 1) * 7);
            g.fill(x, top, x + 1, y1, 0xFFE6EEF6);
            g.fill(x, top, x + 1, top + 1, 0xFFFFFFFF);
        }
        // Sapins.
        int[] trees = {6, 17, 29, 44, 58, 71, 83, 94};
        for (int k = 0; k < trees.length; k++) {
            int tx = x0 + (x1 - x0) * trees[k] / 100;
            int th = (y1 - y0) / 6 + (k % 3) * 6;
            double t = (tx - x0) / (double) (x1 - x0);
            int ground = hillBase + (int) (Math.sin(t * 7.0) * 5 + Math.sin(t * 2.3 + 1) * 7) + 3;
            for (int r = 0; r < th; r++) {
                int half = 1 + r * (th / 3) / th + (r % (th / 3 + 1)) / 2;
                g.fill(tx - half, ground - th + r, tx + half + 1, ground - th + r + 1, 0xFF14402A);
            }
            g.fill(tx - 1, ground, tx + 2, ground + 3, 0xFF4A2E1A);
        }
    }

    /** Porte fermee : carton colore, liseré pointille, numero, deco. La porte du jour brille. */
    private void closedDoor(GuiGraphics g, int i, boolean hot, long now) {
        int[] d = doors.get(i);
        if (d == null) {
            return;
        }
        int x = d[0];
        int y = d[1];
        int w = d[2];
        int h = d[3];
        boolean today = i == last.today && available();
        boolean exclusive = i == last.rows.size() - 1;
        if (i == shakeIdx && now - shakeAt < SHAKE_MS) {
            float t = (now - shakeAt) / (float) SHAKE_MS;
            x += (int) Math.round(Math.sin(t * 38) * 2.5 * (1 - t));
        }
        int paper = exclusive ? EXCLUSIVE : PAPER[(i * 7 + 3) % PAPER.length];
        boolean light = paper == 0xFFE8D9B5 || paper == EXCLUSIVE;
        g.fill(x + 1, y + 2, x + w + 1, y + h + 2, 0x66000000);
        g.fill(x, y, x + w, y + h, hot ? brighter(paper) : paper);
        g.fill(x, y, x + w, y + 1, brighter(paper));
        // Prédécoupe pointillée.
        int dash = light ? 0x664A3A20 : 0x80FFFFFF;
        for (int k = x + 2; k < x + w - 2; k += 4) {
            g.fill(k, y + 2, k + 2, y + 3, dash);
            g.fill(k, y + h - 3, k + 2, y + h - 2, dash);
        }
        for (int k = y + 2; k < y + h - 2; k += 4) {
            g.fill(x + 2, k, x + 3, k + 2, dash);
            g.fill(x + w - 3, k, x + w - 2, k + 2, dash);
        }
        // Encoche pour le doigt, cote ouverture (droite).
        g.fill(x + w - 4, y + h / 2 - 3, x + w - 2, y + h / 2 + 3, light ? 0x55000000 : 0x55FFFFFF);

        if (exclusive) {
            // L'exclusif est emballe comme un cadeau : ruban rouge en croix.
            int rw = Math.max(2, Math.min(w, h) / 9);
            g.fill(x + w / 2 - rw, y, x + w / 2 + rw, y + h, 0xFFB3262E);
            g.fill(x, y + h / 2 - rw, x + w, y + h / 2 + rw, 0xFFB3262E);
            g.fill(x + w / 2 - rw * 3, y - 3, x + w / 2 - rw, y + 1, 0xFFB3262E);
            g.fill(x + w / 2 + rw, y - 3, x + w / 2 + rw * 3, y + 1, 0xFFB3262E);
        }
        String num = String.valueOf(i + 1);
        float s = Mth.clamp(Math.min(w, h) / 18f, 1f, 2.2f);
        int numColor = exclusive ? 0xFFFFF6DC : light ? 0xFF7A1C22 : 0xFFF6EEDC;
        g.pose().pushPose();
        g.pose().translate(x + w / 2f, y + h / 2f, 0);
        g.pose().scale(s, s, 1f);
        g.drawString(font, num, -font.width(num) / 2 + 1, -3, 0x55000000, false);
        g.drawString(font, num, -font.width(num) / 2, -4, numColor, false);
        g.pose().popPose();
        if (exclusive) {
            g.drawString(font, "★", x + 3, y + 2, 0xFFFFF0A0, false);
        } else if (h >= 26) {
            g.drawString(font, "❄", x + 3, y + 2, light ? 0x807A1C22 : 0x80FFFFFF, false);
        }

        if (missed(i)) {
            // Case ratee : voile sombre, croix et mention.
            g.fill(x, y, x + w, y + h, 0xB0101010);
            int c = 0xC0E23B3B;
            for (int k = 0; k < Math.min(w, h) - 4; k++) {
                float fx = k / (float) (Math.min(w, h) - 4);
                int px = x + 2 + (int) (fx * (w - 4));
                int py = y + 2 + (int) (fx * (h - 4));
                int qy = y + h - 3 - (int) (fx * (h - 4));
                g.fill(px, py, px + 2, py + 2, c);
                g.fill(px, qy, px + 2, qy + 2, c);
            }
            if (w >= font.width("RATÉE") + 4) {
                g.drawCenteredString(font, "RATÉE", x + w / 2, y + h - 11, 0xFFE23B3B);
            }
        }
        if (conditionLost(i) >= 0 && w >= font.width("XP SEULE") + 4) {
            g.fill(x, y + h - 12, x + w, y + h, 0xC0400C10);
            g.drawCenteredString(font, "XP SEULE", x + w / 2, y + h - 10, 0xFFE23B3B);
        }
        if (today) {
            float p = (float) (0.5 + 0.5 * Math.sin(now / 240.0));
            int glow = lerp(0xFFB8862A, 0xFFFFF0A0, p);
            frame(g, x - 1, y - 1, x + w + 1, y + h + 1, glow);
            frame(g, x - 2, y - 2, x + w + 2, y + h + 2, ((int) (p * 140) << 24) | 0xFFD45A);
            // Petites etincelles autour de la porte du jour.
            for (int k = 0; k < 4; k++) {
                double a = now / 700.0 + k * Math.PI / 2;
                int px = (int) (x + w / 2f + Math.cos(a) * (w / 2f + 3));
                int py = (int) (y + h / 2f + Math.sin(a) * (h / 2f + 3));
                g.fill(px, py, px + 2, py + 2, 0xFFFFF0A0);
            }
        }
    }

    /** Porte ouverte : niche avec le cadeau, battant pivote sur la charniere gauche (anime a l'ouverture). */
    private void openDoor(GuiGraphics g, int i, boolean hot, long now) {
        int[] d = doors.get(i);
        if (d == null) {
            return;
        }
        int x = d[0];
        int y = d[1];
        int w = d[2];
        int h = d[3];
        int paper = i == last.rows.size() - 1 ? EXCLUSIVE : PAPER[(i * 7 + 3) % PAPER.length];

        // Niche.
        g.fill(x, y, x + w, y + h, 0xFF1C0F10);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF3A1E1A, 0xFF24120F);
        g.fill(x, y, x + w, y + 2, 0xFF120808);
        g.fill(x, y, x + 2, y + h, 0xFF120808);
        float s = Mth.clamp(Math.min(w, h) / 24f, 0.75f, 1.8f) * (hot ? 1.12f : 1f);
        g.pose().pushPose();
        g.pose().translate(x + w / 2f - 8 * s, y + h / 2f - 8 * s, 0);
        g.pose().scale(s, s, 1f);
        g.renderItem(icon(last.rows.get(i).icon()), 0, 0);
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.drawString(font, "✔", x + w - font.width("✔") - 2, y + h - 10, GREEN, false);
        g.pose().popPose();

        // Battant.
        float deg = OPEN_DEG;
        boolean anim = i == revealIdx && now - revealAt < OPEN_MS;
        if (anim) {
            float t = (now - revealAt) / (float) OPEN_MS;
            float ease = 1f - (1f - t) * (1f - t) * (1f - t);
            deg = OPEN_DEG * ease;
        }
        float c = Mth.cos(deg * Mth.DEG_TO_RAD);
        g.enableScissor(bx0, by0, bx1, by1);
        g.pose().pushPose();
        g.pose().translate(x, y, 220);
        if (c >= 0) {
            // Encore face visible, se referme vers la charniere.
            g.pose().scale(Math.max(0.02f, c), 1f, 1f);
            g.fill(0, 0, w, h, darker(paper, 0.6f + 0.4f * c));
            g.fill(0, 0, w, 1, brighter(paper));
        } else {
            // Rabattu a gauche : on voit le dos du carton.
            g.pose().scale(-c, 1f, 1f);
            g.fill(-w, 0, 0, h, 0xFFD9C9A3);
            g.fill(-w, 0, -w + 1, h, 0xFFB8A57C);
            g.fill(-w, h - 1, 0, h, 0xFFB8A57C);
        }
        g.pose().popPose();
        g.disableScissor();

        if (anim) {
            float t = (now - revealAt) / (float) OPEN_MS;
            if (t > 0.35f) {
                sparks(g, x + w / 2f, y + h / 2f, (t - 0.35f) / 0.65f);
            }
        }
    }

    private static void sparks(GuiGraphics g, float cx, float cy, float t) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        for (int k = 0; k < 18; k++) {
            double ang = k * (Math.PI * 2 / 18) + k * 0.37;
            float dist = 4 + t * (24 + (k % 4) * 8);
            int px = (int) (cx + Math.cos(ang) * dist);
            int py = (int) (cy + Math.sin(ang) * dist + t * t * 12);
            int a = (int) (255 * Math.max(0f, 1f - t));
            int col = k % 3 == 0 ? 0xFFFFFF : k % 3 == 1 ? 0xFFD45A : 0xFF5A5A;
            int sz = k % 2 == 0 ? 2 : 1;
            g.fill(px, py, px + sz, py + sz, (a << 24) | col);
        }
        g.pose().popPose();
    }

    /** Neige qui tombe sur le panneau, devant les portes. */
    private void snowfall(GuiGraphics g, long now) {
        g.enableScissor(bx0, by0, bx1, by1);
        g.pose().pushPose();
        g.pose().translate(0, 0, 260);
        int bh = by1 - by0;
        for (int k = 0; k < 55; k++) {
            long h = k * 2654435761L;
            float speed = 9 + (h >>> 8 & 15);
            float x = bx0 + (h >>> 4 & 0xFFFF) / 65535f * (bx1 - bx0) + (float) Math.sin(now / 1300.0 + k) * 5;
            float y = by0 + ((now / 1000f) * speed + (h >>> 20 & 0x3FF)) % (bh + 6) - 3;
            int a = 110 + (int) (h >>> 12 & 90);
            int sz = (h & 3) == 0 ? 2 : 1;
            g.fill((int) x, (int) y, (int) x + sz, (int) y + sz, (a << 24) | 0xFFFFFF);
        }
        g.pose().popPose();
        g.disableScissor();
    }

    private void revealBanner(GuiGraphics g, long now) {
        if (revealIdx < 0 || revealIdx >= last.rows.size()) {
            return;
        }
        long dt = now - revealAt;
        if (dt < 600 || dt > 6000) {
            return;
        }
        if (chimedFor != revealIdx) {
            chimedFor = revealIdx;
            sound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.5f);
        }
        float a = Math.min(1f, (dt - 600) / 250f) * Math.min(1f, (6000 - dt) / 500f);
        int alpha = (int) (a * 235);
        S2CNoel.Row r = last.rows.get(revealIdx);
        String title = "Case " + (revealIdx + 1) + " : " + r.label();
        String det = String.join("  ·  ", r.details());
        int w = Math.min(width - 16, Math.max(font.width(title), font.width(det)) + 24);
        int x = width / 2 - w / 2;
        int y = by1 - 34;
        int ta = (int) (a * 255) << 24;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x, y, x + w, y + 26, (alpha << 24) | 0x1A0C0E);
        frame(g, x, y, x + w, y + 26, ta | (GOLD & 0xFFFFFF));
        if (alpha > 8) {
            Txt.center(g, font, title, width / 2, y + 4, w - 12, ta | (GOLD & 0xFFFFFF));
            Txt.center(g, font, det, width / 2, y + 15, w - 12, ta | 0xE0E0E0);
        }
        g.pose().popPose();
    }

    private void tooltip(GuiGraphics g, int i, int mx, int my) {
        S2CNoel.Row r = last.rows.get(i);
        List<Component> lines = new ArrayList<>();
        boolean opened = last.days.contains(i);
        lines.add(Component.literal("Case " + (i + 1) + (opened ? " : " + r.label() : "")).withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
        if (opened) {
            for (String d : r.details()) {
                lines.add(Component.literal(d).withStyle(Style.EMPTY.withColor(0xD8D8D8)));
            }
            lines.add(Component.literal("Ouverte").withStyle(Style.EMPTY.withColor(GREEN & 0xFFFFFF)));
        } else if (i == last.today && available()) {
            lines.add(Component.literal("Clique pour l'ouvrir !").withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
        } else if (missed(i)) {
            lines.add(Component.literal("Ratée : cette case est perdue").withStyle(Style.EMPTY.withColor(RED & 0xFFFFFF)));
        } else if (conditionLost(i) >= 0) {
            for (String d : r.details()) {
                lines.add(Component.literal(d).withStyle(Style.EMPTY.withColor(0x9A9A9A)));
            }
            lines.add(Component.literal("Case " + (conditionLost(i) + 1) + " ratée : cadeau perdu, XP seulement")
                    .withStyle(Style.EMPTY.withColor(RED & 0xFFFFFF)));
        } else {
            int days = i - last.today;
            lines.add(Component.literal(days <= 1 ? "S'ouvre demain" : "S'ouvre dans " + days + " jours")
                    .withStyle(Style.EMPTY.withColor(0x9A9A9A)));
            if (r.requireFrom() > 0) {
                lines.add(Component.literal("Condition : cases " + r.requireFrom() + " à " + (i + 1) + " toutes ouvertes")
                        .withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
            }
        }
        if (i == last.rows.size() - 1) {
            lines.add(Component.literal("★ Exclusif de l'event").withStyle(Style.EMPTY.withColor(GOLD & 0xFFFFFF)));
        }
        g.renderComponentTooltip(font, lines, mx, my);
    }

    // ------------------------------------------------------------------ couleurs

    private static void frame(GuiGraphics g, int x0, int y0, int x1, int y1, int c) {
        g.fill(x0, y0, x1, y0 + 1, c);
        g.fill(x0, y1 - 1, x1, y1, c);
        g.fill(x0, y0, x0 + 1, y1, c);
        g.fill(x1 - 1, y0, x1, y1, c);
    }

    private static int lerp(int a, int b, float t) {
        int r = (int) ((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
        int gg = (int) ((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
        int bb = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | r << 16 | gg << 8 | bb;
    }

    private static int brighter(int c) {
        return lerp(c, 0xFFFFFFFF, 0.18f);
    }

    private static int darker(int c, float f) {
        return 0xFF000000 | (int) ((c >> 16 & 255) * f) << 16 | (int) ((c >> 8 & 255) * f) << 8 | (int) ((c & 255) * f);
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
