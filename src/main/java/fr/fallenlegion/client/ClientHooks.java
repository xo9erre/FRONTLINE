package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import com.codmatchmaking.client.gui.LoadoutSelectionScreen;
import com.codmatchmaking.client.gui.MapVoteScreen;
import fr.fallenlegion.FlMode;
import fr.fallenlegion.net.C2SRequestStats;
import fr.fallenlegion.net.FlNetwork;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Ajouts cote client, sans modifier codmatchmaking :
 *  - boutons RANKED, CLAN et STATS ARMES a droite du menu principal (LoadoutSelectionScreen, vue lobby),
 *    CAISSES a gauche ;
 *  - titre "VOTE : MODE DE JEU" sur l'ecran de vote quand on vote pour un mode.
 * Le menu de codmatchmaking dessine ses boutons a la main : on fait pareil (dessin + clic par evenement).
 */
@OnlyIn(Dist.CLIENT)
public final class ClientHooks {
    private ClientHooks() {
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.register(ClientHooks.class);
        MinecraftForge.EVENT_BUS.register(UnlockPanel.class);
        MinecraftForge.EVENT_BUS.register(StreakHud.class);
        MinecraftForge.EVENT_BUS.register(MedalHud.class);
        MinecraftForge.EVENT_BUS.register(FlPauseScreen.class);
        MinecraftForge.EVENT_BUS.register(NoticeHud.class);
        MinecraftForge.EVENT_BUS.register(CameraLock.class);
        MinecraftForge.EVENT_BUS.register(InvisibleRender.class);
        MinecraftForge.EVENT_BUS.register(PlayScreen.class);
        MinecraftForge.EVENT_BUS.register(DeathRecapHud.class);
        MinecraftForge.EVENT_BUS.register(RadarFx.class);
        MinecraftForge.EVENT_BUS.register(EventHud.class);
        MinecraftForge.EVENT_BUS.register(BotVoteHud.class);
        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus().addListener(BotVoteHud::onKeys);
    }

    /** {x, y, w, h} des boutons RANKED, STATS ARMES (a droite du menu) et CAISSES (a gauche). */
    private static int[][] buttons(Screen s) {
        int w = s.width;
        int h = s.height;
        int cx = w / 2;
        int playY = h / 2 - 72;
        int weaponsY = playY + 76;
        int space = w - (cx + 108) - 4;
        if (space >= 90) {
            int bw = Math.min(140, space);
            // CAISSES a gauche, de la hauteur de PLAY jusqu'a WEAPONS (bouton haut et visible).
            // CLAN entre RANKED et STATS ARMES.
            return new int[][]{{cx + 108, playY, bw, 30}, {cx + 108, weaponsY, bw, 30}, {cx - 108 - bw, playY, bw, weaponsY + 30 - playY},
                    {cx + 108, playY + 38, bw, 30}};
        }
        // Ecran etroit : dans la barre du haut, CAISSES a gauche, RANKED, CLAN et STATS ARMES a droite.
        return new int[][]{{w - 84, 3, 80, 16}, {w - 84, 39, 80, 16}, {4, 3, 80, 16}, {w - 84, 21, 80, 16}};
    }

