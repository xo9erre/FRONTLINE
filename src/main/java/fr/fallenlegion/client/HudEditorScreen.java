package fr.fallenlegion.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu HUD ET REGLAGES, deux vues :
 * - REGLAGES (fond noir) : options on/off et choix du fond anime du menu Echap ;
 * - POSITIONS : glisser-deposer des elements par-dessus le jeu.
 * Chaque changement s'applique et s'enregistre tout de suite (pas besoin de fermer le menu).
 */
@OnlyIn(Dist.CLIENT)
public class HudEditorScreen extends Screen {
    private static final int ACCENT = 0xFFBEF232;
    private static final int ON = 0xFF55D66B;
    private static final int OFF = 0xFF6B6B6B;
    private static final String KF = "tacz_kill_feed_plus-client.toml";
    private static final String MH = "modernhud-hud.toml";
    private static final int COL_W = 300;
    private static final int ROW_H = 18;
    private static final int TILE_W = 96;
    private static final int TILE_H = 34;

    /** Element deplacable : position en pixels d'ecran (coin haut-gauche). */
    private static final class Box {
        final String key;
        final String label;
        final String hint;
        int w;
        int h;
        final int color;
        int x;
        int y;

        Box(String key, String label, String hint, int w, int h, int color) {
            this.key = key;
            this.label = label;
            this.hint = hint;
            this.w = w;
            this.h = h;
            this.color = color;
        }
    }

    /** Ligne de reglage : titre de section (click == null), interrupteur, ou valeur a faire defiler. */
    private record Row(String label, BooleanSupplier on, Supplier<String> value, Runnable click) {
    }

    private static boolean positions;
    private final Screen parent;
    private final List<Box> boxes = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private Box dragging;
    private int dragDx;
    private int dragDy;
    private int scroll;

    public HudEditorScreen(Screen parent) {
        super(Component.literal("HUD et réglages"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        clearWidgets();
        addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 154, 6, 150, 18, "RÉGLAGES", positions ? 0xFFE8ECF0 : ACCENT,
                b -> switchMode(false)));
        addRenderableWidget(new FlPauseScreen.FlButton(width / 2 + 4, 6, 150, 18, "POSITIONS", positions ? ACCENT : 0xFFE8ECF0,
                b -> switchMode(true)));
        addRenderableWidget(new FlPauseScreen.FlButton(width - 96, height - 24, 90, 18, "TERMINÉ", 0xFFE8ECF0, b -> onClose()));
        if (positions) {
            addRenderableWidget(new FlPauseScreen.FlButton(6, height - 24, 150, 18, "RÉINITIALISER", 0xFFFF6B6B, b -> resetPositions()));
            buildBoxes();
        } else {
            buildRows();
        }
    }

    private void switchMode(boolean pos) {
        positions = pos;
        scroll = 0;
        init();
    }

    // ------------------------------------------------------------------ vue REGLAGES

    private void buildRows() {
        ClientSettings.Data d = ClientSettings.get();
        rows.clear();
        rows.add(section("ANNONCES ET MÉDAILLES"));
        rows.add(toggle("Annonces à l'écran (au lieu du chat)", () -> d.notices, () -> d.notices = !d.notices));
        rows.add(new Row("Durée des annonces", null, () -> d.noticeSeconds + " s", () -> {
            d.noticeSeconds = d.noticeSeconds >= 10 ? 4 : d.noticeSeconds + 2;
            ClientSettings.save();
        }));
        rows.add(toggle("Médailles (double kill, longshot...)", () -> d.medals, () -> d.medals = !d.medals));
        rows.add(toggle("Son des médailles", () -> d.medalSound, () -> d.medalSound = !d.medalSound));
        rows.add(section("HUD"));
        rows.add(toggle("Barre des séries", () -> d.streakHud, () -> d.streakHud = !d.streakHud));
        rows.add(toggle("Suivi des défis de Noël", () -> d.eventHud, () -> d.eventHud = !d.eventHud));
        rows.add(external("Kill feed", KF, "layout", "enabled"));
        rows.add(external("Widget de vie", MH, "general", "enabled"));
    }

