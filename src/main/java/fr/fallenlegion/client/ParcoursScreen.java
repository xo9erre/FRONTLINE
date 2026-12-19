package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SParcours;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CParcours;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Onglet PARCOURS des stats : lancer le parcours chronometre, record absolu, temps perso, top 10 de la semaine. */
@OnlyIn(Dist.CLIENT)
public class ParcoursScreen extends Screen {
    private static final int ACCENT = 0xFFFFAA00;
    private static S2CParcours state;

    public ParcoursScreen() {
        super(Component.literal("Parcours"));
        FlNetwork.sendToServer(new C2SParcours("open"));
    }

    public static void receive(S2CParcours msg) {
        state = msg;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ParcoursScreen s) {
            if (msg.close) {
                mc.setScreen(null);
                return;
            }
            s.rebuildWidgets();
        }
    }

    private int w() {
        return Math.min(width - 20, 380);
    }

    private int left() {
        return width / 2 - w() / 2;
    }

    static String fmt(int ms) {
        return ms <= 0 ? "—" : String.format(Locale.ROOT, "%d:%02d.%02d", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
    }

    @Override
    protected void init() {
        if (state == null || !state.ready) {
            return;
        }
        boolean busy = !state.busy.isEmpty();
        FlPauseScreen.FlButton b = new FlPauseScreen.FlButton(left(), 34, w(), 22, busy ? "OCCUPÉ PAR " + state.busy.toUpperCase(Locale.ROOT) : "LANCER LE PARCOURS",
                busy ? 0xFF6A6A6A : ACCENT, btn -> FlNetwork.sendToServer(new C2SParcours("play")));
        b.active = !busy;
        addRenderableWidget(b);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int t = button == 0 ? StatsScreen.tabAt(width, mx, my) : -1;
        if (t >= 0 && t != StatsScreen.TAB_PARCOURS) {
            StatsScreen.open(t);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void section(GuiGraphics g, String title, int y) {
        g.drawString(font, title, left(), y, ACCENT, false);
        g.fill(left(), y + 10, left() + w(), y + 11, 0x40FFAA00);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        StatsScreen.drawTabs(g, font, width, StatsScreen.TAB_PARCOURS, mx, my);
        if (state == null) {
            Txt.center(g, font, "Chargement...", width / 2, height / 2, width - 20, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int x = left();
        if (!state.ready) {
            Txt.center(g, font, "Le parcours n'est pas encore construit.", width / 2, 50, w(), 0xFF8A8A8A);
            super.render(g, mx, my, partial);
            return;
        }
        int y = 62;
        Txt.draw(g, font, state.targets + " cibles · arme imposée · cible ratée : +2 s · un fantôme rejoue le record", x, y, w(), 0xFF8A8A8A, false);
        y += 16;
        section(g, "RECORDS", y);
        y += 14;
        Txt.draw(g, font, "Record absolu", x, y, w() / 2, 0xFFB8B8B8, false);
        Txt.right(g, font, state.recordMs > 0 ? fmt(state.recordMs) + " · " + state.recordName : "—", x + w(), y, w() / 2, ACCENT, false);
        y += 12;
        Txt.draw(g, font, "Mon record", x, y, w() / 2, 0xFFB8B8B8, false);
        Txt.right(g, font, fmt(state.bestMs), x + w(), y, w() / 2, 0xFFFFFFFF, false);
        y += 12;
        Txt.draw(g, font, "Ma semaine", x, y, w() / 2, 0xFFB8B8B8, false);
        Txt.right(g, font, fmt(state.weekMs), x + w(), y, w() / 2, 0xFFFFFFFF, false);
        y += 18;
        section(g, "TOP DE LA SEMAINE · fin dans " + state.weekLeft, y);
        y += 14;
        Txt.draw(g, font, "Top 3 le lundi : une caisse. XP au premier passage du jour et à chaque record perso.", x, y, w(), 0xFF777777, false);
        y += 14;
        if (state.top.isEmpty()) {
            Txt.draw(g, font, "Aucun temps cette semaine.", x, y, w(), 0xFF777777, false);
        }
        for (int i = 0; i < state.top.size() && y < height - 40; i++) {
            S2CParcours.Row r = state.top.get(i);
            if (r.me()) {
                g.fill(x, y - 2, x + w(), y + 10, 0x30FFAA00);
            }
            g.drawString(font, (i + 1) + ".", x + 2, y, i < 3 ? ACCENT : 0xFF8A8A8A, false);
            Txt.draw(g, font, r.name(), x + 22, y, w() - 100, r.me() ? ACCENT : 0xFFFFFFFF, false);
            Txt.right(g, font, fmt(r.ms()), x + w() - 2, y, 80, 0xFFE8ECF0, false);
            y += 12;
        }
        if (!state.message.isEmpty()) {
            Txt.center(g, font, state.message, width / 2, height - 26, w(), state.ok ? 0xFF55FF55 : 0xFFFF5555);
        }
        g.drawCenteredString(font, "[ESC] Retour", width / 2, height - 12, 0xFF666666);
        super.render(g, mx, my, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(new com.codmatchmaking.client.gui.LoadoutSelectionScreen());
    }
}