    private static boolean inside(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private static boolean isLobbyMenu(Screen s) {
        return s instanceof LoadoutSelectionScreen && !ClientGameDataCache.getInstance().isInGame();
    }

    /**
     * Fond anime commun : l'animation choisie dans le menu HUD (celle du menu Echap) passe aussi derriere
     * nos menus (caisses, stats, parrainage, series, trims...) et ceux de codmatchmaking (loadouts, catalogue, vote).
     * L'editeur de HUD garde un fond transparent (il faut voir le HUD) ; le menu Echap dessine deja la sienne.
     */
    @SubscribeEvent
    public static void onBackground(ScreenEvent.BackgroundRendered event) {
        if (!animatedBackground(event.getScreen())) {
            return;
        }
        Screen s = event.getScreen();
        try {
            PauseAnims.render(event.getGuiGraphics(), s.width, s.height, 0);
        } catch (Throwable t) {
            // un fond ne doit jamais casser un menu
        }
    }

    static boolean animatedBackground(Screen s) {
        if (s == null || s instanceof HudEditorScreen || s instanceof FlPauseScreen) {
            return false;
        }
        String n = s.getClass().getName();
        return n.startsWith("fr.fallenlegion.") || n.startsWith("com.codmatchmaking.client.gui.");
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        Screen s = event.getScreen();
        GuiGraphics g = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        if (isLobbyMenu(s)) {
            int[][] b = buttons(s);
            drawButton(g, font, b[0], "RANKED", 0xFFFFAA00, inside(b[0], event.getMouseX(), event.getMouseY()));
            drawButton(g, font, b[3], "CLAN", 0xFF8FD14F, inside(b[3], event.getMouseX(), event.getMouseY()));
            drawButton(g, font, b[1], "STATS ARMES", 0xFF55FFFF, inside(b[1], event.getMouseX(), event.getMouseY()));
            int n = ClientCrates.total();
            int[] cb = b[2];
            boolean hov = inside(cb, event.getMouseX(), event.getMouseY());
            int accent = n > 0 ? 0xFF55FF55 : 0xFFBBBBBB;
            if (cb[3] >= 60) {
                // Grand bouton a gauche : coffre x2, CAISSES, puis le stock.
                drawButton(g, font, cb, "", accent, hov);
                g.pose().pushPose();
                g.pose().translate(cb[0] + cb[2] / 2F - 16, cb[1] + cb[3] / 2F - 30, 0);
                g.pose().scale(2F, 2F, 1F);
                g.renderItem(new ItemStack(Items.CHEST), 0, 0);
                g.pose().popPose();
                Txt.center(g, font, "CAISSES", cb[0] + cb[2] / 2, cb[1] + cb[3] / 2 + 8, cb[2] - 6, hov ? 0xFFFFFFFF : accent);
                Txt.center(g, font, n > 0 ? n + " a ouvrir" : "aucune", cb[0] + cb[2] / 2, cb[1] + cb[3] / 2 + 20, cb[2] - 6,
                        n > 0 ? 0xFFFFAA00 : 0xFF777777);
            } else {
                drawButton(g, font, cb, n > 0 ? "CAISSES (" + n + ")" : "CAISSES", accent, hov);
            }
        } else if (s instanceof MapVoteScreen) {
            List<String> names = ClientGameDataCache.getInstance().getVoteMapNames();
            if (!names.isEmpty() && names.get(0).startsWith(FlMode.VOTE_PREFIX)) {
                g.fill(0, 0, s.width, 14, 0xFF161616);
                g.drawCenteredString(font, "VOTE : MODE DE JEU", s.width / 2, 4, 0xFFFFAA00);
            }
        }
    }

    public static void drawButton(GuiGraphics g, Font font, int[] r, String label, int accent, boolean hover) {
        int x = r[0];
        int y = r[1];
        int w = r[2];
        int h = r[3];
        g.fill(x, y, x + w, y + h, hover ? 0xE0303030 : 0xE0181818);
        int border = hover ? accent : (accent & 0x00FFFFFF) | 0x80000000;
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);
        Txt.center(g, font, label, x + w / 2, y + (h - 8) / 2, w - 6, hover ? 0xFFFFFFFF : accent);
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen s = event.getScreen();
        if (event.getButton() != 0 || !isLobbyMenu(s)) {
            return;
        }
        int[][] b = buttons(s);
        if (inside(b[2], event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            Minecraft.getInstance().setScreen(new CratesScreen());
            return;
        }
        if (inside(b[3], event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            Minecraft.getInstance().setScreen(new ClanScreen(Minecraft.getInstance().screen));
            return;
        }
        int tab = -1;
        if (inside(b[0], event.getMouseX(), event.getMouseY())) {
            tab = StatsScreen.TAB_RANKED;
        } else if (inside(b[1], event.getMouseX(), event.getMouseY())) {
            tab = StatsScreen.TAB_WEAPONS;
        }
        if (tab >= 0) {
            event.setCanceled(true);
            FlNetwork.sendToServer(new C2SRequestStats());
            Minecraft.getInstance().setScreen(new StatsScreen(tab));
        }
    }
}
