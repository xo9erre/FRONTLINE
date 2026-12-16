package fr.fallenlegion.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Annonces du mod a l'ecran (au lieu du chat) : cartes empilees, position reglable dans le menu HUD. */
@OnlyIn(Dist.CLIENT)
public final class NoticeHud {
    private NoticeHud() {
    }

    public static final int WIDTH = 230;
    public static final int PREVIEW_H = 60;
    private static final int MAX = 5;

    private static final class Entry {
        final Component text;
        final int color;
        int age;

        Entry(Component text, int color) {
            this.text = text;
            this.color = color & 0xFFFFFF;
        }
    }

    private static final Deque<Entry> ENTRIES = new ArrayDeque<>();

    public static void add(Component text, int color) {
        if (!ClientSettings.get().notices) {
            // Annonces coupees par le joueur : retour au chat.
            Minecraft.getInstance().gui.getChat().addMessage(text);
            return;
        }
        ENTRIES.addFirst(new Entry(text, color));
        while (ENTRIES.size() > MAX) {
            ENTRIES.removeLast();
        }
    }

    private static int life() {
        return Math.max(2, ClientSettings.get().noticeSeconds) * 20;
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
        int life = life();
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            if (++it.next().age > life) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || ENTRIES.isEmpty()) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        int sw = e.getWindow().getGuiScaledWidth();
        int sh = e.getWindow().getGuiScaledHeight();
        int[] at = ClientSettings.place("notices", WIDTH, PREVIEW_H, sw, sh);
        render(g, mc.font, at[0], at[1], e.getPartialTick());
    }

    static void render(GuiGraphics g, Font font, int x, int y, float pt) {
        int life = life();
        for (Entry en : ENTRIES) {
            float t = en.age + pt;
            float k = Math.min(Mth.clamp(t / 5f, 0, 1), Mth.clamp((life - t) / 12f, 0, 1));
            int alpha = Math.max(4, (int) (k * 255));
            List<FormattedCharSequence> lines = font.split(en.text, WIDTH - 14);
            int h = lines.size() * 10 + 6;
            int slide = (int) ((1 - Mth.clamp(t / 5f, 0, 1)) * -12);
            g.fill(x, y + slide, x + WIDTH, y + slide + h, (Math.min(alpha, 0xC8) << 24) | 0x0C0F12);
            g.fill(x, y + slide, x + 2, y + slide + h, (alpha << 24) | en.color);
            for (int i = 0; i < lines.size(); i++) {
                g.drawString(font, lines.get(i), x + 8, y + slide + 4 + i * 10, (alpha << 24) | 0xFFFFFF, false);
            }
            y += h + 3;
        }
    }
}
