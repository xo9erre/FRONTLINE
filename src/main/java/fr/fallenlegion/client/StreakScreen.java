package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SStreaks;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CStreakMenu;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Choix des 3 series : clic sur une carte debloquee pour l'equiper ou la retirer.
 * Actives (orange) : remises a zero a la mort. Passives (bleu) : gardees a la mort.
 */
@OnlyIn(Dist.CLIENT)
public class StreakScreen extends Screen {
    private static final int ACCENT = 0xFFFF6A3D;
    private static final int PASSIVE = 0xFF6EC6FF;
    private static final int CARD_W = 150;
    private static final int CARD_H = 56;
    private static final int GAP = 6;
    private static final int SLOTS = 3;

    private static S2CStreakMenu state;
    private final Screen parent;
    private int scroll;

    public StreakScreen(Screen parent) {
        super(Component.literal("Séries"));
        this.parent = parent;
    }

    public static void receive(S2CStreakMenu msg) {
        state = msg;
    }

    @Override
    protected void init() {
        FlNetwork.sendToServer(new C2SStreaks(false, List.of()));
    }

    private int cols() {
        return Math.max(1, Math.min(3, (width - 20) / (CARD_W + GAP)));
    }

    private int gridX() {
        int c = cols();
        return width / 2 - (c * CARD_W + (c - 1) * GAP) / 2;
    }

    private static final int GRID_Y = 84;

    /** {x, y} de la carte i (avec le defilement). */
    private int[] card(int i) {
        int c = cols();
        return new int[]{gridX() + (i % c) * (CARD_W + GAP), GRID_Y + (i / c) * (CARD_H + GAP) - scroll};
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, ACCENT);
        g.drawCenteredString(font, "SÉRIES", width / 2, 7, ACCENT);
        if (state == null) {
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }

        // Emplacements equipes
        int sw = SLOTS * 110 + (SLOTS - 1) * 6;
        int sx = width / 2 - sw / 2;
        for (int i = 0; i < SLOTS; i++) {
            int x = sx + i * 116;
            int y = 32;
            g.fill(x, y, x + 110, y + 26, 0xD0181818);
            if (i < state.equipped.size()) {
                S2CStreakMenu.Row r = row(state.equipped.get(i));
                if (r != null) {
                    int col = r.passive() ? PASSIVE : ACCENT;
                    g.fill(x, y, x + 2, y + 26, col);
                    g.renderItem(StreakHud.icon(r.icon()), x + 5, y + 5);
                    Txt.draw(g, font, r.name(), x + 25, y + 5, 82, 0xFFFFFFFF, false);
                    Txt.draw(g, font, r.cost() + " kills" + (r.passive() ? " · passive" : ""), x + 25, y + 15, 82, col, false);
                }
            } else {
                g.drawCenteredString(font, "emplacement libre", x + 55, y + 9, 0xFF666666);
            }
        }
        // Aide sur deux lignes au plus : elle ne sort plus de l'ecran.
        List<net.minecraft.util.FormattedCharSequence> help = font.split(Component.literal(
                "Clic : équiper / retirer  ·  orange = active (remise à 0 à la mort)  ·  bleu = passive (gardée, plus chère)"), width - 20);
        for (int l = 0; l < Math.min(2, help.size()); l++) {
            g.drawCenteredString(font, help.get(l), width / 2, (help.size() > 1 ? 62 : 66) + l * 10, 0xFF888888);
        }

