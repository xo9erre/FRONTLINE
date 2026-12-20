package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SCoopBonus;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCoopBonus;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Survie : menu de preparation (avant la vague 1, temps illimite) et d'entre-vagues (3 cartes bonus + boutique).
 * Clic sur une carte = choix, clic sur un article = achat, PRET quand on a fini. Le chef peut lancer sans attendre.
 * Echap ferme le menu ; /boutique le rouvre tant que la boutique est ouverte.
 */
@OnlyIn(Dist.CLIENT)
public class CoopBonusScreen extends Screen {
    private static final int ACCENT = 0xFF9BD24A;
    private static final int GOLD = 0xFFE8B04A;
    private static final int CARD_W = 124;
    private static final int CARD_H = 66;
    private static final int GAP = 10;
    private static final int ROW = 20;

    private S2CCoopBonus state;
    private long until;
    private int scroll;

    private CoopBonusScreen(S2CCoopBonus state) {
        super(Component.literal("Boutique de Survie"));
        set(state);
    }

    private void set(S2CCoopBonus s) {
        state = s;
        until = s.seconds < 0 ? -1 : System.currentTimeMillis() + s.seconds * 1000L;
    }

    public static void receive(S2CCoopBonus msg) {
        Minecraft mc = Minecraft.getInstance();
        if (msg.phase == 0) {
            if (mc.screen instanceof CoopBonusScreen) {
                mc.setScreen(null);
            }
            return;
        }
        if (mc.screen instanceof CoopBonusScreen cs) {
            cs.set(msg);
            cs.rebuildWidgets();
        } else if (msg.open) {
            mc.setScreen(new CoopBonusScreen(msg));
        }
    }

    private void send(String action) {
        FlNetwork.sendToServer(new C2SCoopBonus(action));
    }

    // ------------------------------------------------------------------ mise en page

    private boolean hasCards() {
        return !state.cards.isEmpty();
    }

    private int cardsY() {
        return 44;
    }

    private int cardW() {
        int n = Math.max(1, state.cards.size());
        return Math.min(CARD_W, (width - 20 - (n - 1) * GAP) / n);
    }

    private int cardX(int i) {
        int n = state.cards.size();
        int w = cardW();
        return width / 2 - (n * w + (n - 1) * GAP) / 2 + i * (w + GAP);
    }

    private int shopTop() {
        if (hasCards()) {
            return cardsY() + CARD_H + 8;
        }
        return state.picked.isEmpty() ? 34 : 48;
    }

    private int gridTop() {
        return shopTop() + 13;
    }

    private int colW() {
        return Math.min(210, (width - 30) / 2);
    }

    private int gridLeft() {
        return width / 2 - colW() - 3;
    }

    private int visibleRows() {
        return Math.max(1, (height - 58 - gridTop()) / ROW);
    }

    private int totalRows() {
        return (state.shop.size() + 1) / 2;
    }

    private int bottomY() {
        return height - 26;
    }

    private int hoveredCard(double mx, double my) {
        if (!hasCards()) {
            return -1;
        }
        int y = cardsY();
        for (int i = 0; i < state.cards.size(); i++) {
            int x = cardX(i);
            if (mx >= x && mx < x + cardW() && my >= y && my < y + CARD_H) {
                return i;
            }
        }
        return -1;
    }

