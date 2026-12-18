package fr.fallenlegion.client;

import com.codmatchmaking.client.ClientGameDataCache;
import com.codmatchmaking.client.TaczItemCache;
import com.codmatchmaking.weapon.AttachmentDefinition;
import com.codmatchmaking.weapon.WeaponDefinition;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Panneau en haut a gauche au passage de niveau : "NIVEAU 12" puis les armes et accessoires
 * debloques a ce niveau (icone + nom). Calcule cote client a partir du niveau et du catalogue
 * synchronises par codmatchmaking : aucun paquet en plus.
 * Habillage proche de ModernHUD : fond sombre translucide, coins clairs, barre d'accent.
 */
public final class UnlockPanel {
    private UnlockPanel() {}

    private record Entry(String name, ItemStack icon) {}

    private record Card(int level, List<Entry> items, int more) {}

    private static final int SHOW_TICKS = 160;
    private static final int SLIDE_TICKS = 8;
    private static final int MAX_ROWS = 5;
    private static final int ACCENT = 0xFF6FD3FF;
    private static final int FRAME = 0xFFE8ECF0;
    private static final int BG = 0xB0101418;

    private static final Deque<Card> QUEUE = new ArrayDeque<>();
    private static Card current;
    private static int age;
    private static int lastLevel = -1;

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            lastLevel = -1;
            QUEUE.clear();
            current = null;
            return;
        }
        int level = ClientGameDataCache.getInstance().getPlayerLevel();
        // Premier niveau recu (connexion) : rien a annoncer.
        if (lastLevel > 0 && level > lastLevel) {
            for (int l = lastLevel + 1; l <= level; l++) {
                QUEUE.add(build(l));
            }
        }
        if (level > 0) {
            lastLevel = level;
        }
        if (current != null && ++age > SHOW_TICKS) {
            current = null;
        }
        if (current == null && !QUEUE.isEmpty()) {
            current = QUEUE.poll();
            age = 0;
        }
    }

    private static Card build(int level) {
        List<Entry> all = new ArrayList<>();
        ClientGameDataCache cache = ClientGameDataCache.getInstance();
        List<WeaponDefinition> weapons = cache.getRegisteredWeapons();
        if (weapons != null) {
            for (WeaponDefinition w : weapons) {
                if (w.getUnlockLevel() == level) {
                    all.add(new Entry(w.getDisplayName(), safeStack(w.getId(), false)));
                }
            }
        }
        List<AttachmentDefinition> atts = cache.getRegisteredAttachments();
        if (atts != null) {
            for (AttachmentDefinition a : atts) {
                if (a.getUnlockLevel() == level) {
                    all.add(new Entry(a.getDisplayName(), safeStack(a.getId(), true)));
                }
            }
        }
        int more = Math.max(0, all.size() - MAX_ROWS);
        return new Card(level, all.size() > MAX_ROWS ? all.subList(0, MAX_ROWS) : all, more);
    }

    private static ItemStack safeStack(String id, boolean attachment) {
        try {
            return attachment ? TaczItemCache.getAttachmentStack(id) : TaczItemCache.getWeaponStack(id);
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post e) {
        Card c = current;
        Minecraft mc = Minecraft.getInstance();
        if (c == null || mc.options.hideGui) {
            return;
        }
        GuiGraphics g = e.getGuiGraphics();
        Font font = mc.font;
        float t = age + e.getPartialTick();
        float in = Mth.clamp(t / SLIDE_TICKS, 0, 1);
        float out = Mth.clamp((SHOW_TICKS - t) / SLIDE_TICKS, 0, 1);
        float k = Math.min(ease(in), ease(out));

        int rows = c.items().size() + (c.more() > 0 ? 1 : 0);
        int w = 150;
        for (Entry en : c.items()) {
            w = Math.max(w, 34 + font.width(en.name()));
        }
        if (c.more() > 0) {
            w = Math.max(w, 14 + font.width("+ " + c.more() + " autre(s) dans le menu ARMES"));
        }
        w = Math.min(w, mc.getWindow().getGuiScaledWidth() - 12);
        int h = 26 + (rows == 0 ? 12 : rows * 18) + 4;
        int x = Math.round(6 - (w + 10) * (1 - k));
        int y = 6;

        g.fill(x, y, x + w, y + h, BG);
        g.fill(x, y, x + 2, y + h, ACCENT);
        corners(g, x, y, w, h);
        g.drawString(font, "NIVEAU " + c.level(), x + 8, y + 6, ACCENT, false);
        String sub = rows == 0 ? "" : "DÉBLOCAGES";
        g.drawString(font, sub, x + w - 6 - font.width(sub), y + 6, 0xFF8A8A8A, false);
        g.fill(x + 8, y + 18, x + w - 6, y + 19, 0x40E8ECF0);

        int ry = y + 24;
        if (rows == 0) {
            g.drawString(font, "Nouveau niveau atteint", x + 8, ry, 0xFFDDDDDD, false);
        }
        for (Entry en : c.items()) {
            if (!en.icon().isEmpty()) {
                g.renderItem(en.icon(), x + 8, ry);
            }
            Txt.draw(g, font, en.name(), x + 28, ry + 4, w - 34, 0xFFFFFFFF, false);
            ry += 18;
        }
        if (c.more() > 0) {
            Txt.draw(g, font, "+ " + c.more() + " autre(s) dans le menu ARMES", x + 8, ry + 4, w - 14, 0xFF8A8A8A, false);
        }
    }

    private static void corners(GuiGraphics g, int x, int y, int w, int h) {
        int l = 5;
        g.fill(x, y, x + l, y + 1, FRAME);
        g.fill(x + w - l, y, x + w, y + 1, FRAME);
        g.fill(x + w - 1, y, x + w, y + l, FRAME);
        g.fill(x, y + h - 1, x + l, y + h, FRAME);
        g.fill(x + w - l, y + h - 1, x + w, y + h, FRAME);
        g.fill(x + w - 1, y + h - l, x + w, y + h, FRAME);
    }

    private static float ease(float v) {
        return 1 - (1 - v) * (1 - v) * (1 - v);
    }
}
