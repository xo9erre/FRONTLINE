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
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
    private static final int PANEL_W = 214;
    private static final int BTN_W = 170;
    private static final int BTN_H = 18;
    private static final int BTN_GAP = 4;
    private static final int LOGO_W = 170;
    private static final int LOGO_H = LOGO_W * 241 / 1181;
    static final ResourceLocation LOGO = new ResourceLocation("fallenlegion", "textures/gui/logo.png");
    static final ResourceLocation BTN_NORMAL = new ResourceLocation("fallenlegion", "textures/gui/button_normal.png");
    static final ResourceLocation BTN_HOVER = new ResourceLocation("fallenlegion", "textures/gui/button_hover.png");
    private int btnH = BTN_H;

    /** Haut de la colonne de boutons : centree si la place le permet, sous le titre sinon. */
    private int buttonsTop() {
        int count = rows();
        int total = count * (BTN_H + BTN_GAP) + 12;
        return Mth.clamp(height / 2 - total / 2 + 24, LOGO_H + 30, 84 + Math.max(0, height / 2 - 180));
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
        int w = BTN_W;
        Minecraft mc = Minecraft.getInstance();
        // Hauteur des boutons adaptee a l'ecran (echelle d'interface 3 ou 4 : ecran de 270 a 360 de haut).
        int count = rows();
        int top = buttonsTop();
        btnH = Mth.clamp((height - top - 8 - 12) / count - BTN_GAP, 12, BTN_H);
        int y = top;

        int half = (w - BTN_GAP) / 2;
        int x2 = x + half + BTN_GAP;
        y = add(x, y, w, "REPRENDRE", ACCENT, () -> mc.setScreen(null));
        y += 6;
        int n = ClientCrates.total();
        pair(x, x2, y, half, "LOADOUT", 0xFFE8ECF0, () -> mc.setScreen(new LoadoutSelectionScreen()),
                n > 0 ? "CAISSES (" + n + ")" : "CAISSES", n > 0 ? 0xFF55FF55 : 0xFFE8ECF0, () -> mc.setScreen(new CratesScreen()));
        y += btnH + BTN_GAP;
        if (CalendarScreen.eventActive()) {
            boolean gift = CalendarScreen.available();
            y = add(x, y, w, gift ? "ÉVÉNEMENT (1)" : "ÉVÉNEMENT", gift ? 0xFF55FF55 : 0xFFFFC94A,
                    () -> mc.setScreen(new EventScreen(this)));
        }
        pair(x, x2, y, half, "PASSE", 0xFFBEF232, () -> mc.setScreen(new PassScreen(this)),
                "DÉFIS", 0xFFE8ECF0, () -> openStats(StatsScreen.TAB_CHALLENGES));
        y += btnH + BTN_GAP;
        pair(x, x2, y, half, "STATS", 0xFFE8ECF0, () -> openStats(StatsScreen.TAB_WEAPONS),
                "SÉRIES", 0xFFE8ECF0, () -> mc.setScreen(new StreakScreen(this)));
        y += btnH + BTN_GAP;
        pair(x, x2, y, half, "CLAN", 0xFF8FD14F, () -> mc.setScreen(new ClanScreen(this)),
                "PARRAINAGE", 0xFFE8ECF0, () -> mc.setScreen(new ReferralScreen(this)));
        y += btnH + BTN_GAP;
        pair(x, x2, y, half, "HUD", 0xFFE8ECF0, () -> mc.setScreen(new HudEditorScreen(this)),
                "OPTIONS", 0xFFE8ECF0, () -> mc.setScreen(new OptionsScreen(this, mc.options)));
        y += btnH + BTN_GAP;
        y += 6;
        if (inMatch()) {
            pair(x, x2, y, half, "QUITTER", DANGER, () -> {
                PacketHandler.sendToServer(new C2SRequestLeavePacket());
                mc.setScreen(null);
            }, "DÉCONNEXION", DANGER, this::disconnect);
        } else {
            add(x, y, w, "DÉCONNEXION", DANGER, this::disconnect);
        }
    }

    /** Nombre de lignes de boutons (les boutons secondaires vont par deux). */
    private static int rows() {
        return 7 + (CalendarScreen.eventActive() ? 1 : 0);
    }

    private void pair(int x, int x2, int y, int w, String l1, int c1, Runnable a1, String l2, int c2, Runnable a2) {
        addRenderableWidget(new FlButton(x, y, w, btnH, l1, c1, b -> a1.run()));
        addRenderableWidget(new FlButton(x2, y, w, btnH, l2, c2, b -> a2.run()));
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
        // Meme mise en page que le menu principal : fond, ombre a gauche, logo, boutons.
        boolean opaque = PauseAnims.opaque();
        if (!opaque) {
            g.fillGradient(0, 0, width, height, 0x70000000, 0xA0000000);
        }
        PauseAnims.render(g, width, height, PANEL_W);
        if (!opaque) {
            leftShade(g, width, height);
        }

        int ty = buttonsTop() - LOGO_H - 22;
        RenderSystem.enableBlend();
        g.blit(LOGO, 22, ty, LOGO_W, LOGO_H, 0, 0, 1181, 241, 1181, 241);
        String sub = inMatch() ? "EN PARTIE" : "LOBBY";
        g.drawString(font, Component.literal(sub).withStyle(ChatFormatting.BOLD), 22, ty + LOGO_H + 6, 0xFF8C968F, false);

        super.render(g, mouseX, mouseY, partial);
    }

    /** Ombre gauche du menu principal (noir vers transparent sur 42 % de la largeur). */
    static void leftShade(GuiGraphics g, int w, int h) {
        int span = Math.max(1, (int) (w * 0.42f));
        for (int x = 0; x < span; x += 2) {
            float a = (float) Math.pow(1 - x / (float) span, 1.4) * 225f;
            g.fill(x, 0, x + 2, h, ((int) a << 24) | 0x080A0C);
        }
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
            boolean hot = isHoveredOrFocused() && active;
            int x = getX();
            int y = getY();
            RenderSystem.enableBlend();
            g.blit(hot ? BTN_HOVER : BTN_NORMAL, x, y, width, height, 0, 0, 800, 88, 800, 88);
            Component label = getMessage().copy().withStyle(ChatFormatting.BOLD);
            var font = Minecraft.getInstance().font;
            int color = hot ? 0xFF000000 : (accent == 0xFFE8ECF0 || accent == 0xFFFFAA00 ? 0xFFFFFFFF : accent);
            int lw = font.width(label);
            int max = width - 6;
            if (lw <= max) {
                g.drawString(font, label, x + (width - lw) / 2, y + (height - 8) / 2 + 1, color, false);
            } else {
                // Libelle trop long pour un demi-bouton : reduit pour tenir dans le cadre.
                float k = max / (float) lw;
                g.pose().pushPose();
                g.pose().translate(x + width / 2f, y + height / 2f + 0.5f, 0);
                g.pose().scale(k, k, 1f);
                g.drawString(font, label, -lw / 2, -4, color, false);
                g.pose().popPose();
            }
        }
    }
}
