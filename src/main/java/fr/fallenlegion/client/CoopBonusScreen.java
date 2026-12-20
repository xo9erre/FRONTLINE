package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SCoopBonus;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCoopBonus;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Survie : choix d'un bonus parmi 3 cartes, toutes les 2 vagues. Clic sur une carte = choix.
 * Echap ferme sans choisir : un des 3 sera pris au hasard au debut de la vague suivante.
 */
@OnlyIn(Dist.CLIENT)
public class CoopBonusScreen extends Screen {
    private static final int ACCENT = 0xFF9BD24A;
    private static final int CARD_W = 124;
    private static final int CARD_H = 150;
    private static final int GAP = 12;

    private final S2CCoopBonus offer;
    private final long until;

    private CoopBonusScreen(S2CCoopBonus offer) {
        super(Component.literal("Bonus de Survie"));
        this.offer = offer;
        this.until = System.currentTimeMillis() + offer.seconds * 1000L;
    }

    public static void receive(S2CCoopBonus msg) {
        Minecraft mc = Minecraft.getInstance();
        if (msg.cards.isEmpty()) {
            if (mc.screen instanceof CoopBonusScreen) {
                mc.setScreen(null);
            }
            return;
        }
        mc.setScreen(new CoopBonusScreen(msg));
    }

    private int cardW() {
        int n = offer.cards.size();
        return Math.min(CARD_W, (width - 20 - (n - 1) * GAP) / Math.max(1, n));
    }

    private int cardX(int i) {
        int n = offer.cards.size();
        int w = cardW();
        return width / 2 - (n * w + (n - 1) * GAP) / 2 + i * (w + GAP);
    }

    private int cardY() {
        return Math.max(40, height / 2 - CARD_H / 2 + 6);
    }

    private int hovered(double mx, double my) {
        int y = cardY();
        for (int i = 0; i < offer.cards.size(); i++) {
            int x = cardX(i);
            if (mx >= x && mx < x + cardW() && my >= y && my < y + CARD_H) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fillGradient(0, 0, width, height, 0xA0000000, 0xC0000000);
        long left = Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
        Txt.center(g, font, "CHOISIS UN BONUS", width / 2, cardY() - 30, width - 20, ACCENT);
        Txt.center(g, font, "Il dure jusqu'à la fin de la partie  ·  " + left + " s", width / 2, cardY() - 18, width - 20, 0xFFAAAAAA);
        int hov = hovered(mx, my);
        int y = cardY();
        int w = cardW();
        for (int i = 0; i < offer.cards.size(); i++) {
            S2CCoopBonus.Card c = offer.cards.get(i);
            int x = cardX(i);
            boolean hot = i == hov;
            int lift = hot ? -4 : 0;
            int border = hot ? ACCENT : 0xFF3A4046;
            g.fill(x, y + lift, x + w, y + CARD_H + lift, hot ? 0xF0202A18 : 0xF0141719);
            g.fill(x, y + lift, x + w, y + 1 + lift, border);
            g.fill(x, y + CARD_H - 1 + lift, x + w, y + CARD_H + lift, border);
            g.fill(x, y + lift, x + 1, y + CARD_H + lift, border);
            g.fill(x + w - 1, y + lift, x + w, y + CARD_H + lift, border);
            ItemStack icon = ClientCrates.parse(c.icon());
            if (icon.isEmpty()) {
                icon = new ItemStack(net.minecraft.world.item.Items.NETHER_STAR);
            }
            g.pose().pushPose();
            g.pose().translate(x + w / 2f - 16, y + 14 + lift, 0);
            g.pose().scale(2f, 2f, 1f);
            g.renderItem(icon, 0, 0);
            g.pose().popPose();
            Txt.center(g, font, c.label(), x + w / 2, y + 56 + lift, w - 8, hot ? 0xFFFFFFFF : ACCENT);
            List<FormattedCharSequence> lines = font.split(Component.literal(c.desc()), w - 12);
            int ly = y + 72 + lift;
            for (int k = 0; k < Math.min(5, lines.size()); k++) {
                g.drawCenteredString(font, lines.get(k), x + w / 2, ly, 0xFFCCCCCC);
                ly += 11;
            }
            Txt.center(g, font, hot ? "[ CLIC POUR CHOISIR ]" : "", x + w / 2, y + CARD_H - 16 + lift, w - 8, ACCENT);
        }
        Txt.center(g, font, "[Échap] plus tard : un bonus au hasard sera pris au début de la vague", width / 2,
                Math.min(height - 14, y + CARD_H + 14), width - 20, 0xFF777777);
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = button == 0 ? hovered(mx, my) : -1;
        if (i >= 0) {
            FlNetwork.sendToServer(new C2SCoopBonus(offer.cards.get(i).id()));
            onClose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void tick() {
        if (System.currentTimeMillis() > until + 2000) {
            onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