    private static Row section(String title) {
        return new Row(title, null, null, null);
    }

    private static Row toggle(String label, BooleanSupplier on, Runnable flip) {
        return new Row(label, on, null, () -> {
            flip.run();
            ClientSettings.save();
        });
    }

    private static Row external(String label, String file, String section, String key) {
        return new Row(label, () -> TomlEdit.getBool(file, section, key, true),
                null, () -> TomlEdit.apply(file, section, key, !TomlEdit.getBool(file, section, key, true)));
    }

    private int colX() {
        return width / 2 - COL_W / 2;
    }

    private static final int TOP = 34;

    /** y de la ligne i (avec defilement). */
    private int rowY(int i) {
        return TOP + i * ROW_H - scroll;
    }

    private int tilesTop() {
        return TOP + rows.size() * ROW_H + 14 - scroll;
    }

    private int tileCols() {
        return Math.max(1, Math.min(3, (COL_W + 6) / (TILE_W + 6)));
    }

    private int[] tile(int i) {
        int c = tileCols();
        int x0 = colX() + (COL_W - (c * TILE_W + (c - 1) * 6)) / 2;
        return new int[]{x0 + (i % c) * (TILE_W + 6), tilesTop() + 14 + (i / c) * (TILE_H + 6)};
    }

    private void renderSettings(GuiGraphics g, int mx, int my) {
        g.fill(0, 0, width, height, 0xFF07090B);
        g.enableScissor(0, 28, width, height - 28);
        int x = colX();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int y = rowY(i);
            if (r.click() == null) {
                g.drawString(font, Component.literal(r.label()).withStyle(ChatFormatting.BOLD), x, y + 6, ACCENT, false);
                g.fill(x, y + 16, x + COL_W, y + 17, 0x40BEF232);
                continue;
            }
            boolean hot = mx >= x && mx < x + COL_W && my >= y && my < y + ROW_H - 2;
            g.fill(x, y, x + COL_W, y + ROW_H - 2, hot ? 0xFF1C2024 : 0xFF121518);
            // Le libelle s'arrete avant l'interrupteur ou la valeur a droite.
            int rightW = r.on() != null ? 34 + 6 + font.width("OFF") + 6 : r.value() != null ? font.width("◀ " + r.value().get() + " ▶") + 12 : 6;
            Txt.draw(g, font, r.label(), x + 6, y + 4, COL_W - 6 - rightW, 0xFFE8ECF0, false);
            if (r.on() != null) {
                boolean on = r.on().getAsBoolean();
                int sx = x + COL_W - 34;
                g.fill(sx, y + 3, sx + 28, y + ROW_H - 5, on ? ON : 0xFF2A2E33);
                int kx = on ? sx + 16 : sx + 2;
                g.fill(kx, y + 5, kx + 10, y + ROW_H - 7, on ? 0xFFFFFFFF : OFF);
                String t = on ? "ON" : "OFF";
                g.drawString(font, t, sx - 6 - font.width(t), y + 4, on ? ON : OFF, false);
            } else if (r.value() != null) {
                String v = "◀ " + r.value().get() + " ▶";
                g.drawString(font, v, x + COL_W - 6 - font.width(v), y + 4, ACCENT, false);
            }
        }

