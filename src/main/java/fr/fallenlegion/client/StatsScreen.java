package fr.fallenlegion.client;

import com.codmatchmaking.client.gui.LoadoutSelectionScreen;
import fr.fallenlegion.net.C2SJoinRanked;
import fr.fallenlegion.net.C2SRequestStats;
import net.minecraft.client.Minecraft;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CStats;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Onglet ARMES (kills / morts / K/D par arme) et onglet RANKED (points, rang, top 10). */
@OnlyIn(Dist.CLIENT)
public class StatsScreen extends Screen {
    public static final int TAB_WEAPONS = 0;
    public static final int TAB_RANKED = 1;
    public static final int TAB_CHALLENGES = 2;
    public static final int TAB_PASS = 3;
    public static final int TAB_SURVIE = 4;
    public static final int TAB_PARCOURS = 5;
    private static final int TABS = 6;
    private static final String[] TAB_NAMES = {"ARMES", "RANKED", "DÉFIS", "PASSE", "SURVIE", "PARCOURS"};
    private static final int ROW_H = 20;
    private static final int ACCENT = 0xFFFFAA00;

    private int tab;
    private int scroll;
    /** Onglet DEFIS : defilement en pixels, hauteur du contenu, glisser de la barre. */
    private int chScroll;
    private int chContent;
    private boolean chDrag;
    private double chDragY;
    private int chDragStart;

    public StatsScreen(int tab) {
        super(Component.literal("Stats"));
        this.tab = tab;
    }

    private static String kd(int kills, int deaths) {
        double v = deaths > 0 ? (double) kills / deaths : kills;
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private int[] tabRect(int i) {
        return tabRect(width, i);
    }

    /** Onglets partages avec le menu PASSE (meme barre en haut). */
    static int[] tabRect(int width, int i) {
        int w = Math.min(100, (width - 8 - (TABS - 1) * 4) / TABS);
        int x0 = width / 2 - (TABS * w + (TABS - 1) * 4) / 2;
        return new int[]{x0 + i * (w + 4), 4, w, 18};
    }

    static void drawTabs(GuiGraphics g, net.minecraft.client.gui.Font font, int width, int active, int mx, int my) {
        g.fill(0, 0, width, 26, 0xDD000000);
        for (int i = 0; i < TABS; i++) {
            int[] r = tabRect(width, i);
            boolean hover = mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
            ClientHooks.drawButton(g, font, r, TAB_NAMES[i], i == active ? ACCENT : 0xFF888888, hover || i == active);
        }
    }

    /** Onglet sous la souris, ou -1. */
    static int tabAt(int width, double mx, double my) {
        for (int i = 0; i < TABS; i++) {
            int[] r = tabRect(width, i);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                return i;
            }
        }
        return -1;
    }

    /** Ouvre l'onglet voulu : PASSE a son propre ecran, les autres sont dans StatsScreen. */
    static void open(int tab) {
        Minecraft mc = Minecraft.getInstance();
        if (tab == TAB_PASS) {
            mc.setScreen(new PassScreen(null));
        } else if (tab == TAB_SURVIE) {
            mc.setScreen(new SurvieScreen());
        } else if (tab == TAB_PARCOURS) {
            mc.setScreen(new ParcoursScreen());
        } else {
            if (ClientStats.get() == null) {
                FlNetwork.sendToServer(new C2SRequestStats());
            }
            mc.setScreen(new StatsScreen(tab));
        }
    }

    private int[] rankedButton() {
        return new int[]{width / 2 - 90, height - 46, 180, 22};
    }

    private int tableWidth() {
        return Math.min(width - 20, 380);
    }

    private int listTop() {
        return 46;
    }

