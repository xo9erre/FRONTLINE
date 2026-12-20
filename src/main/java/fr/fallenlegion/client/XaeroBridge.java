package fr.fallenlegion.client;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Position de la minimap Xaero (24.x) par reflexion : module HUD xaerominimap:minimap.
 * Coordonnees en pixels d'interface (meme repere que les ecrans). Sans Xaero : tout renvoie null / false.
 */
@OnlyIn(Dist.CLIENT)
final class XaeroBridge {
    private XaeroBridge() {
    }

    private static Object module() {
        try {
            Class<?> hudMod = Class.forName("xaero.common.HudMod");
            Object inst = hudMod.getField("INSTANCE").get(null);
            if (inst == null) {
                return null;
            }
            Object hud = hudMod.getMethod("getHud").invoke(inst);
            Object mm = hud.getClass().getMethod("getModuleManager").invoke(hud);
            return mm.getClass().getMethod("get", ResourceLocation.class).invoke(mm, new ResourceLocation("xaerominimap", "minimap"));
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean present() {
        return module() != null;
    }

    private static double scale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    /** {x, y, largeur, hauteur} a l'ecran, ou null. */
    static int[] rect(int screenW, int screenH) {
        Object m = module();
        if (m == null) {
            return null;
        }
        try {
            Object s = m.getClass().getMethod("getCurrentSession").invoke(m);
            int w = 64;
            int h = 64;
            if (s != null) {
                Class<?> ms = Class.forName("xaero.hud.module.ModuleSession");
                w = (int) ms.getMethod("getWidth", double.class).invoke(s, scale());
                h = (int) ms.getMethod("getHeight", double.class).invoke(s, scale());
                int x = (int) ms.getMethod("getEffectiveX", int.class, double.class).invoke(s, screenW, scale());
                int y = (int) ms.getMethod("getEffectiveY", int.class, double.class).invoke(s, screenH, scale());
                return new int[]{x, y, Math.max(16, w), Math.max(16, h)};
            }
            Object t = m.getClass().getMethod("getConfirmedTransform").invoke(m);
            Class<?> tc = t.getClass();
            int tx = tc.getField("x").getInt(t);
            int ty = tc.getField("y").getInt(t);
            int x = tc.getField("fromRight").getBoolean(t) ? screenW - tx - w : tx;
            int y = tc.getField("fromBottom").getBoolean(t) ? screenH - ty - h : ty;
            return new int[]{x, y, w, h};
        } catch (Throwable t) {
            return null;
        }
    }

    /** Place le coin haut-gauche en (x, y), ancre sur le coin d'ecran le plus proche, et enregistre. */
    static boolean place(int x, int y, int w, int h, int screenW, int screenH) {
        Object m = module();
        if (m == null) {
            return false;
        }
        try {
            Object t = m.getClass().getMethod("getConfirmedTransform").invoke(m);
            Object c = t.getClass().getMethod("copy").invoke(t);
            Class<?> tc = c.getClass();
            boolean right = x + w / 2 > screenW / 2;
            boolean bottom = y + h / 2 > screenH / 2;
            tc.getField("centered").setBoolean(c, false);
            tc.getField("fromRight").setBoolean(c, right);
            tc.getField("fromBottom").setBoolean(c, bottom);
            tc.getField("x").setInt(c, right ? screenW - x - w : x);
            tc.getField("y").setInt(c, bottom ? screenH - y - h : y);
            Method set = m.getClass().getMethod("setTransform", tc);
            set.invoke(m, c);
            save();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Position d'origine du pack : en haut a droite. */
    static void reset() {
        Object m = module();
        if (m == null) {
            return;
        }
        try {
            Object t = m.getClass().getMethod("getConfirmedTransform").invoke(m);
            Object c = t.getClass().getMethod("copy").invoke(t);
            Class<?> tc = c.getClass();
            tc.getField("centered").setBoolean(c, false);
            tc.getField("fromRight").setBoolean(c, true);
            tc.getField("fromBottom").setBoolean(c, false);
            tc.getField("x").setInt(c, -1);
            tc.getField("y").setInt(c, 16);
            m.getClass().getMethod("setTransform", tc).invoke(m, c);
            save();
        } catch (Throwable ignored) {
        }
    }

    private static void save() throws Exception {
        Class<?> hudMod = Class.forName("xaero.common.HudMod");
        Object inst = hudMod.getField("INSTANCE").get(null);
        Object settings = hudMod.getMethod("getSettings").invoke(inst);
        settings.getClass().getMethod("saveSettings").invoke(settings);
    }

}
