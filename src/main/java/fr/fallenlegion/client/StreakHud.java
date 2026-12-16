package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import fr.fallenlegion.net.S2CStreak;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private static final int READY = 0xFFA6F58C;
    private static final int ACCENT = 0xFFFF6A3D;
    private static final int PASSIVE = 0xFF6EC6FF;
    private static final int BG = 0x90101418;
    private static final int SLOT = 25;
    private static final int GAP = 2;
    private static final int BANNER_TICKS = 70;
    /** Place au-dessus des cases (barres + libelle). */
    public static final int TOP = 24;
    public static final int PREVIEW_W = 3 * 25 + 2 * 2;

    private static int active;
    private static int support;
    private static List<S2CStreak.Slot> slots = List.of();
    private static final Map<String, ItemStack> ICONS = new HashMap<>();
    private static S2CStreak.Slot banner;
    private static int bannerAge;

    public static void update(S2CStreak msg) {
        active = msg.active;
        support = msg.support;
        slots = msg.slots;
        if (msg.earned >= 0 && msg.earned < slots.size()) {
            banner = slots.get(msg.earned);
            bannerAge = 0;
        }
    }

    /** "ns:objet" ou "ns:objet{NBT}" (potions a effet...). */
    static ItemStack icon(String spec) {
        return ICONS.computeIfAbsent(spec, k -> {
            int brace = k.indexOf('{');
            String id = brace < 0 ? k : k.substring(0, brace);
            Item it = ResourceLocation.isValidResourceLocation(id) ? ForgeRegistries.ITEMS.getValue(new ResourceLocation(id)) : null;
            ItemStack st = new ItemStack(it == null || it == Items.AIR ? Items.FIREWORK_ROCKET : it);
            if (brace >= 0 && it != null && it != Items.AIR) {
                try {
                    st.setTag(net.minecraft.nbt.TagParser.parseTag(k.substring(brace)));
                } catch (Exception ignored) {
                    // NBT invalide : objet nu
                }
            }
            return st;
        });
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END && banner != null && ++bannerAge > BANNER_TICKS) {
            banner = null;
        }
        if (e.phase == TickEvent.Phase.END && Minecraft.getInstance().player == null) {
            active = 0;
            support = 0;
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
        if (mc.options.hideGui || mc.player == null || !inGame() || slots.isEmpty() || !ClientSettings.get().streakHud) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        Font font = mc.font;
        int sw = e.getWindow().getGuiScaledWidth();
        int sh = e.getWindow().getGuiScaledHeight();

        // Cases : une par serie equipee, coins bleus pour les passives.
        int n = slots.size();
        int w = n * SLOT + (n - 1) * GAP;
        int[] at = ClientSettings.place("streaks", w, SLOT + TOP, sw, sh);
        int x0 = at[0];
        int y0 = at[1] + TOP;
        S2CStreak.Slot nextActive = null;
        S2CStreak.Slot nextPassive = null;
        for (int i = 0; i < n; i++) {
            S2CStreak.Slot sl = slots.get(i);
            int x = x0 + i * (SLOT + GAP);
            int count = sl.passive() ? support : active;
            boolean got = count >= sl.cost();
            int color = sl.passive() ? PASSIVE : ACCENT;
            if (!got) {
                if (sl.passive() && (nextPassive == null || sl.cost() < nextPassive.cost())) {
                    nextPassive = sl;
                } else if (!sl.passive() && (nextActive == null || sl.cost() < nextActive.cost())) {
                    nextActive = sl;
                }
            }
            g.fill(x, y0, x + SLOT, y0 + SLOT, got ? 0x5032A040 : BG);
            if (got) {
                outline(g, x, y0, SLOT, SLOT, READY);
            } else {
                corners(g, x, y0, SLOT, SLOT, color);
            }
            g.renderItem(icon(sl.icon()), x + 4, y0 + 4);
            String c = String.valueOf(sl.cost());
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, c, x + SLOT - 2 - font.width(c), y0 + SLOT - 9, got ? READY : (sl.passive() ? PASSIVE : 0xFFFFFFFF), true);
            g.pose().popPose();
        }

        // Barres : prochaine active (blanche) et prochaine passive (bleue).
        int by = y0 - 6;
        if (nextPassive != null) {
            bar(g, x0, by, w, support, nextPassive.cost(), PASSIVE);
            by -= 5;
        }
        if (nextActive != null) {
            bar(g, x0, by, w, active, nextActive.cost(), 0xFFFFFFFF);
            by -= 5;
        }
        boolean anyPassive = slots.stream().anyMatch(S2CStreak.Slot::passive);
        String label = "SÉRIE " + active + (anyPassive ? "  ·  SOUTIEN " + support : "");
        g.drawString(font, label, x0 + w - font.width(label), by - 9, 0xFFE8ECF0, true);

        if (banner != null) {
            float t = bannerAge + e.getPartialTick();
            float k = Math.min(Mth.clamp(t / 6f, 0, 1), Mth.clamp((BANNER_TICKS - t) / 8f, 0, 1));
            int alpha = Math.max(4, (int) (k * 255));
            String title = banner.name();
            String sub = banner.passive() ? banner.cost() + " KILLS (SOUTIEN)" : banner.cost() + " KILLS D'AFFILÉE";
            int col = banner.passive() ? PASSIVE : ACCENT;
            g.pose().pushPose();
            float scale = 1.6f;
            int tw = (int) (font.width(title) * scale);
            int bw = Math.max(tw, font.width(sub)) + 30;
            int bx = sw / 2 - bw / 2;
            int byy = sh / 4 - 16;
            g.fill(bx, byy, bx + bw, byy + 34, (Math.min(alpha, 0xC0) << 24) | 0x101418);
            g.fill(bx, byy, bx + bw, byy + 2, (alpha << 24) | (col & 0xFFFFFF));
            g.pose().translate(sw / 2f - tw / 2f, byy + 6, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, title, 0, 0, (alpha << 24) | 0xFFFFFF, false);
            g.pose().popPose();
            g.drawString(font, sub, sw / 2 - font.width(sub) / 2, byy + 22, (alpha << 24) | 0xA0A0A0, false);
        }
    }

    /** Barre segmentee : un segment par kill jusqu'a la prochaine serie. */
    private static void bar(GuiGraphics g, int x0, int y, int w, int count, int cost, int color) {
        int segs = Math.max(1, Math.min(cost, 14));
        int done = Mth.clamp(count * segs / Math.max(1, cost), 0, segs);
        int sg = 2;
        int segW = Math.max(1, (w - (segs - 1) * sg) / segs);
        for (int i = 0; i < segs; i++) {
            int sx = x0 + i * (segW + sg);
            g.fill(sx, y, sx + segW, y + 3, i < done ? color : (color & 0x00FFFFFF) | 0x50000000);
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