    private int listBottom() {
        return height - 40;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        drawTabs(g, font, width, tab, mouseX, mouseY);
        S2CStats d = ClientStats.get();
        if (d == null) {
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
        } else if (tab == TAB_WEAPONS) {
            renderWeapons(g, d);
        } else if (tab == TAB_CHALLENGES) {
            renderChallenges(g, d);
        } else {
            renderRanked(g, d, mouseX, mouseY);
        }
        g.drawCenteredString(font, "[ESC] Retour", width / 2, height - 12, 0xFF666666);
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void renderWeapons(GuiGraphics g, S2CStats d) {
        int tw = tableWidth();
        int x = (width - tw) / 2;
        int cKills = x + tw - 150;
        int cDeaths = x + tw - 95;
        int cKd = x + tw - 40;
        int y = 32;
        g.drawString(font, "ARME", x + 24, y, 0xFF888888, false);
        g.drawCenteredString(font, "KILLS", cKills, y, 0xFF888888);
        g.drawCenteredString(font, "MORTS", cDeaths, y, 0xFF888888);
        g.drawCenteredString(font, "K/D", cKd, y, 0xFF888888);
        if (d.weapons.isEmpty()) {
            Txt.center(g, font, "Aucune stat pour l'instant : joue une partie !", width / 2, height / 2, width - 20, 0xFFAAAAAA);
            return;
        }
        int top = listTop();
        int bottom = listBottom();
        int visible = Math.max(1, (bottom - top) / ROW_H);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, d.weapons.size() - visible)));
        int totalK = 0;
        int totalD = 0;
        for (S2CStats.WeaponRow r : d.weapons) {
            totalK += r.kills();
            totalD += r.deaths();
        }
        for (int i = 0; i < visible && i + scroll < d.weapons.size(); i++) {
            S2CStats.WeaponRow r = d.weapons.get(i + scroll);
            int ry = top + i * ROW_H;
            g.fill(x, ry, x + tw, ry + ROW_H - 2, (i % 2 == 0) ? 0xA0181818 : 0xA0222222);
            if (!r.icon().isEmpty()) {
                g.renderItem(r.icon(), x + 2, ry + 1);
            }
            String camo = r.camo().isEmpty() ? "" : r.camo().toUpperCase(Locale.ROOT);
            int camoW = camo.isEmpty() ? 0 : font.width(camo) + 8;
            String name = Txt.fit(font, r.name().getString(), cKills - 30 - (x + 24) - camoW);
            int nameColor = r.camoRgb() != 0 ? 0xFF000000 | r.camoRgb() : 0xFFFFFFFF;
            g.drawString(font, name, x + 24, ry + 5, nameColor, false);
            if (!camo.isEmpty()) {
                int bx = x + 24 + font.width(name) + 5;
                g.fill(bx - 2, ry + 3, bx + font.width(camo) + 2, ry + 15, 0x40000000 | (r.camoRgb() & 0xFFFFFF));
                g.drawString(font, camo, bx, ry + 5, 0xFF000000 | r.camoRgb(), false);
            }
            g.drawCenteredString(font, String.valueOf(r.kills()), cKills, ry + 5, 0xFF55FF55);
            g.drawCenteredString(font, String.valueOf(r.deaths()), cDeaths, ry + 5, 0xFFFF5555);
            g.drawCenteredString(font, kd(r.kills(), r.deaths()), cKd, ry + 5, 0xFFFFFF55);
        }
        int ty = bottom + 2;
        g.fill(x, ty, x + tw, ty + 14, 0xC0000000);
        g.drawString(font, "TOTAL (" + d.weapons.size() + " armes)", x + 24, ty + 3, ACCENT, false);
        g.drawCenteredString(font, String.valueOf(totalK), cKills, ty + 3, 0xFF55FF55);
        g.drawCenteredString(font, String.valueOf(totalD), cDeaths, ty + 3, 0xFFFF5555);
        g.drawCenteredString(font, kd(totalK, totalD), cKd, ty + 3, 0xFFFFFF55);
        if (d.weapons.size() > visible) {
            g.drawString(font, "(" + (scroll + 1) + "-" + Math.min(d.weapons.size(), scroll + visible) + " / " + d.weapons.size() + ")",
                    x + 24 + font.width("ARME "), 32, 0xFF666666, false);
        }
    }

    private int chTop() {
        return 30;
    }

    private int chBottom() {
        return height - 20;
    }

    private int chMaxScroll() {
        return Math.max(0, chContent - (chBottom() - chTop()));
    }

    /** Barre de defilement {x, y, w, h} du pouce, ou null si tout tient. */
    private int[] chThumb() {
        int view = chBottom() - chTop();
        if (chContent <= view) {
            return null;
        }
        int x = (width + tableWidth()) / 2 + 4;
        int h = Math.max(14, view * view / chContent);
        int y = chTop() + (int) ((view - h) * (chScroll / (float) chMaxScroll()));
        return new int[] {x, y, 4, h};
    }

    private void renderChallenges(GuiGraphics g, S2CStats d) {
        int tw = tableWidth();
        int x = (width - tw) / 2;
        if (d.challenges.isEmpty() && d.quests.isEmpty() && d.questsTotal == 0) {
            g.drawCenteredString(font, "Aucun defi actif.", width / 2, height / 2, 0xFFAAAAAA);
            return;
        }
        chScroll = Math.max(0, Math.min(chScroll, chMaxScroll()));
        int top = chTop();
        int y = top + 2 - chScroll;
        g.enableScissor(0, top, width, chBottom());
        boolean[] kinds = {false, true};
        for (boolean weekly : kinds) {
            String head = weekly ? "HEBDOMADAIRES" : "QUOTIDIENS";
            String left = weekly ? d.weeklyLeft : d.dailyLeft;
            g.drawString(font, head, x, y, ACCENT, false);
            if (!left.isEmpty()) {
                Txt.right(g, font, "reste " + left, x + tw, y, tw - font.width(head) - 10, 0xFF888888, false);
            }
            y += 12;
            for (S2CStats.ChallengeRow c : d.challenges) {
                if (c.weekly() != weekly) {
                    continue;
                }
                boolean done = c.progress() >= c.target();
                g.fill(x, y, x + tw, y + 26, 0xA0181818);
                g.fill(x, y, x + 2, y + 26, done ? 0xFF55E05A : ACCENT);
                String xp = "+" + c.xp() + " XP";
                Txt.draw(g, font, c.text(), x + 6, y + 3, tw - 16 - font.width(xp), done ? 0xFF55E05A : 0xFFFFFFFF, false);
                g.drawString(font, xp, x + tw - 4 - font.width(xp), y + 3, 0xFFFFFF55, false);
                String prog = done ? "FAIT" : Math.min(c.progress(), c.target()) + " / " + c.target();
                // La barre s'arrete avant le compteur (plus de chevauchement avec "1234 / 5000").
                int bw = Math.max(20, tw - 18 - font.width(prog));
                float p = c.target() <= 0 ? 1F : Math.min(1F, (float) c.progress() / c.target());
                g.fill(x + 6, y + 16, x + 6 + bw, y + 20, 0xFF333333);
                g.fill(x + 6, y + 16, x + 6 + (int) (bw * p), y + 20, done ? 0xFF55E05A : ACCENT);
                g.drawString(font, prog, x + tw - 4 - font.width(prog), y + 14, done ? 0xFF55E05A : 0xFFAAAAAA, false);
                y += 29;
            }
            y += 6;
        }
        y = renderQuests(g, d, x, tw, y);
        g.disableScissor();
        chContent = y + chScroll - top;
        int[] th = chThumb();
        if (th != null) {
            g.fill(th[0], top, th[0] + th[2], chBottom(), 0x60000000);
            g.fill(th[0], th[1], th[0] + th[2], th[1] + th[3], chDrag ? 0xFFFFFFFF : ACCENT);
            // Fondu en bas : il reste des defis plus bas.
            if (chScroll < chMaxScroll()) {
                g.fillGradient(x, chBottom() - 10, x + tw, chBottom(), 0x00000000, 0xA0000000);
            }
        }
    }

    private static final int QUEST = 0xFFE8C15A;
    private final java.util.Map<String, ItemStack> questIcons = new java.util.HashMap<>();

    private ItemStack questIcon(String id) {
        return questIcons.computeIfAbsent(id, k -> {
            ResourceLocation rl = ResourceLocation.tryParse(k);
            net.minecraft.world.item.Item it = rl == null ? null : net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(rl);
            return it == null || it == net.minecraft.world.item.Items.AIR ? new ItemStack(net.minecraft.world.item.Items.PAPER) : new ItemStack(it);
        });
    }

    /** Quetes speciales : seules les decouvertes sont listees, les autres ne sont qu'un nombre. */
    private int renderQuests(GuiGraphics g, S2CStats d, int x, int tw, int y) {
        if (d.questsTotal <= 0 && d.quests.isEmpty()) {
            return y;
        }
        g.drawString(font, "QUÊTES SPÉCIALES", x, y, QUEST, false);
        long doneCount = d.quests.stream().filter(S2CStats.QuestRow::done).count();
        String count = doneCount + " / " + d.questsTotal + " accomplies";
        g.drawString(font, count, x + tw - font.width(count), y, 0xFF888888, false);
        y += 12;
        for (S2CStats.QuestRow q : d.quests) {
            boolean done = q.done();
            boolean locked = q.locked();
            int accent = done ? 0xFF55E05A : locked ? (q.hard() ? 0xFF9A5A5C : 0xFF8F8670) : q.hard() ? 0xFFE5484D : QUEST;
            int h = 26 + 11 * q.objectives().size() + (locked || q.secret() ? 11 : 0);
            g.fill(x, y, x + tw, y + h, done ? 0xA0142014 : locked ? 0xA0141414 : q.hard() ? 0xA0221212 : 0xA0201A10);
            g.fill(x, y, x + 2, y + h, accent);
            g.renderItem(questIcon(q.icon()), x + 6, y + 4);
            int tx = x + 28;
            String tag = done ? "ACCOMPLIE" : q.secret() ? (q.hard() ? "SECRÈTE · DIFFICILE" : "SECRÈTE") : locked ? (q.hard() ? "VERROUILLÉE · DIFFICILE" : "VERROUILLÉE") : q.hard() ? "DIFFICILE" : "";
            int tagW = tag.isEmpty() ? 0 : font.width(tag) + 8;
            Txt.draw(g, font, q.name(), tx, y + 3, tw - (tx - x) - 4 - tagW, accent, false);
            if (!tag.isEmpty()) {
                g.drawString(font, tag, x + tw - 4 - font.width(tag), y + 3, accent, false);
            }
            Txt.draw(g, font, "Récompense : " + q.reward(), tx, y + 14, tw - (tx - x) - 6, 0xFFB08CF0, false);
            int oy = y + 26;
            if (locked) {
                g.drawString(font, "§oPour la débloquer :", tx, oy, 0xFF888888, false);
                oy += 11;
            } else if (q.secret()) {
                Txt.draw(g, font, "§o??? Objectifs secrets, révélés à la fin.", tx, oy, tw - (tx - x) - 6, 0xFF888888, false);
                oy += 11;
            }
            int bw = 90;
            for (S2CStats.QuestObjective o : q.objectives()) {
                boolean ok = o.progress() >= o.target();
                String prog = Math.min(o.progress(), o.target()) + " / " + o.target();
                int px = x + tw - 4 - font.width(prog);
                int bx = px - 6 - bw;
                Txt.draw(g, font, (ok ? "✔ " : "• ") + o.text(), tx, oy, bx - tx - 6, ok ? 0xFF55E05A : 0xFFCCCCCC, false);
                float p = o.target() <= 0 ? 1F : Math.min(1F, (float) o.progress() / o.target());
                g.fill(bx, oy + 2, bx + bw, oy + 6, 0xFF333333);
                g.fill(bx, oy + 2, bx + (int) (bw * p), oy + 6, ok ? 0xFF55E05A : accent);
                g.drawString(font, prog, px, oy, ok ? 0xFF55E05A : 0xFFAAAAAA, false);
                oy += 11;
            }
            y += h + 3;
        }
        int hidden = d.questsHidden;
        if (hidden > 0) {
            g.fill(x, y, x + tw, y + 18, 0x80101010);
            String t = hidden + (hidden > 1 ? " quêtes cachées : à toi de les trouver..." : " quête cachée : à toi de la trouver...");
            Txt.center(g, font, "§o" + t, x + tw / 2, y + 5, tw - 8, 0xFF777777);
            y += 21;
        }
        return y + 6;
    }

    private static final ResourceLocation[][] RANK_ICONS = new ResourceLocation[6][3];
    /** Couleur d'accent de chaque rang (Bronze ... Elite), reprise des icones. */
    private static final int[] RANK_COLORS = {0xFFD68C50, 0xFFD2DAE6, 0xFFEEBE3C, 0xFFAAECE6, 0xFF64BEFF, 0xFFE63248};

    /** Icone rank_<rang>_<division>.png ; au-dela de 6 rangs ou 3 divisions, la derniere. */
    static ResourceLocation rankIcon(int tier, int division) {
        int t = Math.max(0, Math.min(RANK_ICONS.length - 1, tier));
        int dv = Math.max(0, Math.min(RANK_ICONS[0].length - 1, division));
        if (RANK_ICONS[t][dv] == null) {
            RANK_ICONS[t][dv] = new ResourceLocation("fallenlegion", "textures/gui/ranks/rank_" + t + "_" + dv + ".png");
        }
        return RANK_ICONS[t][dv];
    }

    static int rankColor(int tier) {
        return RANK_COLORS[Math.max(0, Math.min(RANK_COLORS.length - 1, tier))];
    }

    static void drawRankIcon(GuiGraphics g, int tier, int division, int x, int y, int size) {
        g.blit(rankIcon(tier, division), x, y, size, size, 0, 0, 64, 64, 64, 64);
    }

    /** Cartes du podium : or, argent, cuivre. {fond haut, fond bas, liseré clair, bandeau haut, bandeau bas}. */
    private static final int[][] PODIUM_COLORS = {
        {0xFFF2C94C, 0xFF8A6508, 0xFFFFE89A, 0xF0C79A1E, 0xF0624604},
        {0xFFDCE0E8, 0xFF6E747E, 0xFFFFFFFF, 0xF0A4AAB4, 0xF0434850},
        {0xFFD08850, 0xFF6E3A18, 0xFFF0B080, 0xF0A85E2C, 0xF04A2410},
    };

    private void renderRanked(GuiGraphics g, S2CStats d, int mouseX, int mouseY) {
        int cx = width / 2;
        int pw = Math.min(width - 16, 380);
        int px = cx - pw / 2;

        // Ma ligne
        String mine = d.tier.toUpperCase(Locale.ROOT) + "  " + d.points + " RP"
                + (d.nextAt >= 0 ? " / " + d.nextAt : "") + "  |  "
                + (d.rank > 0 ? "Rang #" + d.rank : "Non classe") + "  |  " + d.rankedMatches + " parties  |  K/D "
                + kd(d.rankedKills, d.rankedDeaths);
        int mineMax = width - 30;
        int mw = Math.min(font.width(mine), mineMax) + 14;
        g.fill(cx - mw / 2 - 3, 28, cx + mw / 2 + 3, 42, 0xC0101010);
        int myColor = rankColor(d.tierIndex);
        g.fill(cx - mw / 2 - 3, 28, cx - mw / 2 - 1, 42, myColor);
        if (d.nextAt > d.curAt) {
            // Progression vers le palier suivant, sous la ligne.
            float prog = Math.max(0F, Math.min(1F, (float) (d.points - d.curAt) / (d.nextAt - d.curAt)));
            g.fill(cx - mw / 2 - 3, 41, cx - mw / 2 - 3 + (int) ((mw + 6) * prog), 42, myColor);
        }
        drawRankIcon(g, d.tierIndex, d.division, cx - mw / 2, 29, 12);
        if (!d.season.isEmpty() || !d.badges.isEmpty()) {
            StringBuilder sb = new StringBuilder(d.season);
            int from = Math.max(0, d.badges.size() - 3);
            for (int i = d.badges.size() - 1; i >= from; i--) {
                sb.append(sb.length() > 0 ? "  |  " : "").append("[").append(d.badges.get(i)).append("]");
            }
            Txt.center(g, font, sb.toString(), cx, height - 23, width - 16, 0xFFBBBBBB);
        }
        Txt.draw(g, font, mine, cx - mw / 2 + 14, 31, mineMax, myColor, false);

        for (S2CStats.TopRow t : d.top) {
            SkinCache.request(t.uuid(), t.name(), t.skinValue(), t.skinSignature());
        }

        // Podium : 2e a gauche, 1er au centre (plus haut), 3e a droite.
        int[] button = rankedButton();
        int podiumTop = 46;
        // Le podium prend toute la hauteur que la liste 4-10 n'utilise pas.
        int listRows = Math.max(0, d.top.size() - 3);
        int listNeeded = ((listRows + (width >= 360 ? 1 : 0)) / (width >= 360 ? 2 : 1)) * 13;
        int podiumH = Math.max(84, Math.min(160, button[1] - 4 - 6 - listNeeded - podiumTop));
        int cw = Math.min(118, (pw - 16) / 3);
        int[] order = {1, 0, 2};
        for (int slot = 0; slot < 3; slot++) {
            int place = order[slot];
            int x = cx - (3 * cw + 16) / 2 + slot * (cw + 8);
            int y = podiumTop + (place == 0 ? 0 : 10);
            int h = podiumH - (place == 0 ? 0 : 10);
            renderPodiumCard(g, d, place, x, y, cw, h);
        }

        // 4e a 10e : skin a gauche, rang, points. Deux colonnes si la hauteur manque.
        int listTop = podiumTop + podiumH + 6;
        int listBottom = button[1] - 4;
        int rowH = 13;
        int rows = Math.max(0, d.top.size() - 3);
        int perCol = Math.max(1, (listBottom - listTop) / rowH);
        int cols = rows > perCol && width >= 360 ? 2 : 1;
        int colW = cols == 2 ? (pw - 8) / 2 : pw;
        for (int i = 0; i < rows; i++) {
            int col = i / perCol;
            if (col >= cols) {
                break;
            }
            S2CStats.TopRow t = d.top.get(i + 3);
            int rx = px + col * (colW + 8);
            int ry = listTop + (i % perCol) * rowH;
            g.fill(rx, ry, rx + colW, ry + rowH - 1, (i % 2 == 0) ? 0xA0181818 : 0xA0222222);
            g.fill(rx, ry, rx + 2, ry + rowH - 1, rankColor(t.tierIndex()));
            g.drawString(font, "#" + (i + 4), rx + 3, ry + 2, 0xFFAAAAAA, false);
            net.minecraft.client.gui.components.PlayerFaceRenderer.draw(g, SkinCache.skin(t.uuid()), rx + 24, ry + 1, 10);
            String right = t.points() + " RP";
            int rw = font.width(right);
            drawRankIcon(g, t.tierIndex(), t.division(), rx + colW - rw - 18, ry + 1, 10);
            Txt.draw(g, font, t.name(), rx + 38, ry + 2, colW - rw - 60, 0xFFFFFFFF, false);
            g.drawString(font, right, rx + colW - rw - 4, ry + 2, rankColor(t.tierIndex()), false);
        }
        if (d.top.isEmpty()) {
            g.drawCenteredString(font, "Personne n'est encore classe.", cx, listTop, 0xFFAAAAAA);
        }

        boolean hover = mouseX >= button[0] && mouseX < button[0] + button[2] && mouseY >= button[1] && mouseY < button[1] + button[3];
        ClientHooks.drawButton(g, font, button, "JOUER EN RANKED", ACCENT, hover);
    }

    private static final int BAND_H = 30;

    private void renderPodiumCard(GuiGraphics g, S2CStats d, int place, int x, int y, int w, int h) {
        int[] c = PODIUM_COLORS[place];
        boolean filled = place < d.top.size();
        if (!filled) {
            g.fill(x, y, x + w, y + h, 0x80202020);
            g.drawCenteredString(font, "#" + (place + 1), x + w / 2, y + h / 2 - 4, 0xFF555555);
            return;
        }
        S2CStats.TopRow t = d.top.get(place);
        // 1. Fond metal de la carte.
        g.fillGradient(x, y, x + w, y + h, c[0], c[1]);

        // 2. Le joueur, dessine AVANT le bandeau : ses jambes passent derriere le texte.
        ItemStack weapon = place < d.podium.size() ? d.podium.get(place) : ItemStack.EMPTY;
        PodiumPlayer fake = PodiumPlayer.get(t.uuid(), t.name(), weapon);
        if (fake != null) {
            // Tete a ~12 px du haut, pieds sous le bas de la carte (coupes par le cadre).
            int feetY = y + h + 8;
            int scale = Math.max(14, (int) ((feetY - (y + 12)) / 1.95F));
            float turn = place == 1 ? -18F : (place == 2 ? 18F : 0F);
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, x + w / 2, feetY, scale, turn, -6F, fake);
            g.disableScissor();
        }

        // 3. Tout le reste au premier plan (z au-dessus du modele 3D).
        g.pose().pushPose();
        g.pose().translate(0F, 0F, 400F);
        int by = y + h - BAND_H;
        g.fillGradient(x + 1, by, x + w - 1, y + h - 1, c[3], c[4]);
        g.fill(x + 1, by, x + w - 1, by + 1, c[2]);
        g.fill(x + 1, by + 1, x + w - 1, by + 2, 0x60000000);
        // Cadre
        g.fill(x, y, x + w, y + 1, c[2]);
        g.fill(x, y + h - 1, x + w, y + h, c[1]);
        g.fill(x, y, x + 1, y + h, c[2]);
        g.fill(x + w - 1, y, x + w, y + h, c[1]);
        // Pastille de place
        String num = "#" + (place + 1);
        g.fill(x + 1, y + 1, x + font.width(num) + 7, y + 12, c[4]);
        g.drawString(font, num, x + 4, y + 3, c[2], false);
        // Texte du bandeau : icone de rang, pseudo, puis points + rang.
        drawRankIcon(g, t.tierIndex(), t.division(), x + 3, by + 5, 20);
        int tx = x + 26;
        int tw = w - 29;
        Txt.draw(g, font, t.name(), tx, by + 5, tw, 0xFFFFFFFF, true);
        String pts = t.points() + " RP ";
        g.drawString(font, pts, tx, by + 17, c[2], true);
        Txt.draw(g, font, t.tier(), tx + font.width(pts), by + 17, tw - font.width(pts), rankColor(t.tierIndex()), true);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            int t = tabAt(width, mx, my);
            if (t == TAB_PASS || t == TAB_SURVIE || t == TAB_PARCOURS) {
                open(t);
                return true;
            }
            if (t >= 0) {
                tab = t;
                scroll = 0;
                chScroll = 0;
                return true;
            }
            if (tab == TAB_CHALLENGES) {
                int[] th = chThumb();
                if (th != null && mx >= th[0] - 2 && mx < th[0] + th[2] + 2 && my >= chTop() && my < chBottom()) {
                    if (my < th[1] || my >= th[1] + th[3]) {
                        // Clic sur le rail : le pouce saute sous la souris.
                        int view = chBottom() - chTop();
                        chScroll = (int) ((my - chTop() - th[3] / 2.0) / (view - th[3]) * chMaxScroll());
                        chScroll = Math.max(0, Math.min(chScroll, chMaxScroll()));
                    }
                    chDrag = true;
                    chDragY = my;
                    chDragStart = chScroll;
                    return true;
                }
            }
            if (tab == TAB_RANKED) {
                int[] b = rankedButton();
                if (mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3]) {
                    FlNetwork.sendToServer(new C2SJoinRanked());
                    ClientStats.clear();
                    if (minecraft != null) {
                        minecraft.setScreen(null);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (tab == TAB_WEAPONS) {
            scroll -= (int) Math.signum(delta);
            return true;
        }
        if (tab == TAB_CHALLENGES) {
            chScroll = Math.max(0, Math.min(chMaxScroll(), chScroll - (int) (delta * 29)));
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        int[] th = chThumb();
        if (chDrag && th != null) {
            int view = chBottom() - chTop();
            chScroll = chDragStart + (int) ((my - chDragY) / Math.max(1, view - th[3]) * chMaxScroll());
            chScroll = Math.max(0, Math.min(chScroll, chMaxScroll()));
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        chDrag = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (tab == TAB_CHALLENGES && (key == 264 || key == 265 || key == 266 || key == 267)) {
            int step = key == 264 ? 29 : key == 265 ? -29 : key == 267 ? chBottom() - chTop() : -(chBottom() - chTop());
            chScroll = Math.max(0, Math.min(chMaxScroll(), chScroll + step));
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(new LoadoutSelectionScreen());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
