package fr.fallenlegion.core.dom.client;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.dom.S2CDominationPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * Interface de domination :
 *  - une petite rangee de points (couleur du proprietaire, barre de capture, bordure jaune si conteste),
 *  - une boussole qui indique la direction et la distance de chaque point,
 *  - une grande barre de capture au-dessus de la barre d'objets quand on est dans une zone.
 */
public class DomHud implements IGuiOverlay {

    private static final int NEUTRAL = 0xFF606060;
    private static final int RED = 0xFFD83A3A;
    private static final int BLUE = 0xFF3A6FD8;
    private static final int YELLOW = 0xFFFFD83A;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int DARK = 0xFF202020;
    private static final int PANEL = 0x90000000;

    private boolean failed;

    @Override
    public void render(ForgeGui gui, GuiGraphics g, float partialTick, int w, int h) {
        if (failed) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.options.hideGui) {
                return;
            }
            S2CDominationPacket d = DomClientCache.get();
            if (d == null) {
                return;
            }
            fr.fallenlegion.core.dom.DomConfig.load();
            Font font = mc.font;
            int cx = w / 2;
            int rows = drawCompass(g, font, d, mc, cx);
            int pointsY = fr.fallenlegion.core.dom.DomConfig.hudCompassY + (rows == 0 ? 0 : rows * 11 + 4);
            drawPoints(g, font, d, cx, pointsY);
            drawCapture(g, font, d, mc, cx, h);
        } catch (Throwable t) {
            failed = true; // on coupe l'interface plutot que de planter le rendu a chaque image
            LrBridge.LOGGER.warn("[FallenLegion] Interface de domination desactivee apres une erreur : {}", String.valueOf(t));
        }
    }

    private static int teamColor(int owner) {
        return owner == 1 ? RED : (owner == 2 ? BLUE : NEUTRAL);
    }

    private static final int CHIP = 18;
    private static final int GAP = 5;

    private static void drawPoints(GuiGraphics g, Font font, S2CDominationPacket d, int cx, int rowY) {
        int n = d.points.size();
        if (n == 0) {
            return;
        }
        int total = n * CHIP + (n - 1) * GAP;
        int x0 = cx - total / 2;
        boolean blink = (System.currentTimeMillis() / 250L) % 2L == 0L;
        for (int i = 0; i < n; i++) {
            S2CDominationPacket.PointInfo p = d.points.get(i);
            int x = x0 + i * (CHIP + GAP);
            if (p.contested && blink) {
                g.fill(x - 1, rowY - 1, x + CHIP + 1, rowY + CHIP + 1, YELLOW);
            }
            g.fill(x, rowY, x + CHIP, rowY + CHIP, teamColor(p.owner));
            g.drawCenteredString(font, p.name, x + CHIP / 2, rowY + 5, WHITE);
            int by = rowY + CHIP + 2;
            g.fill(x, by, x + CHIP, by + 2, DARK);
            int fw = (int) (CHIP * Math.abs(p.progress) / 1000.0);
            if (fw > 0) {
                g.fill(x, by, x + fw, by + 2, p.progress > 0 ? RED : BLUE);
            }
        }
    }

    /** Boussole : direction et distance de chaque point (fond transparent). Les etiquettes qui se chevauchent passent sur une 2e/3e ligne. */
    private static int drawCompass(GuiGraphics g, Font font, S2CDominationPacket d, Minecraft mc, int cx) {
        LocalPlayer me = mc.player;
        if (me == null || d.points.isEmpty()) {
            return 0;
        }
        String dim = me.level().dimension().location().toString();
        double px = me.getX();
        double py = me.getY();
        double pz = me.getZ();
        double yaw = me.getYRot();
        int half = 90;
        int y = fr.fallenlegion.core.dom.DomConfig.hudCompassY;

        java.util.List<int[]> placed = new java.util.ArrayList<>(); // [x, ligne, largeur]
        java.util.List<Object[]> items = new java.util.ArrayList<>(); // [x, label, couleur]
        for (S2CDominationPacket.PointInfo p : d.points) {
            if (!p.dimension.equals(dim)) {
                continue;
            }
            double dx = p.x + 0.5 - px;
            double dy = p.y - py;
            double dz = p.z + 0.5 - pz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist <= p.radius) {
                continue; // on est deja dedans
            }
            double bearing = Math.toDegrees(Math.atan2(-dx, dz));
            double rel = ((bearing - yaw + 540.0) % 360.0) - 180.0; // -180..180, positif = vers la droite
            double clamped = Math.max(-90.0, Math.min(90.0, rel));
            int x = cx + (int) (clamped / 90.0 * (half - 22));
            String label = (rel < -90.0 ? "<" : "") + p.name + " " + (int) dist + "m" + (rel > 90.0 ? ">" : "");
            items.add(new Object[]{x, label, p.owner == 0 ? WHITE : teamColor(p.owner)});
        }
        items.sort((a1, b1) -> Integer.compare((Integer) a1[0], (Integer) b1[0]));
        int rows = 0;
        for (Object[] it : items) {
            int x = (Integer) it[0];
            String label = (String) it[1];
            int width = font.width(label);
            int row = 0;
            while (true) {
                boolean free = true;
                for (int[] o : placed) {
                    if (o[1] == row && Math.abs(o[0] - x) < (o[2] + width) / 2 + 3) {
                        free = false;
                        break;
                    }
                }
                if (free || row >= 2) {
                    break;
                }
                row++;
            }
            placed.add(new int[]{x, row, width});
            rows = Math.max(rows, row + 1);
            g.drawCenteredString(font, label, x, y + row * 11, (Integer) it[2]);
        }
        return rows;
    }

    private static void drawCapture(GuiGraphics g, Font font, S2CDominationPacket d, Minecraft mc, int cx, int h) {
        LocalPlayer me = mc.player;
        if (me == null) {
            return;
        }
        String dim = me.level().dimension().location().toString();
        double px = me.getX();
        double py = me.getY();
        double pz = me.getZ();
        S2CDominationPacket.PointInfo here = null;
        for (S2CDominationPacket.PointInfo p : d.points) {
            double dx = px - p.x;
            double dy = py - p.y;
            double dz = pz - p.z;
            if (p.dimension.equals(dim) && dx * dx + dy * dy + dz * dz <= (double) p.radius * p.radius) {
                here = p;
                break;
            }
        }
        if (here == null) {
            return;
        }
        int bw = 140;
        int bh = 8;
        int x = cx - bw / 2;
        int y = h - 82;
        g.fill(x - 3, y - 24, x + bw + 3, y + bh + 4, PANEL);
        g.drawCenteredString(font, "POINT " + here.name, cx, y - 21, WHITE);
        g.fill(x, y, x + bw, y + bh, DARK);
        int fill = (int) (bw * Math.abs(here.progress) / 1000.0);
        int lead = here.progress > 0 ? RED : BLUE;
        if (fill > 0) {
            g.fill(x, y, x + fill, y + bh, lead);
        }
        int myCode = d.myTeam + 1;
        int myProg = d.myTeam == 0 ? here.progress : -here.progress;
        String text;
        int color;
        if (here.contested) {
            text = "CONTESTE !";
            color = YELLOW;
        } else if (here.owner == myCode && myProg >= 1000) {
            text = "POINT SECURISE - DEFENDS-LE";
            color = teamColor(myCode);
        } else if (myProg > 0) {
            text = "CAPTURE " + (Math.abs(here.progress) / 10) + "%";
            color = teamColor(myCode);
        } else if (myProg < 0) {
            text = "L'ENNEMI DOMINE " + (Math.abs(here.progress) / 10) + "%";
            color = teamColor(myCode == 1 ? 2 : 1);
        } else {
            text = "POINT NEUTRE - RESTE DEDANS";
            color = WHITE;
        }
        g.drawCenteredString(font, text, cx, y - 10, color);
    }
}
