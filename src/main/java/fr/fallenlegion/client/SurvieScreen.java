package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SSurvie;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CSurvie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Onglet SURVIE des stats : JOUER (difficulte, creer une partie, parties a rejoindre), BOUTIQUE (achats de
 * depart payes avec l'argent de la Survie) et CLASSEMENT (score = vagues x multiplicateur de difficulte).
 */
@OnlyIn(Dist.CLIENT)
public class SurvieScreen extends Screen {
    private static final int ACCENT = 0xFF6BCB3F;
    private static final int GOLD = 0xFFE8B04A;
    private static final String[] DIFFS = {"FACILE", "NORMAL", "DIFFICILE", "CAUCHEMAR"};
    private static final String[] DIFF_KEYS = {"FACILE", "NORMAL", "DIFFICILE", "CAUCHEMAR"};
    private static final int[] DIFF_COLORS = {0xFF55FF55, 0xFFE8ECF0, 0xFFFFAA00, 0xFFFF5555};
    private static final String[] DIFF_DESC = {
            "Monstres : PV x0.75, dégâts x0.7, nombre x0.8. Gains et score x0.75.",
            "Réglage de base. Gains et score x1.",
            "Monstres : PV x1.35, dégâts x1.3, nombre x1.2. Gains et score x1.5.",
            "Monstres : PV x1.8, dégâts x1.6, nombre x1.4. Gains et score x2."};
    private static final int ROW = 24;

    private static S2CSurvie state;
    private static int diff = 1;
    private int sub;
    private int scroll;

    public SurvieScreen() {
        super(Component.literal("Survie"));
        FlNetwork.sendToServer(new C2SSurvie("open", ""));
    }

    public static void receive(S2CSurvie msg) {
        state = msg;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof SurvieScreen s) {
            if (msg.close) {
                mc.setScreen(null);
                return;
            }
            s.rebuildWidgets();
        }
    }

    private int w() {
        return Math.min(width - 20, 420);
    }

    private int left() {
        return width / 2 - w() / 2;
    }

    private int top() {
        return 56;
    }

    private void send(String action, String a) {
        FlNetwork.sendToServer(new C2SSurvie(action, a));
    }

    @Override
    protected void init() {
        int x = left();
        int sw = (w() - 8) / 3;
        String[] subs = {"JOUER", "BOUTIQUE", "CLASSEMENT"};
        for (int i = 0; i < 3; i++) {
            int idx = i;
            addRenderableWidget(new FlPauseScreen.FlButton(x + i * (sw + 4), 30, sw, 18, subs[i], i == sub ? ACCENT : 0xFF8A8A8A, b -> {
                sub = idx;
                scroll = 0;
                rebuildWidgets();
            }));
        }
        if (state == null) {
            return;
        }
        if (sub == 0) {
            initPlay(x);
        } else if (sub == 1) {
            initShop(x);
        }
    }

    private S2CSurvie.Game myGame() {
        for (S2CSurvie.Game g : state.games) {
            if (g.mine()) {
                return g;
            }
        }
        return null;
    }

    private void initPlay(int x) {
        int y = top() + 14;
        int dw = (w() - 12) / 4;
        S2CSurvie.Game mine = myGame();
        for (int i = 0; i < 4; i++) {
            int idx = i;
            int shown = mine != null && mine.joinable() ? mine.diff() : diff;
            addRenderableWidget(new FlPauseScreen.FlButton(x + i * (dw + 4), y, dw, 18, DIFFS[i], i == shown ? DIFF_COLORS[i] : 0xFF6A6A6A, b -> {
                diff = idx;
                if (mine != null && mine.joinable()) {
                    send("diff", DIFF_KEYS[idx]);
                } else {
                    rebuildWidgets();
                }
            }));
        }
        y += 36;
        addRenderableWidget(new FlPauseScreen.FlButton(x, y, w(), 20, "CRÉER UNE PARTIE (" + DIFFS[diff] + ")", ACCENT,
                b -> send("create", DIFF_KEYS[diff])));
        y += 44;
        for (S2CSurvie.Game g : state.games) {
            if (y > height - 60) {
                break;
            }
            if (g.joinable() && !g.mine()) {
                addRenderableWidget(new FlPauseScreen.FlButton(x + w() - 80, y, 80, 18, "REJOINDRE", ACCENT, b -> send("join", g.map())));
            }
            y += ROW;
        }
    }

    private int shopTop() {
        return top() + 14;
    }

    private int shopRows() {
        return Math.max(1, (height - 50 - shopTop()) / ROW);
    }

    private void initShop(int x) {
        int y = shopTop();
        int rows = shopRows();
        scroll = Math.max(0, Math.min(scroll, state.shop.size() - rows));
        for (int i = scroll; i < state.shop.size() && i < scroll + rows; i++) {
            S2CSurvie.Shop it = state.shop.get(i);
            boolean can = state.coins >= it.price() && it.owned() < it.max();
            FlPauseScreen.FlButton b = new FlPauseScreen.FlButton(x + w() - 70, y + 2, 70, 18, it.owned() >= it.max() ? "PRIS" : "ACHETER",
                    can ? ACCENT : 0xFF6A6A6A, btn -> send("buy", it.id()));
            b.active = can;
            addRenderableWidget(b);
            y += ROW;
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (sub == 1 && state != null) {
            int before = scroll;
            scroll = Math.max(0, Math.min(scroll - (int) Math.signum(delta), state.shop.size() - shopRows()));
            if (scroll != before) {
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int t = button == 0 ? StatsScreen.tabAt(width, mx, my) : -1;
        if (t >= 0 && t != StatsScreen.TAB_SURVIE) {
            StatsScreen.open(t);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void section(GuiGraphics g, String title, int y) {
        g.drawString(font, title, left(), y, ACCENT, false);
        g.fill(left(), y + 10, left() + w(), y + 11, 0x406BCB3F);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        StatsScreen.drawTabs(g, font, width, StatsScreen.TAB_SURVIE, mx, my);
        if (state == null) {
            Txt.center(g, font, "Chargement...", width / 2, height / 2, width - 20, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int x = left();
        if (sub == 0) {
            renderPlay(g, x);
        } else if (sub == 1) {
            renderShop(g, x);
        } else {
            renderBoard(g, x);
        }
        if (!state.message.isEmpty()) {
            Txt.center(g, font, state.message, width / 2, height - 26, w(), state.ok ? 0xFF55FF55 : 0xFFFF5555);
        }
        g.drawCenteredString(font, "[ESC] Retour", width / 2, height - 12, 0xFF666666);
        super.render(g, mx, my, partial);
    }

    private void renderPlay(GuiGraphics g, int x) {
        section(g, "DIFFICULTÉ", top());
        Txt.right(g, font, state.coins + " $", x + w(), top(), 120, GOLD, false);
        S2CSurvie.Game mine = myGame();
        int shown = mine != null && mine.joinable() ? mine.diff() : diff;
        Txt.draw(g, font, DIFF_DESC[shown], x, top() + 36, w(), 0xFF9A9A9A, false);
        int y = top() + 74;
        section(g, "PARTIES (" + state.games.size() + ")", y);
        y += 14;
        if (state.games.isEmpty()) {
            Txt.draw(g, font, "Aucune partie en cours. Crée la tienne : les autres pourront la rejoindre pendant 20 s.",
                    x, y + 4, w(), 0xFF777777, false);
            return;
        }
        for (S2CSurvie.Game gm : state.games) {
            if (y > height - 60) {
                break;
            }
            if (gm.mine()) {
                g.fill(x, y, x + w(), y + ROW - 4, 0x306BCB3F);
            }
            int d = Math.max(0, Math.min(3, gm.diff()));
            Txt.draw(g, font, gm.map() + " · " + gm.host(), x + 4, y + 1, w() - 90, 0xFFFFFFFF, false);
            Txt.draw(g, font, DIFFS[d] + " · " + gm.players() + " joueur(s) · " + gm.state(), x + 4, y + 11, w() - 90, DIFF_COLORS[d], false);
            if (!gm.joinable()) {
                Txt.right(g, font, "en cours", x + w() - 4, y + 6, 80, 0xFF8A8A8A, false);
            } else if (gm.mine()) {
                Txt.right(g, font, "ta partie", x + w() - 4, y + 6, 80, ACCENT, false);
            }
            y += ROW;
        }
    }

    private void renderShop(GuiGraphics g, int x) {
        section(g, "BOUTIQUE · utilisé à ta prochaine partie", top());
        Txt.right(g, font, state.coins + " $", x + w(), top(), 120, GOLD, false);
        int y = shopTop();
        int rows = shopRows();
        for (int i = scroll; i < state.shop.size() && i < scroll + rows; i++) {
            S2CSurvie.Shop it = state.shop.get(i);
            g.fill(x, y, x + w(), y + ROW - 2, 0x60101010);
            ItemStack icon = ClientCrates.parse(it.icon());
            if (icon != null && !icon.isEmpty()) {
                g.renderItem(icon, x + 3, y + 3);
            }
            int tw = w() - 24 - 150;
            Txt.draw(g, font, it.label() + (it.owned() > 0 ? "  (" + it.owned() + "/" + it.max() + ")" : ""), x + 24, y + 2, tw,
                    it.owned() > 0 ? ACCENT : 0xFFFFFFFF, false);
            Txt.draw(g, font, it.desc(), x + 24, y + 12, tw, 0xFF8A8A8A, false);
            Txt.right(g, font, it.price() + " $", x + w() - 76, y + 7, 70, state.coins >= it.price() ? GOLD : 0xFF995555, false);
            y += ROW;
        }
        if (state.shop.size() > rows) {
            Txt.center(g, font, "molette : " + (scroll + 1) + "-" + Math.min(state.shop.size(), scroll + rows) + " / " + state.shop.size(),
                    width / 2, y + 2, w(), 0xFF666666);
        }
        Txt.draw(g, font, "Argent gagné en Survie : par kill et par vague nettoyée, multiplié par la difficulté.",
                x, height - 40, w(), 0xFF777777, false);
    }

    private void renderBoard(GuiGraphics g, int x) {
        section(g, "CLASSEMENT SURVIE · score = vagues x difficulté x10", top());
        int y = top() + 14;
        if (state.board.isEmpty()) {
            Txt.draw(g, font, "Aucun score pour l'instant.", x, y + 4, w(), 0xFF777777, false);
            return;
        }
        for (int i = 0; i < state.board.size(); i++) {
            if (y > height - 44) {
                break;
            }
            S2CSurvie.Row r = state.board.get(i);
            int d = Math.max(0, Math.min(3, r.diff()));
            g.drawString(font, (i + 1) + ".", x + 2, y + 6, GOLD, false);
            Txt.draw(g, font, r.players(), x + 22, y + 1, w() - 150, 0xFFFFFFFF, false);
            Txt.draw(g, font, "vague " + r.wave() + " · " + DIFFS[d] + " · " + r.date(), x + 22, y + 11, w() - 150, DIFF_COLORS[d], false);
            Txt.right(g, font, String.valueOf(r.score()), x + w() - 4, y + 6, 60, GOLD, false);
            y += ROW;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(new com.codmatchmaking.client.gui.LoadoutSelectionScreen());
    }
}
