package fr.fallenlegion.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Medailles empilees sous le viseur : "DOUBLE KILL  +50", glissent puis s'effacent. */
@OnlyIn(Dist.CLIENT)
public final class MedalHud {
    private MedalHud() {
    }

    private static final int LIFE = 55;
    private static final int MAX = 4;
    public static final int BOX_W = 160;
    public static final int BOX_H = 56;

    private static final class Entry {
        final String name;
        final int xp;
        final int color;
        int age;

        Entry(String name, int xp, int color) {
            this.name = name;
            this.xp = xp;
            this.color = color & 0xFFFFFF;
        }
    }

    private static final Deque<Entry> ENTRIES = new ArrayDeque<>();

    public static void add(String name, int xp, int color) {
        ENTRIES.addFirst(new Entry(name, xp, color));
        while (ENTRIES.size() > MAX) {
            ENTRIES.removeLast();
        }
        Minecraft mc = Minecraft.getInstance();
        if (ClientSettings.get().medalSound) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.6F, 0.35F));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        if (Minecraft.getInstance().player == null) {
            ENTRIES.clear();
            return;
        }
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            if (++it.next().age > LIFE) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || ENTRIES.isEmpty() || !ClientSettings.get().medals) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        Font font = mc.font;
        int sw = e.getWindow().getGuiScaledWidth();
        int sh = e.getWindow().getGuiScaledHeight();
        int[] at = ClientSettings.place("medals", BOX_W, BOX_H, sw, sh);
        int cx = at[0] + BOX_W / 2;
        int y = at[1];
        float pt = e.getPartialTick();
        for (Entry en : ENTRIES) {
            float t = en.age + pt;
            float in = Mth.clamp(t / 4f, 0, 1);
            float out = Mth.clamp((LIFE - t) / 10f, 0, 1);
            float k = Math.min(in, out);
            int alpha = Math.max(4, (int) (k * 255));
            String xp = en.xp > 0 ? "+" + en.xp : "";
            int nw = font.width(en.name);
            int total = nw + (xp.isEmpty() ? 0 : 6 + font.width(xp));
            int x = cx - total / 2 + (int) ((1 - in) * 18);
            int bg = (Math.min(alpha, 0x90) << 24) | 0x0C0F12;
            g.fill(x - 6, y - 2, x + total + 6, y + 10, bg);
            g.fill(x - 6, y - 2, x - 4, y + 10, (alpha << 24) | en.color);
            g.drawString(font, en.name, x, y, (alpha << 24) | en.color, true);
            if (!xp.isEmpty()) {
                g.drawString(font, xp, x + nw + 6, y, (alpha << 24) | 0xE8ECF0, true);
            }
            y += 14;
        }
    }
}
