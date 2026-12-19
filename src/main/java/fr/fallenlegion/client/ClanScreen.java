package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SClan;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CClan;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu CLAN. Sans clan : onglets REJOINDRE (invitations recues, creation) et CLASSEMENT.
 * Avec clan : OBJECTIFS (3 objectifs communs de la semaine, contribution), MEMBRES (chef : passer chef / exclure), GESTION (inviter, message au clan, quitter, dissoudre), CLASSEMENT.
 * Le serveur verifie tout ; l'ecran envoie l'action et affiche l'etat renvoye.
 */
@OnlyIn(Dist.CLIENT)
public class ClanScreen extends Screen {
    private static final int ACCENT = 0xFF8FD14F;
    private static final int RED = 0xFFE5484D;
    private static final int W = 320;
    private static final int ROW_H = 18;
    private static final int TOP = 54;

    private static S2CClan state;
    private final Screen parent;
    private int tab;
    private int scroll;
    /** Action en attente de confirmation (2e clic) : "kick:pseudo", "disband", "leave". */
    private String confirm = "";
    private long confirmAt;
    private EditBox tagBox;
    private EditBox nameBox;
    private EditBox inviteBox;
    private EditBox chatBox;
    private final String[] kept = {"", "", "", ""};

    public ClanScreen(Screen parent) {
        super(Component.literal("Clan"));
        this.parent = parent;
        FlNetwork.sendToServer(new C2SClan("open", "", ""));
    }

    public static void receive(S2CClan msg) {
        Minecraft mc = Minecraft.getInstance();
        boolean switched = state != null && state.inClan() != msg.inClan();
        state = msg;
        if (mc.screen instanceof ClanScreen s) {
            if (switched) {
                s.tab = 0;
                s.scroll = 0;
            }
            s.rebuildWidgets();
        } else if (msg.open) {
            mc.setScreen(new ClanScreen(null));
        }
    }

    private int left() {
        return width / 2 - W / 2;
    }

    private List<String> tabs() {
        return state != null && state.inClan() ? List.of("MEMBRES", "OBJECTIFS", "GESTION", "CLASSEMENT") : List.of("REJOINDRE", "CLASSEMENT");
    }

    private boolean armed(String key) {
        return confirm.equals(key) && System.currentTimeMillis() - confirmAt < 4000;
    }

    /** Premier clic arme, second clic (dans les 4 s) confirme. */
    private boolean confirmed(String key) {
        if (armed(key)) {
            confirm = "";
            return true;
        }
        confirm = key;
        confirmAt = System.currentTimeMillis();
        rebuildWidgets();
        return false;
    }

    private void send(String action, String a, String b) {
        FlNetwork.sendToServer(new C2SClan(action, a, b));
    }

