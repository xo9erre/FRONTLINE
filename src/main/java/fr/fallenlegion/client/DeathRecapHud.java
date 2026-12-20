package fr.fallenlegion.client;

import fr.fallenlegion.net.S2CDeathRecap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Carte "TUÉ PAR" affichee quelques secondes apres une mort en partie (et sur l'ecran de mort). */
@OnlyIn(Dist.CLIENT)
public final class DeathRecapHud {
    private DeathRecapHud() {
    }

    private static final int LIFE = 110;
    private static final int W = 200;
    private static S2CDeathRecap recap;
    private static int age;

    public static void show(S2CDeathRecap r) {
        recap = r;
        age = 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || recap == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            recap = null;
            return;
        }
        // Le compte a rebours ne demarre qu'une fois revenu en jeu : sur l'ecran de mort, la carte reste.
        if (mc.player.isAlive() && ++age > LIFE) {
            recap = null;
        }
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (recap == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        int sw = e.getWindow().getGuiScaledWidth();
        int sh = e.getWindow().getGuiScaledHeight();
        draw(e.getGuiGraphics(), mc.font, sw / 2 - W / 2, sh - 110, e.getPartialTick());
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Render.Post e) {
        if (recap == null || !(e.getScreen() instanceof net.minecraft.client.gui.screens.DeathScreen)) {
            return;
        }
        Screen0.draw(e);
    }

    private static final class Screen0 {
        static void draw(ScreenEvent.Render.Post e) {
            var s = e.getScreen();
            DeathRecapHud.draw(e.getGuiGraphics(), Minecraft.getInstance().font, s.width / 2 - W / 2, s.height - 64, 0);
        }
    }

    static void draw(GuiGraphics g, Font font, int x, int y, float pt) {
        S2CDeathRecap r = recap;
        float t = age + pt;
        float k = Math.min(Mth.clamp(t / 5f, 0, 1), Mth.clamp((LIFE - t) / 15f, 0, 1));
        int a = Math.max(4, (int) (k * 255));
        boolean killer = !r.killer.isEmpty();
        int h = killer ? 44 : 24;
        g.fill(x, y, x + W, y + h, (Math.min(a, 0xD0) << 24) | 0x0C0F12);
        g.fill(x, y, x + W, y + 2, (a << 24) | 0xFF4A4A);
        if (!killer) {
            Txt.center(g, font, "MORT · " + r.cause, x + W / 2, y + 9, W - 10, (a << 24) | 0xFFFFFF);
            return;
        }
        g.drawString(font, "TUÉ PAR", x + 6, y + 7, (a << 24) | 0xFF6A6A, false);
        Txt.draw(g, font, r.killer, x + 6 + font.width("TUÉ PAR "), y + 7, W - 70 - font.width("TUÉ PAR "), (a << 24) | 0xFFFFFF, false);
        Txt.right(g, font, r.distance + " m", x + W - 6, y + 7, 60, (a << 24) | 0xC8C8C8, false);
        net.minecraft.network.chat.Component weapon = null;
        if (r.weapon.startsWith("@")) {
            try {
                weapon = net.minecraft.network.chat.Component.Serializer.fromJson(r.weapon.substring(1));
            } catch (Exception ignored) {
            }
        }
        if (weapon == null) {
            weapon = net.minecraft.network.chat.Component.literal(r.weapon.startsWith("@") ? "?" : r.weapon);
        }
        Txt.draw(g, font, weapon, x + 6, y + 19, W - 12, (a << 24) | 0xE8B04A, false);
        float frac = r.maxHealth <= 0 ? 0 : Mth.clamp(r.health / r.maxHealth, 0, 1);
        int bx = x + 6;
        int by = y + 33;
        int bw = W - 60;
        g.fill(bx, by, bx + bw, by + 5, (Math.min(a, 0x90) << 24) | 0x303030);
        int col = frac > 0.6f ? 0x55DD55 : frac > 0.3f ? 0xFFAA00 : 0xFF4444;
        g.fill(bx, by, bx + (int) (bw * frac), by + 5, (a << 24) | col);
        Txt.right(g, font, String.format("%.1f ❤", r.health / 2f), x + W - 6, y + 31, 50, (a << 24) | col, false);
    }
}