        S2CStreakMenu.Row hoverRow = null;
        g.enableScissor(0, GRID_Y - 2, width, height - 6);
        for (int i = 0; i < state.rows.size(); i++) {
            S2CStreakMenu.Row r = state.rows.get(i);
            int[] c = card(i);
            if (c[1] + CARD_H < GRID_Y - 2 || c[1] > height) {
                continue;
            }
            boolean eq = state.equipped.contains(r.id());
            boolean hover = mx >= c[0] && mx < c[0] + CARD_W && my >= c[1] && my < c[1] + CARD_H && my >= GRID_Y;
            int col = r.passive() ? PASSIVE : ACCENT;
            g.fill(c[0], c[1], c[0] + CARD_W, c[1] + CARD_H, eq ? 0xE0302820 : hover && r.unlocked() ? 0xE0262626 : 0xD0161616);
            g.fill(c[0], c[1], c[0] + 2, c[1] + CARD_H, r.unlocked() ? col : 0xFF444444);
            if (eq) {
                g.fill(c[0], c[1] + CARD_H - 1, c[0] + CARD_W, c[1] + CARD_H, col);
            }
            g.renderItem(StreakHud.icon(r.icon()), c[0] + 6, c[1] + 6);
            int tc = r.unlocked() ? 0xFFFFFFFF : 0xFF777777;
            Txt.draw(g, font, r.name(), c[0] + 27, c[1] + 6, CARD_W - 60, tc, false);
            String cost = r.cost() + (r.passive() ? " P" : " A");
            g.drawString(font, cost, c[0] + CARD_W - 5 - font.width(cost), c[1] + 6, r.unlocked() ? col : 0xFF555555, false);
            List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.literal(r.desc()), CARD_W - 32);
            int maxLines = r.unlocked() ? 4 : 3;
            for (int l = 0; l < Math.min(maxLines, lines.size()); l++) {
                if (l == maxLines - 1 && lines.size() > maxLines) {
                    // Derniere ligne visible : coupee avec « … » (texte complet au survol).
                    g.drawString(font, lines.get(l), c[0] + 27, c[1] + 17 + l * 9, 0xFFAAAAAA, false);
                    g.drawString(font, "…", c[0] + 27 + Math.min(font.width(lines.get(l)), CARD_W - 38), c[1] + 17 + l * 9, 0xFFAAAAAA, false);
                } else {
                    g.drawString(font, lines.get(l), c[0] + 27, c[1] + 17 + l * 9, 0xFFAAAAAA, false);
                }
            }
            if (!r.unlocked()) {
                Txt.draw(g, font, "Verrouillé · " + r.source(), c[0] + 6, c[1] + CARD_H - 10, CARD_W - 10, 0xFFCC8844, false);
            }
            if (hover && my < height - 6) {
                hoverRow = r;
            }
        }
        g.disableScissor();
        super.render(g, mx, my, partial);
        if (hoverRow != null) {
            List<Component> tip = new java.util.ArrayList<>();
            tip.add(Component.literal(hoverRow.name()));
            tip.add(Component.literal(hoverRow.desc()).withStyle(net.minecraft.ChatFormatting.GRAY));
            if (!hoverRow.unlocked()) {
                tip.add(Component.literal("Verrouillé · " + hoverRow.source()).withStyle(net.minecraft.ChatFormatting.GOLD));
            }
            g.renderComponentTooltip(font, tip, mx, my);
        }
    }

    private S2CStreakMenu.Row row(String id) {
        for (S2CStreakMenu.Row r : state.rows) {
            if (r.id().equals(id)) {
                return r;
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || state == null || my < GRID_Y) {
            return super.mouseClicked(mx, my, button);
        }
        for (int i = 0; i < state.rows.size(); i++) {
            int[] c = card(i);
            if (mx >= c[0] && mx < c[0] + CARD_W && my >= c[1] && my < c[1] + CARD_H) {
                S2CStreakMenu.Row r = state.rows.get(i);
                if (!r.unlocked()) {
                    return true;
                }
                List<String> eq = new ArrayList<>(state.equipped);
                if (!eq.remove(r.id())) {
                    if (eq.size() >= SLOTS) {
                        eq.remove(eq.size() - 1);
                    }
                    eq.add(r.id());
                }
                FlNetwork.sendToServer(new C2SStreaks(true, eq));
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (state != null) {
            int rows = (state.rows.size() + cols() - 1) / cols();
            int max = Math.max(0, GRID_Y + rows * (CARD_H + GAP) - (height - 10));
            scroll = Math.max(0, Math.min(max, scroll - (int) (delta * 20)));
        }
        return true;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