    private void keep() {
        EditBox[] boxes = {tagBox, nameBox, inviteBox, chatBox};
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null) {
                kept[i] = boxes[i].getValue();
            }
        }
    }

    private EditBox box(int x, int y, int w, int max, String hint, int idx) {
        EditBox b = new EditBox(font, x, y, w, 18, Component.literal(hint));
        b.setMaxLength(max);
        b.setHint(Component.literal(hint).withStyle(s -> s.withColor(0x666666)));
        b.setValue(kept[idx]);
        addRenderableWidget(b);
        return b;
    }

    @Override
    protected void init() {
        keep();
        tagBox = nameBox = inviteBox = chatBox = null;
        addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 50, height - 24, 100, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        if (state == null) {
            return;
        }
        List<String> tabs = tabs();
        tab = Math.min(tab, tabs.size() - 1);
        int tw = (W - (tabs.size() - 1) * 4) / tabs.size();
        for (int i = 0; i < tabs.size(); i++) {
            int idx = i;
            addRenderableWidget(new FlPauseScreen.FlButton(left() + i * (tw + 4), 28, tw, 18, tabs.get(i),
                    i == tab ? ACCENT : 0xFF8A8A8A, b -> {
                        tab = idx;
                        scroll = 0;
                        confirm = "";
                        rebuildWidgets();
                    }));
        }
        String name = tabs.get(tab);
        int x = left();
        switch (name) {
            case "REJOINDRE" -> initJoin(x);
            case "MEMBRES" -> initMembers(x);
            case "GESTION" -> initManage(x);
            default -> {
            }
        }
    }

    private void initJoin(int x) {
        int y = TOP + 14;
        for (S2CClan.Invite inv : state.invites) {
            if (y > height - 110) {
                break;
            }
            addRenderableWidget(new FlPauseScreen.FlButton(x + W - 140, y, 70, 16, "REJOINDRE", ACCENT, b -> send("accept", inv.tag(), "")));
            addRenderableWidget(new FlPauseScreen.FlButton(x + W - 66, y, 66, 16, "REFUSER", 0xFF8A8A8A, b -> send("decline", inv.tag(), "")));
            y += ROW_H;
        }
        int cy = createY();
        tagBox = box(x, cy, 50, 4, "TAG", 0);
        nameBox = box(x + 56, cy, W - 56 - 76, 24, "Nom du clan", 1);
        addRenderableWidget(new FlPauseScreen.FlButton(x + W - 70, cy, 70, 18, "CRÉER", ACCENT,
                b -> send("create", tagBox.getValue(), nameBox.getValue())));
    }

    private int createY() {
        int rows = Math.max(1, state.invites.size());
        return Math.min(TOP + 14 + rows * ROW_H + 26, height - 70);
    }

    private void initMembers(int x) {
        if (!state.leader) {
            return;
        }
        int y = TOP + 14;
        for (S2CClan.Member m : state.members) {
            if (!m.leader()) {
                String key = "kick:" + m.name();
                addRenderableWidget(new FlPauseScreen.FlButton(x + W - 140, y, 66, 16, "CHEF", 0xFFE8B04A, b -> send("lead", m.name(), "")));
                addRenderableWidget(new FlPauseScreen.FlButton(x + W - 70, y, 70, 16, armed(key) ? "CONFIRMER" : "EXCLURE", RED, b -> {
                    if (confirmed(key)) {
                        send("kick", m.name(), "");
                    }
                }));
            }
            y += ROW_H;
        }
    }

    private void initManage(int x) {
        int y = TOP + 14;
        if (state.leader) {
            inviteBox = box(x, y, W - 76, 16, "Pseudo du joueur", 2);
            addRenderableWidget(new FlPauseScreen.FlButton(x + W - 70, y, 70, 18, "INVITER", ACCENT, b -> {
                if (!inviteBox.getValue().isBlank()) {
                    send("invite", inviteBox.getValue().trim(), "");
                    inviteBox.setValue("");
                }
            }));
            // Joueurs en ligne sans clan : un clic remplit le champ.
            int cx = x;
            int cy = y + 22;
            for (String f : state.free) {
                int w = Math.min(90, font.width(f) + 10);
                if (cx + w > x + W) {
                    cx = x;
                    cy += 18;
                }
                if (cy > y + 22 + 18) {
                    break;
                }
                addRenderableWidget(new FlPauseScreen.FlButton(cx, cy, w, 15, f, 0xFFB8B8B8, b -> {
                    if (inviteBox != null) {
                        inviteBox.setValue(f);
                    }
                }));
                cx += w + 4;
            }
            y += 70;
        }
        y += 14;
        chatBox = box(x, y, W - 76, 200, "Message au clan", 3);
        addRenderableWidget(new FlPauseScreen.FlButton(x + W - 70, y, 70, 18, "ENVOYER", ACCENT, b -> sendChat()));
        y += 40;
        int bw = (W - 4) / 2;
        addRenderableWidget(new FlPauseScreen.FlButton(x, y, state.leader ? bw : W, 18, armed("leave") ? "CONFIRMER : QUITTER" : "QUITTER LE CLAN", RED, b -> {
            if (confirmed("leave")) {
                send("leave", "", "");
            }
        }));
        if (state.leader) {
            addRenderableWidget(new FlPauseScreen.FlButton(x + bw + 4, y, bw, 18, armed("disband") ? "CONFIRMER : DISSOUDRE" : "DISSOUDRE", RED, b -> {
                if (confirmed("disband")) {
                    send("disband", "", "");
                }
            }));
        }
    }

    private void sendChat() {
        if (chatBox != null && !chatBox.getValue().isBlank()) {
            send("chat", "", chatBox.getValue().trim());
            chatBox.setValue("");
            kept[3] = "";
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) {
            if (chatBox != null && chatBox.isFocused()) {
                sendChat();
                return true;
            }
            if (inviteBox != null && inviteBox.isFocused() && !inviteBox.getValue().isBlank()) {
                send("invite", inviteBox.getValue().trim(), "");
                inviteBox.setValue("");
                return true;
            }
            if ((tagBox != null && tagBox.isFocused()) || (nameBox != null && nameBox.isFocused())) {
                send("create", tagBox.getValue(), nameBox.getValue());
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scroll = Math.max(0, scroll - (int) (delta * ROW_H * 2));
        return true;
    }

    private void section(GuiGraphics g, String title, int y) {
        g.drawString(font, title, left(), y, ACCENT, false);
        g.fill(left(), y + 10, left() + W, y + 11, 0x408FD14F);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, ACCENT);
        if (state == null) {
            g.drawCenteredString(font, "CLAN", width / 2, 7, ACCENT);
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        String title = state.inClan() ? "[" + state.tag + "] " + state.name : "CLAN";
        Txt.center(g, font, title, width / 2, 7, width - 20, ACCENT);
        int x = left();
        switch (tabs().get(tab)) {
            case "REJOINDRE" -> renderJoin(g, x);
            case "MEMBRES" -> renderMembers(g, x);
            case "GESTION" -> renderManage(g, x);
            case "OBJECTIFS" -> renderObjectives(g, x);
            default -> renderTop(g, x);
        }
        if (!state.message.isEmpty()) {
            Txt.center(g, font, state.message, width / 2, height - 38, W, state.ok ? 0xFF55FF55 : 0xFFFF5555);
        }
        super.render(g, mx, my, partial);
    }

    private void renderJoin(GuiGraphics g, int x) {
        section(g, "INVITATIONS (" + state.invites.size() + ")", TOP);
        int y = TOP + 14;
        if (state.invites.isEmpty()) {
            Txt.draw(g, font, "Aucune invitation. Demande à un chef de clan de t'inviter.", x, y + 4, W, 0xFF777777, false);
        }
        for (S2CClan.Invite inv : state.invites) {
            if (y > height - 110) {
                break;
            }
            Txt.draw(g, font, "[" + inv.tag() + "] " + inv.name(), x, y + 1, W - 150, 0xFFFFFFFF, false);
            Txt.draw(g, font, "par " + inv.from(), x, y + 10, W - 150, 0xFF8A8A8A, false);
            y += ROW_H;
        }
        int cy = createY();
        section(g, "CRÉER UN CLAN (GRATUIT)", cy - 14);
        Txt.draw(g, font, "Tag de 2 à 4 lettres ou chiffres, affiché dans le Tab. " + state.max + " membres maximum.",
                x, cy + 22, W, 0xFF8A8A8A, false);
    }

    private void renderMembers(GuiGraphics g, int x) {
        section(g, "MEMBRES " + state.members.size() + "/" + state.max, TOP);
        String stats = "#" + state.rank + "  ·  " + state.wins + " V  ·  " + state.kills + " K";
        Txt.right(g, font, stats, x + W, TOP, W / 2, 0xFFE8B04A, false);
        int y = TOP + 14;
        int nameW = state.leader ? W - 150 : W - 70;
        for (S2CClan.Member m : state.members) {
            g.fill(x, y + 5, x + 5, y + 10, m.online() ? 0xFF55FF55 : 0xFF555555);
            Txt.draw(g, font, (m.leader() ? "★ " : "") + m.name(), x + 10, y + 4, nameW - 10, m.leader() ? 0xFFE8B04A : 0xFFFFFFFF, false);
            if (!state.leader || m.leader()) {
                Txt.right(g, font, m.leader() ? "chef" : (m.online() ? "en ligne" : "hors ligne"), x + W, y + 4, 66, 0xFF8A8A8A, false);
            }
            y += ROW_H;
        }
    }

    private void renderObjectives(GuiGraphics g, int x) {
        section(g, "OBJECTIFS DE LA SEMAINE", TOP);
        Txt.right(g, font, "fin dans " + state.reset, x + W, TOP, W / 2, 0xFF8A8A8A, false);
        int y = TOP + 16;
        int done = 0;
        for (S2CClan.Objective o : state.objectives) {
            boolean ok = o.progress() >= o.target();
            if (ok) {
                done++;
            }
            Txt.draw(g, font, (ok ? "✔ " : "") + o.target() + " " + o.label(), x, y, W - 80, ok ? ACCENT : 0xFFFFFFFF, false);
            Txt.right(g, font, o.progress() + " / " + o.target(), x + W, y, 80, ok ? ACCENT : 0xFFB8B8B8, false);
            g.fill(x, y + 11, x + W, y + 15, 0xFF2A2A2A);
            int fw = o.target() <= 0 ? 0 : (int) ((long) W * Math.min(o.progress(), o.target()) / o.target());
            g.fill(x, y + 11, x + fw, y + 15, ok ? ACCENT : 0xFFE8B04A);
            y += 24;
        }
        Txt.draw(g, font, "Chaque objectif : +" + state.objectiveXp + " XP pour chaque membre. Les "
                + state.objectives.size() + " : " + state.objectiveCase + " pour tous (" + done + "/" + state.objectives.size() + ").",
                x, y, W, 0xFF8A8A8A, false);
        Txt.draw(g, font, "Cibles selon la taille du clan. Remise à zéro chaque lundi.", x, y + 11, W, 0xFF777777, false);
        y += 30;
        section(g, "CONTRIBUTION", y);
        y += 14;
        List<S2CClan.Member> sorted = new ArrayList<>(state.members);
        sorted.sort((a, b) -> Integer.compare(b.points(), a.points()));
        for (S2CClan.Member m : sorted) {
            if (y > height - 50) {
                break;
            }
            Txt.draw(g, font, m.name(), x + 2, y, W - 70, m.online() ? 0xFFFFFFFF : 0xFF8A8A8A, false);
            Txt.right(g, font, m.points() + " pts", x + W - 2, y, 66, 0xFFE8B04A, false);
            y += 12;
        }
    }

    private void renderManage(GuiGraphics g, int x) {
        int y = TOP;
        if (state.leader) {
            section(g, "INVITER UN JOUEUR", y);
            if (state.free.isEmpty()) {
                Txt.draw(g, font, "Aucun joueur sans clan en ligne.", x, y + 38, W, 0xFF777777, false);
            }
            y += 84;
        } else {
            Txt.draw(g, font, "Seul le chef peut inviter, exclure ou dissoudre.", x, y, W, 0xFF8A8A8A, false);
            y += 14;
        }
        section(g, "MESSAGE AU CLAN", y);
        Txt.draw(g, font, "Raccourci dans le chat : /cc <message>", x, y + 36, W, 0xFF777777, false);
    }

    private void renderTop(GuiGraphics g, int x) {
        section(g, "CLASSEMENT DES CLANS (VICTOIRES)", TOP);
        int y = TOP + 14;
        if (state.top.isEmpty()) {
            Txt.draw(g, font, "Aucun clan pour l'instant. Crée le premier !", x, y + 4, W, 0xFF777777, false);
            return;
        }
        int bottom = height - 44;
        g.enableScissor(x, y, x + W, bottom);
        int maxScroll = Math.max(0, state.top.size() * 14 - (bottom - y));
        scroll = Math.min(scroll, maxScroll);
        int ry = y - scroll;
        for (int i = 0; i < state.top.size(); i++) {
            S2CClan.Top t = state.top.get(i);
            boolean mine = t.tag().equals(state.tag);
            if (mine) {
                g.fill(x, ry, x + W, ry + 13, 0x308FD14F);
            }
            String right = t.wins() + " V · " + t.kills() + " K · " + t.members() + "/" + state.max;
            int rw = Txt.width(font, right, 130);
            g.drawString(font, (i + 1) + ".", x + 2, ry + 3, 0xFFE8B04A, false);
            Txt.draw(g, font, "[" + t.tag() + "] " + t.name(), x + 22, ry + 3, W - 30 - rw, mine ? ACCENT : 0xFFFFFFFF, false);
            Txt.right(g, font, right, x + W - 2, ry + 3, 130, 0xFFB8B8B8, false);
            ry += 14;
        }
        g.disableScissor();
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
