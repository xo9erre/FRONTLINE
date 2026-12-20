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
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

/** Vote des bots en debut de partie : panneau en haut de l'ecran, vote avec deux touches (reglables dans Controles). */
@OnlyIn(Dist.CLIENT)
public final class BotVoteHud {
    private BotVoteHud() {
    }

    private static final String CATEGORY = "Fallen Legion";
    public static final KeyMapping YES = new KeyMapping("Bots : voter oui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F6, CATEGORY);
    public static final KeyMapping NO = new KeyMapping("Bots : voter non", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F7, CATEGORY);
    private static final int W = 190;
    private static final int RESULT_TICKS = 60;

    private static S2CBotVote state;
    /** Ticks depuis le dernier paquet : le panneau disparait si le serveur ne donne plus de nouvelles. */
    private static int age;

    public static void onKeys(RegisterKeyMappingsEvent e) {
        e.register(YES);
        e.register(NO);
    }

    public static void receive(S2CBotVote v) {
        state = v;
        age = 0;
    }

    private static boolean open() {
        return state != null && state.result == 0;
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
        draw(e.getGuiGraphics(), mc.font, e.getWindow().getGuiScaledWidth() / 2 - W / 2, 34, e.getPartialTick());
    }

    private static void draw(GuiGraphics g, Font font, int x, int y, float pt) {
        S2CBotVote v = state;
        float t = age + pt;
        float k = v.result == 0 ? 1f : Mth.clamp((RESULT_TICKS - t) / 15f, 0, 1);
        int a = Math.max(4, (int) (k * 255));
        int h = v.result == 0 ? 40 : 18;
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
        String yk = YES.getTranslatedKeyMessage().getString();
        String nk = NO.getTranslatedKeyMessage().getString();
        int half = (W - 18) / 2;
        box(g, font, x + 6, y + 20, half, "[" + yk + "] OUI · " + v.yes, 0x6BCB3F, v.mine == 1, a);
        box(g, font, x + 12 + half, y + 20, half, "[" + nk + "] NON · " + v.no, 0xFF5555, v.mine == 0, a);
    }

    private static void box(GuiGraphics g, Font font, int x, int y, int w, String label, int color, boolean picked, int a) {
        g.fill(x, y, x + w, y + 14, ((picked ? Math.min(a, 0x90) : Math.min(a, 0x40)) << 24) | color);
        if (picked) {
            g.fill(x, y + 13, x + w, y + 14, (a << 24) | color);
        }
        Txt.center(g, font, label, x + w / 2, y + 3, w - 4, (a << 24) | (picked ? 0xFFFFFF : color));
    }
}
