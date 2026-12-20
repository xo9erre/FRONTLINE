package fr.fallenlegion.client;

import com.mojang.blaze3d.platform.InputConstants;
import fr.fallenlegion.net.S2CBotVote;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Vote des bots en debut de partie : panneau en haut de l'ecran. Le joueur est souvent dans un menu (choix de classe) :
 * les cases OUI / NON se cliquent par-dessus n'importe quel ecran ; en jeu, deux touches (reglables dans Controles).
 */
@OnlyIn(Dist.CLIENT)
public final class BotVoteHud {
    private BotVoteHud() {
    }

    private static final String CATEGORY = "Fallen Legion";
    public static final KeyMapping YES = new KeyMapping("Bots : voter oui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F6, CATEGORY);
    public static final KeyMapping NO = new KeyMapping("Bots : voter non", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F7, CATEGORY);
    private static final int W = 200;
    private static final int TOP = 34;
    private static final int BOX_Y = 20;
    private static final int BOX_H = 16;
    private static final int RESULT_TICKS = 60;

    private static S2CBotVote state;
    /** Ticks depuis le dernier paquet : le panneau disparait si le serveur ne donne plus de nouvelles. */
    private static int age;

    public static void onKeys(RegisterKeyMappingsEvent e) {
        e.register(YES);
        e.register(NO);
    }

    public static void receive(S2CBotVote v) {
        boolean fresh = state == null || state.result != 0;
        state = v;
        age = 0;
        Minecraft mc = Minecraft.getInstance();
        // Debut du vote, joueur en jeu : on ouvre le menu du vote pour lui rendre la souris.
        // S'il est deja dans un menu (choix de classe), les cases se cliquent par-dessus.
        if (fresh && v.result == 0 && v.mine < 0 && mc.screen == null) {
            mc.setScreen(new BotVoteScreen());
        }
    }

    private static boolean open() {
        return state != null && state.result == 0;
    }

    static boolean isOpen() {
        return open();
    }

    static boolean voted() {
        return state == null || state.mine >= 0 || state.result != 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (state == null || mc.player == null) {
            state = null;
            return;
        }
        age++;
        if ((state.result != 0 && age > RESULT_TICKS) || age > 60) {
            state = null;
            return;
        }
        boolean yes = YES.consumeClick();
        boolean no = NO.consumeClick();
        if (open() && mc.screen == null && (yes || no)) {
            mc.player.connection.sendCommand(yes ? "bots oui" : "bots non");
        }
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (state == null || mc.options.hideGui || mc.player == null) {
            return;
        }
        if (mc.screen != null) {
            return; // dessine par-dessus l'ecran ouvert (onScreen)
        }
        draw(e.getGuiGraphics(), mc.font, e.getWindow().getGuiScaledWidth() / 2 - W / 2, TOP, e.getPartialTick(), -1, -1, false);
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Render.Post e) {
        if (state == null) {
            return;
        }
        var sc = e.getScreen();
        draw(e.getGuiGraphics(), Minecraft.getInstance().font, sc.width / 2 - W / 2, TOP, e.getPartialTick(), e.getMouseX(), e.getMouseY(), true);
    }

    /** Case cliquee : 1 oui, 0 non, -1 aucune. */
    private static int hit(int screenW, double mx, double my) {
        int x = screenW / 2 - W / 2;
        int half = (W - 18) / 2;
        if (my < TOP + BOX_Y || my >= TOP + BOX_Y + BOX_H) {
            return -1;
        }
        if (mx >= x + 6 && mx < x + 6 + half) {
            return 1;
        }
        if (mx >= x + 12 + half && mx < x + 12 + 2 * half) {
            return 0;
        }
        return -1;
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        if (!open() || e.getButton() != 0 || mc.player == null) {
            return;
        }
        int h = hit(e.getScreen().width, e.getMouseX(), e.getMouseY());
        if (h >= 0) {
            mc.player.connection.sendCommand(h == 1 ? "bots oui" : "bots non");
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            e.setCanceled(true);
        }
    }

    private static void draw(GuiGraphics g, Font font, int x, int y, float pt, int mx, int my, boolean mouse) {
        S2CBotVote v = state;
        float t = age + pt;
        float k = v.result == 0 ? 1f : Mth.clamp((RESULT_TICKS - t) / 15f, 0, 1);
        int a = Math.max(4, (int) (k * 255));
        int h = v.result == 0 ? BOX_Y + BOX_H + 6 : 18;
        g.fill(x, y, x + W, y + h, (Math.min(a, 0xC8) << 24) | 0x0C0F12);
        g.fill(x, y, x + W, y + 2, (a << 24) | 0x3FC8E8);
        if (v.result != 0) {
            boolean on = v.result == 1;
            Txt.center(g, font, (on ? "BOTS ACTIVÉS" : "PAS DE BOTS") + "  (" + v.yes + " oui, " + v.no + " non)", x + W / 2, y + 6, W - 8,
                    (a << 24) | (on ? 0x6BCB3F : 0xAAAAAA));
            return;
        }
        g.drawString(font, "BOTS POUR CETTE PARTIE ?", x + 6, y + 6, (a << 24) | 0xFFFFFF, false);
        Txt.right(g, font, v.seconds + " s", x + W - 6, y + 6, 30, (a << 24) | 0x3FC8E8, false);
        // Avec la souris : cases a cliquer ; en jeu : touches indiquees.
        String yk = mouse ? "" : "[" + YES.getTranslatedKeyMessage().getString() + "] ";
        String nk = mouse ? "" : "[" + NO.getTranslatedKeyMessage().getString() + "] ";
        int half = (W - 18) / 2;
        int hov = mouse ? hit(x * 2 + W, mx, my) : -1;
        box(g, font, x + 6, y + BOX_Y, half, yk + "OUI · " + v.yes, 0x6BCB3F, v.mine == 1, hov == 1, a);
        box(g, font, x + 12 + half, y + BOX_Y, half, nk + "NON · " + v.no, 0xFF5555, v.mine == 0, hov == 0, a);
    }

    private static void box(GuiGraphics g, Font font, int x, int y, int w, String label, int color, boolean picked, boolean hover, int a) {
        int fill = picked ? 0x90 : hover ? 0x70 : 0x40;
        g.fill(x, y, x + w, y + BOX_H, (Math.min(a, fill) << 24) | color);
        if (picked || hover) {
            g.fill(x, y + BOX_H - 1, x + w, y + BOX_H, (a << 24) | color);
        }
        Txt.center(g, font, label, x + w / 2, y + 4, w - 4, (a << 24) | (picked || hover ? 0xFFFFFF : color));
    }
}