    private int hoveredItem(double mx, double my) {
        int top = gridTop();
        if (my < top || my >= top + visibleRows() * ROW) {
            return -1;
        }
        int col = mx >= gridLeft() && mx < gridLeft() + colW() ? 0 : mx >= gridLeft() + colW() + 6 && mx < gridLeft() + 2 * colW() + 6 ? 1 : -1;
        if (col < 0) {
            return -1;
        }
        int row = (int) ((my - top) / ROW) + scroll;
        int i = row * 2 + col;
        return i < state.shop.size() ? i : -1;
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        scroll = Math.max(0, Math.min(scroll, totalRows() - visibleRows()));
        int y = bottomY();
        int bw = 110;
        boolean force = state.chef && state.total > 1;
        int x = force ? width / 2 - bw - 4 : width / 2 - bw / 2;
        addRenderableWidget(new FlPauseScreen.FlButton(x, y, bw, 20, state.meReady ? "PRÊT ✔ (annuler)" : "PRÊT",
                state.meReady ? ACCENT : GOLD, b -> send("ready")));
        if (force) {
            addRenderableWidget(new FlPauseScreen.FlButton(width / 2 + 4, y, bw, 20, "LANCER (chef)", 0xFFFF7755, b -> send("force")));
        }
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fillGradient(0, 0, width, height, 0xB0000000, 0xD0000000);
        String title = state.phase == 1 ? "PRÉPARATION" : "VAGUE " + state.wave + " NETTOYÉE";
        Txt.center(g, font, title, width / 2, 8, width - 20, ACCENT);
        String time;
        if (until < 0) {
            time = "temps illimité : la vague 1 part quand tout le monde est prêt";
        } else {
            long left = Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
            time = "vague suivante dans " + left + " s, ou dès que tout le monde est prêt";
        }
        Txt.center(g, font, time, width / 2, 20, width - 20, 0xFFAAAAAA);

        int hc = hoveredCard(mx, my);
        if (hasCards()) {
            renderCards(g, hc);
        } else if (!state.picked.isEmpty()) {
            Txt.center(g, font, "Bonus pris : " + state.picked, width / 2, 34, width - 20, ACCENT);
        }

        int top = shopTop();
        int gl = gridLeft();
        int gw = colW() * 2 + 6;
        g.drawString(font, "BOUTIQUE", gl, top, ACCENT, false);
        Txt.right(g, font, state.coins + " $", gl + gw, top, 120, GOLD, false);
        g.fill(gl, top + 10, gl + gw, top + 11, 0x409BD24A);

        int hi = hoveredItem(mx, my);
        int rows = visibleRows();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < 2; c++) {
                int i = (r + scroll) * 2 + c;
                if (i >= state.shop.size()) {
                    continue;
                }
                renderItem(g, state.shop.get(i), gl + c * (colW() + 6), gridTop() + r * ROW, i == hi);
            }
        }
        if (totalRows() > rows) {
            Txt.center(g, font, "molette : " + (scroll + 1) + "-" + Math.min(totalRows(), scroll + rows) + " / " + totalRows(),
                    width / 2, gridTop() + rows * ROW + 1, gw, 0xFF666666);
        }

        String info;
        int infoColor = 0xFFCCCCCC;
        if (hi >= 0) {
            info = state.shop.get(hi).desc();
        } else if (!state.message.isEmpty()) {
            info = state.message;
            infoColor = state.ok ? 0xFF55FF55 : 0xFFFF5555;
        } else {
            info = "Argent gagné par kill et par vague, gardé d'une partie à l'autre.";
            infoColor = 0xFF777777;
        }
        Txt.center(g, font, info, width / 2, bottomY() - 24, width - 20, infoColor);
        String who = state.ready + "/" + state.total + " prêt(s)" + (state.chefName.isEmpty() ? "" : "  ·  chef : " + state.chefName);
        Txt.center(g, font, who, width / 2, bottomY() - 12, width - 20, state.meReady ? ACCENT : 0xFFAAAAAA);
        g.drawString(font, "[Échap] fermer · /boutique", 4, height - 10, 0xFF555555, false);
        super.render(g, mx, my, partial);
    }

    private void renderCards(GuiGraphics g, int hov) {
        int y = cardsY();
        int w = cardW();
        Txt.center(g, font, "CHOISIS UN BONUS (gratuit)", width / 2, y - 11, width - 20, 0xFFFFFFFF);
        for (int i = 0; i < state.cards.size(); i++) {
            S2CCoopBonus.Card c = state.cards.get(i);
            int x = cardX(i);
            boolean hot = i == hov;
            int border = hot ? ACCENT : 0xFF3A4046;
            int cy = y + 2;
            g.fill(x, cy, x + w, cy + CARD_H - 2, hot ? 0xF0202A18 : 0xF0141719);
            g.fill(x, cy, x + w, cy + 1, border);
            g.fill(x, cy + CARD_H - 3, x + w, cy + CARD_H - 2, border);
            g.fill(x, cy, x + 1, cy + CARD_H - 2, border);
            g.fill(x + w - 1, cy, x + w, cy + CARD_H - 2, border);
            ItemStack icon = ClientCrates.parse(c.icon());
            if (icon == null || icon.isEmpty()) {
                icon = new ItemStack(net.minecraft.world.item.Items.NETHER_STAR);
            }
            g.renderItem(icon, x + 4, cy + 4);
            Txt.draw(g, font, c.label(), x + 24, cy + 8, w - 28, hot ? 0xFFFFFFFF : ACCENT, false);
            List<FormattedCharSequence> lines = font.split(Component.literal(c.desc()), w - 8);
            int ly = cy + 24;
            for (int k = 0; k < Math.min(3, lines.size()); k++) {
                g.drawString(font, lines.get(k), x + 4, ly, 0xFFCCCCCC, false);
                ly += 10;
            }
        }
    }

    private void renderItem(GuiGraphics g, S2CCoopBonus.Item it, int x, int y, boolean hot) {
        boolean afford = state.coins >= it.price();
        boolean can = it.available() && afford;
        g.fill(x, y, x + colW(), y + ROW - 2, hot && can ? 0x80304020 : 0x60101010);
        if (hot) {
            int b = can ? ACCENT : 0xFF6A3030;
            g.fill(x, y, x + colW(), y + 1, b);
            g.fill(x, y + ROW - 3, x + colW(), y + ROW - 2, b);
        }
        ItemStack icon = ClientCrates.parse(it.icon());
        if (icon != null && !icon.isEmpty()) {
            g.renderItem(icon, x + 2, y + 2);
        }
        String label = it.label() + (it.bought() > 0 ? " (" + it.bought() + "/" + it.max() + ")" : "");
        Txt.draw(g, font, label, x + 21, y + 6, colW() - 21 - 50, it.available() ? 0xFFFFFFFF : 0xFF777777, false);
        Txt.right(g, font, it.available() ? it.price() + " $" : "max", x + colW() - 4, y + 6, 48,
                !it.available() ? 0xFF777777 : afford ? GOLD : 0xFF995555, false);
    }

    // ------------------------------------------------------------------ entrees

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            int c = hoveredCard(mx, my);
            if (c >= 0) {
                send("card:" + state.cards.get(c).id());
                return true;
            }
            int i = hoveredItem(mx, my);
            if (i >= 0) {
                S2CCoopBonus.Item it = state.shop.get(i);
                if (it.available() && state.coins >= it.price()) {
                    send("buy:" + it.id());
                }
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int before = scroll;
        scroll = Math.max(0, Math.min(scroll - (int) Math.signum(delta), totalRows() - visibleRows()));
        return scroll != before || super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void tick() {
        if (until >= 0 && System.currentTimeMillis() > until + 3000) {
            onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
