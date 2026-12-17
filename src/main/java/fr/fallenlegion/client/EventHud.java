package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import fr.fallenlegion.net.S2CEvent;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Suivi des defis de Noel en partie (deplacable dans HUD ET REGLAGES, cle "event"). */
@OnlyIn(Dist.CLIENT)
public final class EventHud {
    private EventHud() {
    }

    public static final int W = 150;
    private static final int LINE = 15;
    private static final Map<String, Long> GAINED = new HashMap<>();
    private static long pointsAt;
    private static int pointsGain;

    public static int height(int lines) {
        return 14 + lines * LINE;
    }

    static void onUpdate(S2CEvent before, S2CEvent now) {
        long t = System.currentTimeMillis();
        if (before != null) {
            for (S2CEvent.Challenge c : now.challenges) {
                for (S2CEvent.Challenge o : before.challenges) {
                    if (o.text().equals(c.text()) && c.progress() > o.progress()) {
                        GAINED.put(c.text(), t);
                    }
                }
            }
            if (now.myPoints > before.myPoints) {
                pointsGain = (t - pointsAt < 1500 ? pointsGain : 0) + now.myPoints - before.myPoints;
                pointsAt = t;
            }
        }
    }

    private static boolean inGame() {
        try {
            return ClientGameDataCache.getInstance().isInGame();
        } catch (Throwable e) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        S2CEvent s = EventScreen.state();
        if (mc.options.hideGui || mc.player == null || mc.screen != null || !inGame() || s == null || !s.active
                || s.challenges.isEmpty() || !ClientSettings.get().eventHud) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        int h = height(s.challenges.size());
        int[] at = ClientSettings.place("event", W, h, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        draw(g, mc.font, at[0], at[1], s, System.currentTimeMillis());
    }

    static void draw(GuiGraphics g, Font font, int x, int y, S2CEvent s, long now) {
        int h = height(s.challenges.size());
        g.fill(x, y, x + W, y + h, 0x90101418);
        g.fill(x, y, x + 2, y + h, EventScreen.RED);
        g.drawString(font, "❄ NOËL", x + 6, y + 3, EventScreen.GOLD, false);
        String pts = s.myPoints + " pts" + (s.rank > 0 ? " · #" + s.rank : "");
        g.drawString(font, pts, x + W - 4 - font.width(pts), y + 3, 0xFFE8ECF0, false);
        if (now - pointsAt < 1500 && pointsGain > 0) {
            String gain = "+" + pointsGain;
            int a = (int) (255 * (1 - (now - pointsAt) / 1500f));
            g.drawString(font, gain, x + W - 4 - font.width(pts) - 4 - font.width(gain), y + 3 - (int) ((now - pointsAt) / 150),
                    (Math.max(8, a) << 24) | 0x55D66B, false);
        }
        int ly = y + 14;
        for (S2CEvent.Challenge c : s.challenges) {
            boolean done = c.progress() >= c.target();
            long since = now - GAINED.getOrDefault(c.text(), 0L);
            if (since < 800) {
                g.fill(x + 2, ly - 1, x + W, ly + LINE - 2, ((int) (110 * (1 - since / 800f)) << 24) | 0xFFD24A);
            }
            String prog = Math.min(c.progress(), c.target()) + "/" + c.target();
            g.drawString(font, font.plainSubstrByWidth((done ? "✔ " : "") + c.text(), W - 14 - font.width(prog)), x + 6, ly,
                    done ? EventScreen.GREEN : 0xFFD8D8D8, false);
            g.drawString(font, prog, x + W - 4 - font.width(prog), ly, done ? EventScreen.GREEN : 0xFFAAAAAA, false);
            float p = c.target() <= 0 ? 1 : Math.min(1f, c.progress() / (float) c.target());
            g.fill(x + 6, ly + 10, x + W - 4, ly + 12, 0xFF333333);
            g.fill(x + 6, ly + 10, x + 6 + (int) ((W - 10) * p), ly + 12, done ? EventScreen.GREEN : EventScreen.RED);
            ly += LINE;
        }
    }
}
