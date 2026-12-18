package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SPass;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CPass;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu PASSE : passe de saison gratuit. En-tete (saison, palier, barre de points), grille des paliers
 * (obtenus en vert, prochain en surbrillance), bareme des points en bas. Defile a la molette.
 */
@OnlyIn(Dist.CLIENT)
public class PassScreen extends Screen {
    private static final int ACCENT = 0xFFBEF232;
    private static final int GREEN = 0xFF55D66B;
    private static final int CARD_W = 92;
    private static final int CARD_H = 58;
    private static final int GAP = 6;
    private static final int GRID_Y = 74;

    private static S2CPass state;
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private final Screen parent;
    private int scroll;
    private int ticks;

    public PassScreen(Screen parent) {
        super(Component.literal("Passe de saison"));
        this.parent = parent;
    }

    public static void receive(S2CPass msg) {
        state = msg;
    }

    private static ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec == null ? "" : spec, k -> {
            ItemStack s = k.isEmpty() ? ItemStack.EMPTY : ClientCrates.parse(k);
            return s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.PAPER) : s;
        });
    }

    @Override
    protected void init() {
        FlNetwork.sendToServer(new C2SPass());
    }

    @Override
    public void tick() {
        // Rafraichi toutes les 5 s : les points montent pendant qu'on regarde le menu en partie.
        if (++ticks % 100 == 0) {
            FlNetwork.sendToServer(new C2SPass());
        }
    }

    @Override
    public void onClose() {
        // Meme sortie que les autres onglets de stats ; parent quand on vient d'ailleurs.
        Minecraft.getInstance().setScreen(parent != null ? parent : new com.codmatchmaking.client.gui.LoadoutSelectionScreen());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int t = button == 0 ? StatsScreen.tabAt(width, mx, my) : -1;
        if (t >= 0 && t != StatsScreen.TAB_PASS) {
            StatsScreen.open(t);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private int cols() {
        return Math.max(1, Math.min(10, (width - 20 + GAP) / (CARD_W + GAP)));
    }

    private int gridX() {
        int c = cols();
        return width / 2 - (c * CARD_W + (c - 1) * GAP) / 2;
    }

    private int bottom() {
        return height - 40;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        StatsScreen.drawTabs(g, font, width, StatsScreen.TAB_PASS, mx, my);
        S2CPass s = state;
        if (s == null) {
            Txt.center(g, font, "Chargement...", width / 2, height / 2, width - 20, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int total = s.tiers.size();
        int tier = Math.min(total, s.points / Math.max(1, s.tierPoints));
        boolean maxed = tier >= total;
        int into = maxed ? s.tierPoints : s.points % Math.max(1, s.tierPoints);

        // En-tete : palier et barre du palier en cours.
        int bw = Math.min(420, width - 40);
        int bx = width / 2 - bw / 2;
        String head;
        if (!s.active) {
            head = s.startLabel.isEmpty() ? "Le passe n'est pas actif." : "Le passe commence le " + s.startLabel + ".";
        } else if (maxed) {
            head = "Passe terminé : " + total + "/" + total + " paliers. Bravo !";
        } else {
            head = "Saison " + s.season + "  ·  Palier " + tier + "/" + total + "  ·  " + into + " / " + s.tierPoints + " points vers le palier " + (tier + 1);
        }
        Txt.center(g, font, head, width / 2, 32, width - 20, 0xFFE8ECF0);
        g.fill(bx, 46, bx + bw, 54, 0xFF1A1E22);
        int fill = (int) ((long) bw * into / Math.max(1, s.tierPoints));
        g.fill(bx, 46, bx + (s.active ? fill : 0), 54, maxed ? GREEN : ACCENT);
        Txt.center(g, font, "Points gagnés en jeu : les paliers se débloquent tout seuls.", width / 2, 60, width - 20, 0xFF888888);

        // Grille des paliers.
        int c = cols();
        int gx = gridX();
        int top = GRID_Y;
        int bot = bottom();
        g.enableScissor(0, top - 2, width, bot);
        String tip = null;
        for (int i = 0; i < total; i++) {
            int x = gx + (i % c) * (CARD_W + GAP);
            int y = top + (i / c) * (CARD_H + GAP) - scroll;
            if (y + CARD_H < top - 2 || y > bot) {
                continue;
            }
            S2CPass.Tier t = s.tiers.get(i);
            boolean got = s.active && i < tier;
            boolean next = s.active && i == tier;
            int border = got ? GREEN : next ? ACCENT : 0xFF3A4046;
            g.fill(x, y, x + CARD_W, y + CARD_H, got ? 0xE0142014 : next ? 0xE0222A14 : 0xE0121518);
            g.fill(x, y, x + CARD_W, y + 1, border);
            g.fill(x, y + CARD_H - 1, x + CARD_W, y + CARD_H, border);
            g.fill(x, y, x + 1, y + CARD_H, border);
            g.fill(x + CARD_W - 1, y, x + CARD_W, y + CARD_H, border);
            g.drawString(font, String.valueOf(i + 1), x + 4, y + 4, got ? GREEN : next ? ACCENT : 0xFF8A8A8A, false);
            if (got) {
                Txt.right(g, font, "✔", x + CARD_W - 4, y + 4, 12, GREEN, false);
            }
            g.renderItem(icon(t.icon()), x + CARD_W / 2 - 8, y + 14);
            Txt.center(g, font, t.label(), x + CARD_W / 2, y + CARD_H - 13, CARD_W - 6, got ? 0xFFBBBBBB : 0xFFE8ECF0);
            if (mx >= x && mx < x + CARD_W && my >= y && my < y + CARD_H && my >= top && my < bot) {
                tip = "Palier " + (i + 1) + " : " + t.label();
            }
        }
        g.disableScissor();

        // Bareme.
        String rules = String.join("   ·   ", s.rules);
        Txt.center(g, font, rules, width / 2, height - 28, width - 20, 0xFF9A9A9A);
        g.drawCenteredString(font, "[ESC] Retour", width / 2, height - 12, 0xFF666666);
        super.render(g, mx, my, partial);
        if (tip != null) {
            g.renderComponentTooltip(font, List.of(Component.literal(tip)), mx, my);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (state != null) {
            int rows = (state.tiers.size() + cols() - 1) / cols();
            int max = Math.max(0, GRID_Y + rows * (CARD_H + GAP) - bottom());
            scroll = Math.max(0, Math.min(max, scroll - (int) (delta * 20)));
        }
        return true;
    }
}
