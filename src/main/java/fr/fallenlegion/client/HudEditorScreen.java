package fr.fallenlegion.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu HUD : glisser-deposer des annonces, medailles, series, kill feed (TaCZ Kill Feed+) et
 * vie (ModernHUD), plus des options a activer / couper. Enregistre en quittant.
 */
@OnlyIn(Dist.CLIENT)
public class HudEditorScreen extends Screen {
    private static final int ACCENT = 0xFFFFAA00;
    private static final String KF = "tacz_kill_feed_plus-client.toml";
    private static final String MH = "modernhud-hud.toml";
    private static final String HB = "codhealthbar-client.toml";
    private static final int PANEL_W = 170;

    /** Element deplacable : position en pixels d'ecran (coin haut-gauche). */
    private static final class Box {
        final String key;
        final String label;
        final int w;
        final int h;
        final int color;
        int x;
        int y;

        Box(String key, String label, int w, int h, int color) {
            this.key = key;
            this.label = label;
            this.w = w;
            this.h = h;
            this.color = color;
        }
    }

    private record Toggle(Supplier<String> label, Runnable click) {
    }

    private final Screen parent;
    private final List<Box> boxes = new ArrayList<>();
    private final List<Toggle> toggles = new ArrayList<>();
    private Box dragging;
    private int dragDx;
    private int dragDy;
    private boolean externalChanged;

