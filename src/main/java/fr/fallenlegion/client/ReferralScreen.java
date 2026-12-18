package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SReferral;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CReferral;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Menu PARRAINAGE : ton code (bouton COPIER), saisie du code de ton parrain, tes filleuls et les recompenses.
 * Tout est verifie par le serveur ; l'ecran ne fait qu'afficher et envoyer le code saisi.
 */
@OnlyIn(Dist.CLIENT)
public class ReferralScreen extends Screen {
    private static final int ACCENT = 0xFF5FD6C4;
    private static final int W = 300;
    private static final int ROW_H = 14;

    private static S2CReferral state;
    private final Screen parent;
    private EditBox input;
    private String typed = "";
    private long copiedAt;
    private int scroll;
    private int listTop;

    public ReferralScreen(Screen parent) {
        super(Component.literal("Parrainage"));
        this.parent = parent;
        state = null;
        FlNetwork.sendToServer(new C2SReferral(""));
    }

    public static void receive(S2CReferral msg) {
        state = msg;
        if (Minecraft.getInstance().screen instanceof ReferralScreen s) {
            s.rebuildWidgets();
        }
    }

    private int left() {
        return width / 2 - W / 2;
    }

    @Override
    protected void init() {
        int x = left();
        if (input != null) {
            typed = input.getValue();
        }
        input = null;
        addRenderableWidget(new FlPauseScreen.FlButton(width / 2 - 50, height - 26, 100, 18, "RETOUR", 0xFFE8ECF0, b -> onClose()));
        if (state == null) {
            return;
        }
        addRenderableWidget(new FlPauseScreen.FlButton(x + W - 80, 44, 80, 18, "COPIER", ACCENT, b -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(state.code);
            copiedAt = System.currentTimeMillis();
        }));
        if (state.sponsorState < 0 && state.canEnter) {
            input = new EditBox(font, x, 104, W - 90, 18, Component.literal("Code"));
            input.setMaxLength(12);
            input.setHint(Component.literal("FL-XXXXXX").withStyle(s -> s.withColor(0x666666)));
            input.setValue(typed);
            addRenderableWidget(input);
            addRenderableWidget(new FlPauseScreen.FlButton(x + W - 80, 104, 80, 18, "VALIDER", ACCENT, b -> submit()));
        }
    }

    private void submit() {
        if (input == null || input.getValue().isBlank()) {
            return;
        }
        FlNetwork.sendToServer(new C2SReferral(input.getValue().trim()));
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (input != null && input.isFocused() && (key == 257 || key == 335)) {
            submit();
            return true;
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
        g.fill(left(), y + 10, left() + W, y + 11, 0x405FD6C4);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        g.fill(0, 0, width, 22, 0xF0121212);
        g.fill(0, 22, width, 23, ACCENT);
        g.drawCenteredString(font, "PARRAINAGE", width / 2, 7, ACCENT);
        if (state == null) {
            g.drawCenteredString(font, "Chargement...", width / 2, height / 2, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int x = left();

        section(g, "TON CODE", 30);
        g.fill(x, 44, x + W - 86, 62, 0xC0181818);
        g.pose().pushPose();
        g.pose().translate(x + 8, 46, 0);
        g.pose().scale(1.6F, 1.6F, 1F);
        g.drawString(font, state.code, 0, 0, 0xFFFFFFFF, false);
        g.pose().popPose();
        boolean copied = System.currentTimeMillis() - copiedAt < 2500;
        Txt.draw(g, font, copied ? "Copié dans le presse-papiers." : "Donne ce code à un nouveau joueur : il le saisit dans ce menu.",
                x, 66, W, copied ? 0xFF55FF55 : 0xFF9A9A9A, false);

        section(g, "TON PARRAIN", 84);
        if (state.sponsorState >= 0) {
            String st = state.sponsorState == 1 ? "validé" : state.sponsorState == 2 ? "non récompensé (même connexion)"
                    : "niveau " + state.level + " / " + state.target;
            int stW = Txt.width(font, st, W - 60);
            Txt.draw(g, font, state.sponsor, x, 100, W - stW - 8, 0xFFFFFFFF, false);
            Txt.right(g, font, st, x + W, 100, W - 60, state.sponsorState == 1 ? 0xFF55FF55 : 0xFFE8B04A, false);
            if (state.sponsorState == 0) {
                bar(g, x, 112, W, state.level, state.target);
            }
        } else if (!state.canEnter) {
            Txt.draw(g, font, state.hint.isEmpty() ? "Pas de parrain." : state.hint, x, 100, W, 0xFF9A9A9A, false);
        } else {
            Txt.draw(g, font, state.hint, x, 126, W, 0xFF9A9A9A, false);
        }
        if (!state.message.isEmpty()) {
            Txt.draw(g, font, state.message, x, 138, W, state.ok ? 0xFF55FF55 : 0xFFFF5555, false);
        }

        section(g, "RÉCOMPENSES", 152);
        int y = 166;
        for (String r : state.rewards) {
            Txt.draw(g, font, "· " + r, x, y, W, 0xFFD8D8D8, false);
            y += 11;
        }

        y += 6;
        section(g, "TES FILLEULS (" + state.rows.size() + ")", y);
        listTop = y + 14;
        int bottom = height - 32;
        int maxScroll = Math.max(0, state.rows.size() * ROW_H - (bottom - listTop));
        scroll = Math.min(scroll, maxScroll);
        if (state.rows.isEmpty()) {
            g.drawString(font, "Personne pour l'instant.", x, listTop, 0xFF777777, false);
        } else {
            g.enableScissor(x, listTop, x + W, bottom);
            int ry = listTop - scroll;
            for (S2CReferral.Row r : state.rows) {
                if (ry > listTop - ROW_H && ry < bottom) {
                    Txt.draw(g, font, r.name(), x, ry + 2, r.state() == 0 ? 124 : W - 50, 0xFFFFFFFF, false);
                    if (r.state() == 0) {
                        bar(g, x + 130, ry + 4, 110, r.level(), state.target);
                        String lv = Math.min(r.level(), state.target) + "/" + state.target;
                        g.drawString(font, lv, x + W - font.width(lv), ry + 2, 0xFFE8B04A, false);
                    } else {
                        String st = r.state() == 1 ? "validé" : "bloqué";
                        g.drawString(font, st, x + W - font.width(st), ry + 2, r.state() == 1 ? 0xFF55FF55 : 0xFFFF5555, false);
                    }
                }
                ry += ROW_H;
            }
            g.disableScissor();
        }
        super.render(g, mx, my, partial);
    }

    private static void bar(GuiGraphics g, int x, int y, int w, int v, int max) {
        g.fill(x, y, x + w, y + 4, 0xFF2A2A2A);
        int f = max <= 0 ? 0 : (int) (w * Math.min(1f, v / (float) max));
        g.fill(x, y, x + f, y + 4, ACCENT);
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