        // Fond du menu Echap : une tuile par animation.
        int ty = tilesTop();
        g.drawString(font, Component.literal("FOND DU MENU ÉCHAP").withStyle(ChatFormatting.BOLD), x, ty + 2, ACCENT, false);
        g.fill(x, ty + 11, x + COL_W, ty + 12, 0x40BEF232);
        String cur = ClientSettings.get().pauseAnim;
        String tip = null;
        for (int i = 0; i < PauseAnims.IDS.length; i++) {
            String id = PauseAnims.IDS[i];
            int[] t = tile(i);
            boolean unlocked = PauseAnims.unlocked(id);
            boolean sel = id.equals(cur) || (!PauseAnims.unlocked(cur) && id.equals(PauseAnims.FREE));
            boolean hot = mx >= t[0] && mx < t[0] + TILE_W && my >= t[1] && my < t[1] + TILE_H;
            g.fill(t[0], t[1], t[0] + TILE_W, t[1] + TILE_H, sel ? 0xFF243014 : hot && unlocked ? 0xFF1C2024 : 0xFF121518);
            int border = sel ? ACCENT : unlocked ? 0xFF3A4046 : 0xFF2A2A2A;
            g.fill(t[0], t[1], t[0] + TILE_W, t[1] + 1, border);
            g.fill(t[0], t[1] + TILE_H - 1, t[0] + TILE_W, t[1] + TILE_H, border);
            g.fill(t[0], t[1], t[0] + 1, t[1] + TILE_H, border);
            g.fill(t[0] + TILE_W - 1, t[1], t[0] + TILE_W, t[1] + TILE_H, border);
            Txt.draw(g, font, PauseAnims.label(id), t[0] + 6, t[1] + 6, TILE_W - 10, unlocked ? 0xFFFFFFFF : 0xFF777777, false);
            String sub = sel ? "Équipée" : unlocked ? "Cliquer pour équiper" : "Verrouillée";
            Txt.draw(g, font, sub, t[0] + 6, t[1] + 18, TILE_W - 10, sel ? ACCENT : unlocked ? 0xFF9A9A9A : 0xFFAA5555, false);
            if (hot && !unlocked) {
                tip = "À gagner : " + PauseAnims.source(id);
            }
        }
        g.disableScissor();
        g.fill(0, 0, width, 28, 0xFF07090B);
        g.fill(0, 28, width, 29, 0x60BEF232);
        g.fill(0, height - 28, width, height, 0xFF07090B);
        g.drawString(font, "Les changements s'appliquent tout de suite.", 8, height - 18, 0xFF777777, false);
        if (tip != null) {
            g.renderTooltip(font, Component.literal(tip), mx, my);
        }
    }

    private boolean clickSettings(double mx, double my) {
        int x = colX();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            int y = rowY(i);
            if (r.click() != null && mx >= x && mx < x + COL_W && my >= y && my < y + ROW_H - 2 && my > 28 && my < height - 28) {
                r.click().run();
                return true;
            }
        }
        for (int i = 0; i < PauseAnims.IDS.length; i++) {
            int[] t = tile(i);
            String id = PauseAnims.IDS[i];
            if (mx >= t[0] && mx < t[0] + TILE_W && my >= t[1] && my < t[1] + TILE_H && PauseAnims.unlocked(id)) {
                ClientSettings.get().pauseAnim = id;
                ClientSettings.save();
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ vue POSITIONS

    private void buildBoxes() {
        boxes.clear();
        boxes.add(own("notices", "ANNONCES", "messages du serveur", NoticeHud.WIDTH, NoticeHud.PREVIEW_H, 0xFFF0A030));
        boxes.add(own("medals", "MÉDAILLES", "double kill, longshot...", MedalHud.BOX_W, MedalHud.BOX_H, 0xFFFFD24A));
        boxes.add(own("streaks", "SÉRIES", "", StreakHud.PREVIEW_W, 25 + StreakHud.TOP, 0xFFFF6A3D));
        boxes.add(own("event", "NOËL", "défis de Noël", EventHud.W, EventHud.height(2), 0xFFE23B3B));

        double ks = kfScale();
        Box kf = new Box("killfeed", "KILL FEED", "qui a tué qui", (int) Math.round(150 * ks / KF_BASE), (int) Math.round(60 * ks / KF_BASE),
                0xFF1FE0B0);
        String a = String.valueOf(TomlEdit.get(KF, "layout", "anchor"));
        int ox = TomlEdit.getInt(KF, "layout", "offsetX", 0);
        int oy = TomlEdit.getInt(KF, "layout", "offsetY", 150);
        kf.x = a.endsWith("LEFT") ? ox : width - kf.w - ox;
        kf.y = a.startsWith("BOTTOM") ? height - kf.h - oy : oy;
        boxes.add(clampBox(kf));

        Box hp = new Box("health", "VIE", "ta barre de vie", 130, 34, 0xFFFF3B30);
        String ha = String.valueOf(TomlEdit.get(MH, "position", "anchor"));
        int hx = TomlEdit.getInt(MH, "position", "offsetX", 6);
        int hy = TomlEdit.getInt(MH, "position", "offsetY", 70);
        if (ha.equals("CUSTOM")) {
            hp.x = hx;
            hp.y = hy;
        } else {
            hp.x = ha.endsWith("LEFT") ? hx : width - hp.w - hx;
            hp.y = ha.startsWith("BOTTOM") ? height - hp.h - hy : hy;
        }
        boxes.add(clampBox(hp));

        int[] mm = XaeroBridge.rect(width, height);
        if (mm != null) {
            Box map = new Box("minimap", "MINIMAP", "", mm[2], mm[3], 0xFF4FA3FF);
            map.x = mm[0];
            map.y = mm[1];
            boxes.add(clampBox(map));
        }
    }

    /** Echelle de reference du kill feed (celle du pack) : le cadre 150x60 correspond a cette valeur. */
    private static final double KF_BASE = 0.78;

    private static double kfScale() {
        try {
            return Double.parseDouble(String.valueOf(TomlEdit.get(KF, "layout", "scale")).trim());
        } catch (NumberFormatException e) {
            return KF_BASE;
        }
    }

    /** Molette sur un cadre : agrandit ou reduit le kill feed ou la minimap. */
    private boolean resize(Box b, double delta) {
        int dir = delta > 0 ? 1 : -1;
        int cx = b.x + b.w / 2;
        int cy = b.y + b.h / 2;
        if (b.key.equals("killfeed")) {
            double s = Math.max(0.4, Math.min(2.5, Math.round((kfScale() + dir * 0.05) * 100) / 100.0));
            TomlEdit.apply(KF, "layout", "scale", s);
            b.w = (int) Math.round(150 * s / KF_BASE);
            b.h = (int) Math.round(60 * s / KF_BASE);
        } else if (b.key.equals("minimap")) {
            double k = XaeroBridge.resize(dir);
            if (k <= 0) {
                return false;
            }
            b.w = Math.max(16, (int) Math.round(b.w * k));
            b.h = Math.max(16, (int) Math.round(b.h * k));
        } else {
            return false;
        }
        b.x = cx - b.w / 2;
        b.y = cy - b.h / 2;
        clampBox(b);
        commit(b);
        return true;
    }

    private Box clampBox(Box b) {
        b.x = Math.max(0, Math.min(width - b.w, b.x));
        b.y = Math.max(0, Math.min(height - b.h, b.y));
        return b;
    }

    private Box own(String key, String label, String hint, int w, int h, int color) {
        Box b = new Box(key, label, hint, w, h, color);
        int[] at = ClientSettings.place(key, w, h, width, height);
        b.x = at[0];
        b.y = at[1];
        return b;
    }

    private void resetPositions() {
        ClientSettings.resetPositions();
        ClientSettings.save();
        TomlEdit.apply(KF, "layout", "anchor", "TOP_RIGHT");
        TomlEdit.apply(KF, "layout", "offsetX", 0);
        TomlEdit.apply(KF, "layout", "offsetY", 150);
        TomlEdit.apply(MH, "position", "anchor", "BOTTOM_LEFT");
        TomlEdit.apply(MH, "position", "offsetX", 6);
        TomlEdit.apply(MH, "position", "offsetY", 70);
        XaeroBridge.reset();
        init();
    }

    /** Enregistre la position d'un element et l'applique tout de suite. */
    private void commit(Box b) {
        switch (b.key) {
            case "killfeed" -> {
                boolean left = b.x + b.w / 2 < width / 2;
                boolean top = b.y + b.h / 2 < height / 2;
                TomlEdit.apply(KF, "layout", "anchor", (top ? "TOP" : "BOTTOM") + "_" + (left ? "LEFT" : "RIGHT"));
                TomlEdit.apply(KF, "layout", "offsetX", left ? b.x : width - b.w - b.x);
                TomlEdit.apply(KF, "layout", "offsetY", top ? b.y : height - b.h - b.y);
            }
            case "minimap" -> XaeroBridge.place(b.x, b.y, b.w, b.h, width, height);
            case "health" -> {
                TomlEdit.apply(MH, "position", "anchor", "CUSTOM");
                TomlEdit.apply(MH, "position", "offsetX", b.x);
                TomlEdit.apply(MH, "position", "offsetY", b.y);
            }
            default -> {
                ClientSettings.setPos(b.key, (float) b.x / Math.max(1, width - b.w), (float) b.y / Math.max(1, height - b.h));
                ClientSettings.save();
            }
        }
    }

    private void renderPositions(GuiGraphics g, int mx, int my) {
        // Le jeu reste visible pour placer les elements au bon endroit.
        g.fill(0, 0, width, height, 0x50000000);
        g.fill(width / 2, 0, width / 2 + 1, height, 0x30BEF232);
        g.fill(0, height / 2, width, height / 2 + 1, 0x30BEF232);
        for (Box b : boxes) {
            boolean hot = b == dragging || (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h);
            g.fill(b.x, b.y, b.x + b.w, b.y + b.h, hot ? 0xC0202428 : 0xA0101316);
            int c = b.color;
            g.fill(b.x, b.y, b.x + b.w, b.y + 2, c);
            g.fill(b.x, b.y + b.h - 1, b.x + b.w, b.y + b.h, c);
            g.fill(b.x, b.y, b.x + 1, b.y + b.h, c);
            g.fill(b.x + b.w - 1, b.y, b.x + b.w, b.y + b.h, c);
            Txt.center(g, font, Component.literal(b.label).withStyle(ChatFormatting.BOLD), b.x + b.w / 2,
                    b.y + b.h / 2 - (b.hint.isEmpty() ? 4 : 8), b.w - 6, c);
            if (!b.hint.isEmpty() && b.h >= 30) {
                Txt.center(g, font, b.hint, b.x + b.w / 2, b.y + b.h / 2 + 3, b.w - 6, 0xFFB0B0B0);
            }
        }
        g.fill(0, 0, width, 28, 0xD007090B);
        g.drawString(font, "Glisse un cadre à la souris : il se place tout de suite. Molette sur le kill feed ou la minimap : taille.", 8, height - 18, 0xFFCCCCCC, true);
    }

    // ------------------------------------------------------------------ commun

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        if (positions) {
            renderPositions(g, mx, my);
        } else {
            renderSettings(g, mx, my);
        }
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        if (!positions) {
            return clickSettings(mx, my);
        }
        for (int i = boxes.size() - 1; i >= 0; i--) {
            Box b = boxes.get(i);
            if (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h) {
                dragging = b;
                dragDx = (int) mx - b.x;
                dragDy = (int) my - b.y;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging != null) {
            dragging.x = Math.max(0, Math.min(width - dragging.w, (int) mx - dragDx));
            dragging.y = Math.max(0, Math.min(height - dragging.h, (int) my - dragDy));
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging != null) {
            commit(dragging);
            dragging = null;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!positions) {
            int content = rows.size() * ROW_H + 40 + ((PauseAnims.IDS.length + tileCols() - 1) / tileCols()) * (TILE_H + 6);
            int max = Math.max(0, content - (height - 28 - TOP));
            scroll = Math.max(0, Math.min(max, scroll - (int) (delta * 20)));
            return true;
        }
        for (int i = boxes.size() - 1; i >= 0; i--) {
            Box b = boxes.get(i);
            if (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h) {
                return resize(b, delta) || super.mouseScrolled(mx, my, delta);
            }
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void onClose() {
        ClientSettings.save();
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