    public HudEditorScreen(Screen parent) {
        super(Component.literal("HUD"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        boxes.clear();
        boxes.add(own("notices", "ANNONCES", NoticeHud.WIDTH, NoticeHud.PREVIEW_H, 0xFFF0A030));
        boxes.add(own("medals", "MÉDAILLES", MedalHud.BOX_W, MedalHud.BOX_H, 0xFFFFD24A));
        boxes.add(own("streaks", "SÉRIES", StreakHud.PREVIEW_W, 25 + StreakHud.TOP, 0xFFFF6A3D));

        // Kill feed : coin + marges dans son toml.
        Box kf = new Box("killfeed", "KILL FEED", 150, 60, 0xFF1FE0B0);
        String a = String.valueOf(TomlEdit.get(KF, "layout", "anchor"));
        int ox = TomlEdit.getInt(KF, "layout", "offsetX", 0);
        int oy = TomlEdit.getInt(KF, "layout", "offsetY", 150);
        kf.x = a.endsWith("LEFT") ? ox : width - kf.w - ox;
        kf.y = a.startsWith("BOTTOM") ? height - kf.h - oy : oy;
        boxes.add(kf);

        // Widget de vie ModernHUD : coin + marges, ou CUSTOM (coordonnees absolues).
        Box hp = new Box("health", "VIE", 130, 34, 0xFFFF3B30);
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
        boxes.add(hp);

        ClientSettings.Data d = ClientSettings.get();
        toggles.clear();
        toggles.add(new Toggle(() -> onOff("Annonces à l'écran", d.notices), () -> d.notices = !d.notices));
        toggles.add(new Toggle(() -> "Durée des annonces : " + d.noticeSeconds + " s", () -> d.noticeSeconds = d.noticeSeconds >= 10 ? 4 : d.noticeSeconds + 2));
        toggles.add(new Toggle(() -> onOff("Médailles", d.medals), () -> d.medals = !d.medals));
        toggles.add(new Toggle(() -> onOff("Son des médailles", d.medalSound), () -> d.medalSound = !d.medalSound));
        toggles.add(new Toggle(() -> onOff("HUD des séries", d.streakHud), () -> d.streakHud = !d.streakHud));
        toggles.add(external("Kill feed", KF, "layout", "enabled"));
        toggles.add(external("Widget de vie", MH, "general", "enabled"));
        toggles.add(external("Vie des ennemis", HB, "visibility", "showOnPlayers"));
        toggles.add(new Toggle(() -> "Menu Échap : " + PauseAnims.name(d.pauseAnim), () -> d.pauseAnim = PauseAnims.next(d.pauseAnim)));
        toggles.add(new Toggle(() -> "Réinitialiser les positions", this::resetPositions));
    }

    private Toggle external(String label, String file, String section, String key) {
        return new Toggle(() -> onOff(label, TomlEdit.getBool(file, section, key, true)), () -> {
            TomlEdit.set(file, section, key, String.valueOf(!TomlEdit.getBool(file, section, key, true)));
        });
    }

    private static String onOff(String label, boolean on) {
        return label + " : " + (on ? "oui" : "non");
    }

    private Box own(String key, String label, int w, int h, int color) {
        Box b = new Box(key, label, w, h, color);
        int[] at = ClientSettings.place(key, w, h, width, height);
        b.x = at[0];
        b.y = at[1];
        return b;
    }

    private void resetPositions() {
        ClientSettings.resetPositions();
        TomlEdit.set(KF, "layout", "anchor", "\"TOP_RIGHT\"");
        TomlEdit.set(KF, "layout", "offsetX", "0");
        TomlEdit.set(KF, "layout", "offsetY", "150");
        TomlEdit.set(MH, "position", "anchor", "\"BOTTOM_LEFT\"");
        TomlEdit.set(MH, "position", "offsetX", "6");
        TomlEdit.set(MH, "position", "offsetY", "70");
        init();
    }

    private int[] toggleRect(int i) {
        return new int[]{width - PANEL_W - 6, 30 + i * 18, PANEL_W, 16};
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0x70000000);
        // Grille legere pour aligner.
        for (int x = 0; x < width; x += 20) {
            g.fill(x, 0, x + 1, height, 0x10FFFFFF);
        }
        for (int y = 0; y < height; y += 20) {
            g.fill(0, y, width, y + 1, 0x10FFFFFF);
        }
        g.fill(width / 2, 0, width / 2 + 1, height, 0x30FFAA00);
        g.fill(0, height / 2, width, height / 2 + 1, 0x30FFAA00);
        g.drawCenteredString(font, "HUD · glisse les éléments à la souris · Échap pour enregistrer", width / 2, 8, ACCENT);

        for (Box b : boxes) {
            boolean hot = b == dragging || (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h);
            g.fill(b.x, b.y, b.x + b.w, b.y + b.h, hot ? 0x90303030 : 0x70181818);
            int c = b.color;
            g.fill(b.x, b.y, b.x + b.w, b.y + 1, c);
            g.fill(b.x, b.y + b.h - 1, b.x + b.w, b.y + b.h, c);
            g.fill(b.x, b.y, b.x + 1, b.y + b.h, c);
            g.fill(b.x + b.w - 1, b.y, b.x + b.w, b.y + b.h, c);
            g.drawCenteredString(font, b.label, b.x + b.w / 2, b.y + b.h / 2 - 4, c);
        }

        g.fill(width - PANEL_W - 10, 24, width - 2, 30 + toggles.size() * 18 + 4, 0xD0101010);
        for (int i = 0; i < toggles.size(); i++) {
            int[] r = toggleRect(i);
            boolean hot = mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
            g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], hot ? 0xE0303030 : 0xC0181818);
            g.fill(r[0], r[1], r[0] + 2, r[1] + r[3], ACCENT);
            g.drawString(font, font.plainSubstrByWidth(toggles.get(i).label().get(), r[2] - 10), r[0] + 6, r[1] + 4, 0xFFE8ECF0, false);
        }
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        for (int i = 0; i < toggles.size(); i++) {
            int[] r = toggleRect(i);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                toggles.get(i).click().run();
                return true;
            }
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
        return super.mouseClicked(mx, my, button);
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
            if (dragging.key.equals("killfeed") || dragging.key.equals("health")) {
                externalChanged = true;
            }
            dragging = null;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public void onClose() {
        for (Box b : boxes) {
            switch (b.key) {
                case "killfeed" -> {
                    if (externalChanged) {
                        boolean left = b.x + b.w / 2 < width / 2;
                        boolean top = b.y + b.h / 2 < height / 2;
                        TomlEdit.set(KF, "layout", "anchor", "\"" + (top ? "TOP" : "BOTTOM") + "_" + (left ? "LEFT" : "RIGHT") + "\"");
                        TomlEdit.set(KF, "layout", "offsetX", String.valueOf(left ? b.x : width - b.w - b.x));
                        TomlEdit.set(KF, "layout", "offsetY", String.valueOf(top ? b.y : height - b.h - b.y));
                    }
                }
                case "health" -> {
                    if (externalChanged) {
                        TomlEdit.set(MH, "position", "anchor", "\"CUSTOM\"");
                        TomlEdit.set(MH, "position", "offsetX", String.valueOf(b.x));
                        TomlEdit.set(MH, "position", "offsetY", String.valueOf(b.y));
                    }
                }
                default -> ClientSettings.setPos(b.key,
                        (float) b.x / Math.max(1, width - b.w), (float) b.y / Math.max(1, height - b.h));
            }
        }
        ClientSettings.save();
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
