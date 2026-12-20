package fr.fallenlegion.client;

import fr.fallenlegion.net.C2SPlay;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CPlay;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Menu PLAY : en haut le mode, au milieu les cartes qui peuvent l'accueillir, en bas les parties en cours.
 * Remplace la liste de cartes de codmatchmaking (interceptee a l'ouverture).
 */
@OnlyIn(Dist.CLIENT)
public class PlayScreen extends Screen {
    private static final String CMM_BROWSER = "com.codmatchmaking.client.gui.MapBrowserScreen";
    private static final int ACCENT = 0xFFE8B04A;
    private static final int GREEN = 0xFF6BCB3F;
    private static final int GREY = 0xFF6A6A6A;
    private static final int ROW = 22;
    private static final int LIVE_ROW = 20;

    private static S2CPlay state;
    private static String mode = "TDM";
    private int scroll;
    private int ticks;

    public PlayScreen() {
        super(Component.literal("Jouer"));
        FlNetwork.sendToServer(new C2SPlay("open", "", ""));
    }

    /** La liste de cartes de codmatchmaking s'ouvre : on montre la notre a la place. */
    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening e) {
        if (e.getNewScreen() != null && CMM_BROWSER.equals(e.getNewScreen().getClass().getName())) {
            if (e.getCurrentScreen() instanceof PlayScreen) {
                e.setCanceled(true);
            } else {
                e.setNewScreen(new PlayScreen());
            }
        }
    }

    public static void receive(S2CPlay msg) {
        Minecraft mc = Minecraft.getInstance();
        if (msg.close) {
            state = null;
            if (mc.screen instanceof PlayScreen) {
                mc.setScreen(null);
            }
            return;
        }
        if (state != null && msg.message.isEmpty() && !state.message.isEmpty() && mc.screen instanceof PlayScreen ps
                && ps.ticks < 100) {
            msg.message = state.message; // garde l'erreur affichee quelques secondes malgre le rafraichissement
        }
        state = msg;
        if (mc.screen instanceof PlayScreen s) {
            s.rebuildWidgets();
        }
    }

    private int w() {
        return Math.min(width - 20, 460);
    }

    private int left() {
        return width / 2 - w() / 2;
    }

    private String label(String id) {
        if (state != null) {
            for (S2CPlay.Mode m : state.modes) {
                if (m.id().equals(id)) {
                    return m.label();
                }
            }
        }
        return id;
    }

    private List<S2CPlay.MapRow> hosts() {
        List<S2CPlay.MapRow> out = new ArrayList<>();
        if (state != null) {
            for (S2CPlay.MapRow r : state.maps) {
                if (r.modes().contains(mode) && r.lock().isEmpty()) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    private List<S2CPlay.MapRow> live() {
        List<S2CPlay.MapRow> out = new ArrayList<>();
        if (state != null) {
            for (S2CPlay.MapRow r : state.maps) {
                if (r.players() > 0) {
                    out.add(r);
                }
            }
        }
        out.sort((a, b) -> b.players() - a.players());
        return out;
    }

    private int liveCount() {
        return Math.min(live().size(), Math.max(1, (height - 150) / 2 / LIVE_ROW));
    }

    private int listTop() {
        return 78;
    }

    private int liveTop() {
        return height - 30 - Math.max(1, liveCount()) * LIVE_ROW;
    }

    private int listRows() {
        return Math.max(1, (liveTop() - 22 - listTop()) / ROW);
    }

    private void join(String map, String m) {
        ticks = 0;
        FlNetwork.sendToServer(new C2SPlay("join", map, m));
    }

    @Override
    protected void init() {
        if (state == null) {
            return;
        }
        int x = left();
        int n = state.modes.size();
        int bw = (w() - (n - 1) * 3) / Math.max(1, n);
        for (int i = 0; i < n; i++) {
            S2CPlay.Mode m = state.modes.get(i);
            addRenderableWidget(new FlPauseScreen.FlButton(x + i * (bw + 3), 30, bw, 18, m.label(), m.id().equals(mode) ? ACCENT : 0xFF8A8A8A,
                    b -> {
                        mode = m.id();
                        scroll = 0;
                        rebuildWidgets();
                    }));
        }
        List<S2CPlay.MapRow> hosts = hosts();
        int rows = listRows();
        scroll = Math.max(0, Math.min(scroll, hosts.size() - rows));
        int y = listTop();
        for (int i = scroll; i < hosts.size() && i < scroll + rows; i++) {
            S2CPlay.MapRow r = hosts.get(i);
            boolean same = r.mode().equals(mode);
            boolean ok = r.joinable() && (r.free() || same);
            String txt = r.free() ? "JOUER" : "REJOINDRE";
            FlPauseScreen.FlButton b = new FlPauseScreen.FlButton(x + w() - 84, y + 1, 84, 18, txt, ok ? GREEN : GREY, btn -> join(r.name(), mode));
            b.active = ok;
            addRenderableWidget(b);
            y += ROW;
        }
        List<S2CPlay.MapRow> live = live();
        boolean any = live.stream().anyMatch(S2CPlay.MapRow::joinable);
        FlPauseScreen.FlButton quick = new FlPauseScreen.FlButton(x + w() - 170, liveTop() - 20, 170, 15, "REJOINDRE UN MATCH EN COURS",
                any ? GREEN : GREY, btn -> {
                    ticks = 0;
                    FlNetwork.sendToServer(new C2SPlay("quick", "", mode));
                });
        quick.active = any;
        addRenderableWidget(quick);
        y = liveTop();
        for (int i = 0; i < liveCount(); i++) {
            S2CPlay.MapRow r = live.get(i);
            if (r.joinable()) {
                addRenderableWidget(new FlPauseScreen.FlButton(x + w() - 84, y + 1, 84, 16, "REJOINDRE", GREEN, btn -> join(r.name(), r.mode())));
            }
            y += LIVE_ROW;
        }
    }

    @Override
    public void tick() {
        if (++ticks % 40 == 0) {
            FlNetwork.sendToServer(new C2SPlay("open", "", ""));
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (state != null && my < liveTop() - 20) {
            int before = scroll;
            scroll = Math.max(0, Math.min(scroll - (int) Math.signum(delta), hosts().size() - listRows()));
            if (scroll != before) {
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void section(GuiGraphics g, String title, int y) {
        g.drawString(font, title, left(), y, ACCENT, false);
        g.fill(left(), y + 10, left() + w(), y + 11, 0x40E8B04A);
    }

    private static String time(int s) {
        return s < 0 ? "" : String.format(" · %d:%02d", s / 60, s % 60);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        Txt.center(g, font, "JOUER", width / 2, 12, width - 20, 0xFFFFFFFF);
        if (state == null) {
            Txt.center(g, font, "Chargement...", width / 2, height / 2, width - 20, 0xFFAAAAAA);
            super.render(g, mx, my, partial);
            return;
        }
        int x = left();
        int tw = w() - 92;
        if (!state.message.isEmpty()) {
            Txt.center(g, font, state.message, width / 2, 51, w(), 0xFFFF7766);
        }
        section(g, "CARTES · " + label(mode).toUpperCase(), listTop() - 16);
        List<S2CPlay.MapRow> hosts = hosts();
        int y = listTop();
        if (hosts.isEmpty()) {
            Txt.draw(g, font, "Aucune carte ne peut accueillir ce mode.", x + 4, y + 6, tw, 0xFF8A8A8A, false);
        }
        int rows = listRows();
        for (int i = scroll; i < hosts.size() && i < scroll + rows; i++) {
            S2CPlay.MapRow r = hosts.get(i);
            g.fill(x, y, x + w(), y + ROW - 2, 0x900C0F12);
            Txt.draw(g, font, r.name(), x + 6, y + 6, tw / 2, 0xFFFFFFFF, false);
            String st;
            int col;
            if (r.free()) {
                st = r.mode().equals(mode) ? "libre" : "libre, passera en " + label(mode);
                col = 0xFF8ACB6B;
            } else if (r.mode().equals(mode)) {
                st = r.players() + "/" + r.max() + " · " + r.state() + time(r.seconds());
                col = r.joinable() ? 0xFFE8ECF0 : 0xFF8A8A8A;
            } else {
                st = "occupée en " + label(r.mode());
                col = 0xFF8A8A8A;
            }
            Txt.draw(g, font, st, x + 6 + tw / 2, y + 6, tw / 2, col, false);
            y += ROW;
        }
        if (hosts.size() > rows) {
            Txt.right(g, font, (scroll + 1) + "-" + Math.min(hosts.size(), scroll + rows) + " / " + hosts.size() + " (molette)",
                    x + w(), listTop() - 16, 140, 0xFF8A8A8A, false);
        }
        List<S2CPlay.MapRow> live = live();
        int lt = liveTop();
        section(g, "PARTIES EN COURS", lt - 16);
        if (live.isEmpty()) {
            Txt.draw(g, font, "Personne ne joue pour l'instant.", x + 4, lt + 5, tw, 0xFF8A8A8A, false);
        }
        y = lt;
        for (int i = 0; i < liveCount(); i++) {
            S2CPlay.MapRow r = live.get(i);
            g.fill(x, y, x + w(), y + LIVE_ROW - 2, 0x900C0F12);
            g.fill(x, y, x + 2, y + LIVE_ROW - 2, r.joinable() ? GREEN : GREY);
            Txt.draw(g, font, r.name(), x + 6, y + 5, tw / 3, 0xFFFFFFFF, false);
            String m = r.lock().equals("ranked") ? "Classée" : r.lock().equals("survie") ? "Survie" : label(r.mode());
            Txt.draw(g, font, m, x + 6 + tw / 3, y + 5, tw / 4, ACCENT, false);
            Txt.draw(g, font, r.players() + "/" + r.max() + " · " + r.state() + time(r.seconds()), x + 6 + tw / 3 + tw / 4, y + 5,
                    tw - tw / 3 - tw / 4, 0xFFE8ECF0, false);
            if (!r.joinable()) {
                Txt.right(g, font, r.lock().isEmpty() ? "fermée" : "verrouillée", x + w() - 6, y + 5, 80, 0xFF8A8A8A, false);
            }
            y += LIVE_ROW;
        }
        super.render(g, mx, my, partial);
    }
}
