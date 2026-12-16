package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Suivi de serie en bas a droite, au-dessus du widget d'arme de ModernHUD (meme style : cases
 * carrees, barre segmentee, coins clairs), et bandeau au centre quand une recompense tombe.
 */
@OnlyIn(Dist.CLIENT)
public final class StreakHud {
    private StreakHud() {
    }

    private static final int[] AT = {3, 5, 8};
    private static final String[] NAMES = {"SPRINT", "RADAR", "HÉLICO DE COMBAT"};
    private static final int READY = 0xFFA6F58C;
    private static final int ACCENT = 0xFFFF6A3D;
    private static final int FRAME = 0xFFE8ECF0;
    private static final int BG = 0x90101418;
    private static final int SLOT = 25;
    private static final int GAP = 2;
    private static final int BANNER_TICKS = 70;

    private static int streak;
    private static int banner = -1;
    private static int bannerAge;
    private static ItemStack[] icons;

    public static void update(int n, int earned) {
        streak = n;
        if (earned >= 0) {
            banner = earned;
            bannerAge = 0;
        }
    }

    private static ItemStack[] icons() {
        if (icons == null) {
            Item heli = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "ah_6"));
            if (heli == null || heli == Items.AIR) {
                heli = Items.FIREWORK_ROCKET;
            }
            icons = new ItemStack[]{new ItemStack(Items.SUGAR), new ItemStack(Items.ENDER_EYE), new ItemStack(heli)};
        }
        return icons;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END && banner >= 0 && ++bannerAge > BANNER_TICKS) {
            banner = -1;
        }
        if (e.phase == TickEvent.Phase.END && Minecraft.getInstance().player == null) {
            streak = 0;
        }
    }

    private static boolean inGame() {
        try {
            return ClientGameDataCache.getInstance().isInGame();
        } catch (Throwable t) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || !inGame()) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        Font font = mc.font;
        int sw = e.getWindow().getGuiScaledWidth();
        int sh = e.getWindow().getGuiScaledHeight();

        // Cases
        int w = AT.length * SLOT + (AT.length - 1) * GAP;
        int x0 = sw - 8 - w;
        int y0 = sh - 120 - SLOT;
        ItemStack[] ic = icons();
        int next = -1;
        for (int i = 0; i < AT.length; i++) {
            int x = x0 + i * (SLOT + GAP);
            boolean got = streak >= AT[i];
            if (!got && next < 0) {
                next = i;
            }
            g.fill(x, y0, x + SLOT, y0 + SLOT, got ? 0x5032A040 : BG);
            if (got) {
                outline(g, x, y0, SLOT, SLOT, READY);
            } else if (i == next) {
                corners(g, x, y0, SLOT, SLOT, ACCENT);
            } else {
                corners(g, x, y0, SLOT, SLOT, 0x80E8ECF0);
            }
            g.pose().pushPose();
            g.renderItem(ic[i], x + 4, y0 + 4);
            g.pose().popPose();
            String n = String.valueOf(AT[i]);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, n, x + SLOT - 2 - font.width(n), y0 + SLOT - 9, got ? READY : 0xFFFFFFFF, true);
            g.pose().popPose();
        }

        // Barre segmentee : un segment par kill restant avant la prochaine recompense.
        int by = y0 - 7;
        if (next >= 0) {
            int from = next == 0 ? 0 : AT[next - 1];
            int segs = AT[next] - from;
            int done = Mth.clamp(streak - from, 0, segs);
            int sg = 2;
            int segW = (w - (segs - 1) * sg) / segs;
            for (int i = 0; i < segs; i++) {
                int sx = x0 + i * (segW + sg);
                g.fill(sx, by, sx + segW, by + 3, i < done ? 0xFFFFFFFF : 0x50FFFFFF);
            }
        } else {
            g.fill(x0, by, x0 + w, by + 3, READY);
        }
        String label = "SÉRIE " + streak;
        g.drawString(font, label, x0 + w - font.width(label), by - 10, 0xFFE8ECF0, true);

        // Bandeau de recompense
        if (banner >= 0) {
            float t = bannerAge + e.getPartialTick();
            float k = Math.min(Mth.clamp(t / 6f, 0, 1), Mth.clamp((BANNER_TICKS - t) / 8f, 0, 1));
            int alpha = Math.max(4, (int) (k * 255));
            String title = NAMES[banner];
            String sub = AT[banner] + " KILLS D'AFFILÉE";
            g.pose().pushPose();
            float scale = 1.6f;
            int tw = (int) (font.width(title) * scale);
            int bw = Math.max(tw, font.width(sub)) + 30;
            int bx = sw / 2 - bw / 2;
            int byy = sh / 4 - 16;
            g.fill(bx, byy, bx + bw, byy + 34, (Math.min(alpha, 0xC0) << 24) | 0x101418);
            g.fill(bx, byy, bx + bw, byy + 2, (alpha << 24) | (ACCENT & 0xFFFFFF));
            g.pose().translate(sw / 2f - tw / 2f, byy + 6, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, title, 0, 0, (alpha << 24) | 0xFFFFFF, false);
            g.pose().popPose();
            g.drawString(font, sub, sw / 2 - font.width(sub) / 2, byy + 22, (alpha << 24) | 0xA0A0A0, false);
        }
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private static void corners(GuiGraphics g, int x, int y, int w, int h, int c) {
        int l = 4;
        g.fill(x, y, x + l, y + 1, c);
        g.fill(x, y, x + 1, y + l, c);
        g.fill(x + w - l, y, x + w, y + 1, c);
        g.fill(x + w - 1, y, x + w, y + l, c);
        g.fill(x, y + h - 1, x + l, y + h, c);
        g.fill(x, y + h - l, x + 1, y + h, c);
        g.fill(x + w - l, y + h - 1, x + w, y + h, c);
        g.fill(x + w - 1, y + h - l, x + w, y + h, c);
    }
}
