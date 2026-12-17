package fr.fallenlegion.client;

import fr.fallenlegion.Trims;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Les 4 cases TRIM du menu des loadouts (dessin + clic), une par piece d'armure. */
@OnlyIn(Dist.CLIENT)
public final class TrimSlots {
    private TrimSlots() {
    }

    private static final String[] SHORT = {"CASQUE", "PLASTRON", "JAMBES", "BOTTES"};
    private static final String[] LONG = {"casque", "plastron", "jambières", "bottes"};
    private static final int W = 33;
    private static final int GAP = 2;
    private static final int H = 24;

    private static int[] rect(int x, int y, int i) {
        return new int[]{x + i * (W + GAP), y, W, H};
    }

    private static boolean in(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    public static void render(GuiGraphics g, int x, int y, int slot, String[] armor, int mx, int my) {
        if (!ClientTrims.loaded()) {
            ClientTrims.request();
        }
        if (!ClientTrims.enabled()) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        List<Component> tip = null;
        for (int i = 0; i < 4; i++) {
            int[] r = rect(x, y, i);
            ItemStack a = ClientTrims.armor(armor[i]);
            boolean ok = ClientTrims.trimmable(a);
            boolean hov = in(r, mx, my);
            Trims.Choice c = ClientTrims.choice(slot, Trims.PIECES[i]);
            g.fill(r[0], r[1], r[0] + W, r[1] + H, hov ? 0xFF1A1A2A : 0xFF0F0F17);
            int border = hov ? 0xFFAA6AFF : c != null ? 0xFF6A4A9A : 0xFF3A3A4A;
            g.fill(r[0], r[1], r[0] + W, r[1] + 1, border);
            g.fill(r[0], r[1] + H - 1, r[0] + W, r[1] + H, border);
            g.fill(r[0], r[1], r[0] + 1, r[1] + H, border);
            g.fill(r[0] + W - 1, r[1], r[0] + W, r[1] + H, border);
            g.pose().pushPose();
            g.pose().translate(r[0] + 2, r[1] + 2, 0);
            g.pose().scale(0.5F, 0.5F, 1F);
            g.drawString(font, "TRIM " + SHORT[i], 0, 0, 0xFF8888AA, false);
            g.pose().popPose();
            if (c != null && ok) {
                g.renderItem(ClientTrims.patternIcon(c.pattern), r[0] + (W - 16) / 2, r[1] + 6);
                g.fill(r[0] + 2, r[1] + H - 3, r[0] + W - 2, r[1] + H - 1, ClientTrims.materialColor(c.material));
            } else {
                g.drawCenteredString(font, ok ? "+" : "—", r[0] + W / 2, r[1] + 11, ok ? 0xFF9A8ACA : 0xFF555555);
            }
            if (hov) {
                if (a.isEmpty()) {
                    tip = List.of(Component.literal("Trim du " + LONG[i]), Component.literal("Pas d'armure sur cette pièce").withStyle(s -> s.withColor(0x888888)));
                } else if (!ok) {
                    tip = List.of(Component.literal("Trim du " + LONG[i]), Component.literal("Cette tenue n'accepte pas de trim").withStyle(s -> s.withColor(0x888888)),
                            Component.literal("(armures vanilla seulement)").withStyle(s -> s.withColor(0x888888)));
                } else {
                    List<Component> t = new ArrayList<>();
                    t.add(Component.literal("Trim du " + LONG[i]));
                    t.add(c == null ? Component.literal("Aucun").withStyle(s -> s.withColor(0x888888))
                            : Component.literal(ClientTrims.patternName(c.pattern) + " · ").append(ClientTrims.materialName(c.material)));
                    t.add(Component.literal("Clic pour changer").withStyle(s -> s.withColor(0xAA6AFF)));
                    tip = t;
                }
            }
        }
        if (tip != null) {
            g.renderComponentTooltip(font, tip, mx, my);
        }
    }

    public static boolean click(Screen screen, int x, int y, int slot, String[] armor, double mx, double my) {
        if (!ClientTrims.enabled()) {
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (in(rect(x, y, i), mx, my)) {
                Minecraft.getInstance().setScreen(new TrimScreen(screen, slot, i, armor));
                return true;
            }
        }
        return false;
    }
}
