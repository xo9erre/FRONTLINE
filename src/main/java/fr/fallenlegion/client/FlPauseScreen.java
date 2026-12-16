package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import com.codmatchmaking.client.gui.LoadoutSelectionScreen;
import com.codmatchmaking.network.PacketHandler;
import com.codmatchmaking.network.client.C2SRequestLeavePacket;
import fr.fallenlegion.net.C2SRequestStats;
import fr.fallenlegion.net.FlNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/**
 * Menu Echap de Fallen Legion : remplace le menu pause vanilla (progres, stats, LAN, retours, signalement
 * disparaissent). Panneau a gauche, le jeu reste visible a droite.
 */
@OnlyIn(Dist.CLIENT)
public class FlPauseScreen extends Screen {
    private static final int ACCENT = 0xFFFFAA00;
    private static final int DANGER = 0xFFFF5555;
    private static final int PANEL_W = 200;
    private static final int BTN_H = 20;
    private static final int BTN_GAP = 4;
    private int btnH = BTN_H;

    /** Haut de la colonne de boutons : centree si la place le permet, sous le titre sinon. */
    private int buttonsTop() {
        int count = inMatch() ? 12 : 11;
        int total = count * (BTN_H + BTN_GAP) + 12;
        return Mth.clamp(height / 2 - total / 2 + 20, 66, 84 + Math.max(0, height / 2 - 180));
    }

    public FlPauseScreen() {
        super(Component.literal("Menu"));
    }

    /** Remplace le menu pause vanilla (Echap) ; F3+Echap (pause sans menu) reste tel quel. */
    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening e) {
        Screen s = e.getNewScreen();
        if (s != null && s.getClass() == PauseScreen.class && showsMenu((PauseScreen) s)) {
            e.setNewScreen(new FlPauseScreen());
        }
    }

    private static boolean showsMenu(PauseScreen s) {
        try {
            Boolean v = ObfuscationReflectionHelper.getPrivateValue(PauseScreen.class, s, "f_96306_");
            return v == null || v;
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean inMatch() {
        try {
            return ClientGameDataCache.getInstance().isInGame();
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void init() {
        int x = 22;
        int w = PANEL_W - 44;
        Minecraft mc = Minecraft.getInstance();
        // Hauteur des boutons adaptee a l'ecran (echelle d'interface 3 ou 4 : ecran de 270 a 360 de haut).
        int count = inMatch() ? 12 : 11;
        int top = buttonsTop();
        btnH = Mth.clamp((height - top - 8 - 12) / count - BTN_GAP, 12, BTN_H);
        int y = top;

        y = add(x, y, w, "REPRENDRE", ACCENT, () -> mc.setScreen(null));
        y += 6;
        y = add(x, y, w, "LOADOUT", 0xFFE8ECF0, () -> mc.setScreen(new LoadoutSelectionScreen()));
        int n = ClientCrates.total();
        y = add(x, y, w, n > 0 ? "CAISSES (" + n + ")" : "CAISSES", n > 0 ? 0xFF55FF55 : 0xFFE8ECF0, () -> mc.setScreen(new CratesScreen()));
        y = add(x, y, w, "SÉRIES", 0xFFE8ECF0, () -> mc.setScreen(new StreakScreen(this)));
        y = add(x, y, w, "STATS", 0xFFE8ECF0, () -> openStats(StatsScreen.TAB_WEAPONS));
        y = add(x, y, w, "DÉFIS", 0xFFE8ECF0, () -> openStats(StatsScreen.TAB_CHALLENGES));
        y = add(x, y, w, "PARRAINAGE", 0xFFE8ECF0, () -> mc.setScreen(new ReferralScreen(this)));
        y = add(x, y, w, "HUD ET RÉGLAGES", 0xFFE8ECF0, () -> mc.setScreen(new HudEditorScreen(this)));
        y = add(x, y, w, "OPTIONS", 0xFFE8ECF0, () -> mc.setScreen(new OptionsScreen(this, mc.options)));
        y += 6;
        if (inMatch()) {
            y = add(x, y, w, "LEAVE GAME", DANGER, () -> {
                PacketHandler.sendToServer(new C2SRequestLeavePacket());
                mc.setScreen(null);
            });
        }
        add(x, y, w, "DÉCONNEXION", DANGER, this::disconnect);
    }

    private int add(int x, int y, int w, String label, int accent, Runnable action) {
        addRenderableWidget(new FlButton(x, y, w, btnH, label, accent, b -> action.run()));
        return y + btnH + BTN_GAP;
    }

    private static void openStats(int tab) {
        FlNetwork.sendToServer(new C2SRequestStats());
        Minecraft.getInstance().setScreen(new StatsScreen(tab));
    }

    /** Meme sortie que le bouton vanilla : sauvegarde en solo, retour a la liste des serveurs en multi. */
    private void disconnect() {
        Minecraft mc = Minecraft.getInstance();
        boolean local = mc.isLocalServer();
        if (mc.level != null) {
            mc.level.disconnect();
        }
        if (local) {
            mc.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            mc.clearLevel();
        }
        TitleScreen title = new TitleScreen();
        mc.setScreen(local ? title : new JoinMultiplayerScreen(title));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // Voile leger sur le jeu, panneau opaque a gauche.
        g.fillGradient(0, 0, width, height, 0x60000000, 0x90000000);
        // Animation plein ecran derriere le panneau, puis on vide la profondeur pour que le panneau passe devant.
        PauseAnims.render(g, width, height, PANEL_W);
        g.fill(0, 0, PANEL_W, height, 0xD80C0F12);
        g.fill(PANEL_W, 0, PANEL_W + 1, height, 0x80FFAA00);
        g.fill(0, 0, PANEL_W, 3, ACCENT);

        int ty = buttonsTop() - 56;
        g.pose().pushPose();
        g.pose().translate(22, ty, 0);
        g.pose().scale(2F, 2F, 1F);
        g.drawString(font, "FALLEN", 0, 0, 0xFFFFFFFF, true);
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(22, ty + 18, 0);
        g.pose().scale(2F, 2F, 1F);
        g.drawString(font, "LEGION", 0, 0, ACCENT, true);
        g.pose().popPose();
        String sub = inMatch() ? "EN PARTIE" : "LOBBY";
        g.drawString(font, sub, 22, ty + 38, 0xFF888888, false);

        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /** Bouton au style du mod (fond sombre, liseré de couleur). */
    static final class FlButton extends Button {
        private final int accent;

        FlButton(int x, int y, int w, int h, String label, int accent, OnPress press) {
            super(x, y, w, h, Component.literal(label), press, DEFAULT_NARRATION);
            this.accent = accent;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hot = isHoveredOrFocused();
            int x = getX();
            int y = getY();
            g.fill(x, y, x + width, y + height, hot ? 0xE0303030 : 0xC0181818);
            g.fill(x, y, x + 2, y + height, hot ? accent : (accent & 0x00FFFFFF) | 0x80000000);
            if (hot) {
                g.fill(x, y + height - 1, x + width, y + height, accent);
            }
            g.drawString(Minecraft.getInstance().font, getMessage(), x + 10, y + (height - 8) / 2, hot ? 0xFFFFFFFF : accent, false);
        }
    }
}
