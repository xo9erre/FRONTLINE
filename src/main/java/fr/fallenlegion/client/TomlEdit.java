package fr.fallenlegion.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Lecture / ecriture minimale d'une cle dans un fichier .toml de config d'un autre mod
 * (kill feed, ModernHUD, barres de vie). Forge recharge ces configs quand le fichier change.
 */
@OnlyIn(Dist.CLIENT)
final class TomlEdit {
    private TomlEdit() {
    }

    static Path file(String name) {
        return FMLPaths.CONFIGDIR.get().resolve(name);
    }

    static String get(String fileName, String section, String key) {
        try {
            String cur = "";
            for (String line : Files.readAllLines(file(fileName), StandardCharsets.UTF_8)) {
                String t = line.trim();
                if (t.startsWith("[") && t.endsWith("]")) {
                    cur = t.substring(1, t.length() - 1).trim();
                } else if (cur.equals(section) && t.startsWith(key + " ") || cur.equals(section) && t.startsWith(key + "=")) {
                    String v = t.substring(t.indexOf('=') + 1).trim();
                    return v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2 ? v.substring(1, v.length() - 1) : v;
                }
            }
        } catch (Exception ignored) {
            // fichier absent
        }
        return null;
    }

    static int getInt(String fileName, String section, String key, int def) {
        try {
            String v = get(fileName, section, key);
            return v == null ? def : (int) Math.round(Double.parseDouble(v));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static boolean getBool(String fileName, String section, String key, boolean def) {
        String v = get(fileName, section, key);
        return v == null ? def : Boolean.parseBoolean(v);
    }

    /**
     * Change une option d'un autre mod tout de suite : valeur en memoire (Forge) + evenement de rechargement
     * + sauvegarde du fichier. Si le mod n'est pas trouve, on ecrit seulement le fichier.
     * value : Boolean, Integer ou String (enum sans guillemets).
     */
    static void apply(String fileName, String section, String key, Object value) {
        boolean live = false;
        try {
            net.minecraftforge.fml.config.ModConfig mc = net.minecraftforge.fml.config.ConfigTracker.INSTANCE.fileMap().get(fileName);
            if (mc != null && mc.getConfigData() != null) {
                mc.getConfigData().set(java.util.List.of(section, key), value);
                if (mc.getSpec() instanceof net.minecraftforge.common.ForgeConfigSpec spec) {
                    spec.afterReload();
                }
                mc.save();
                java.lang.reflect.Method fire = net.minecraftforge.fml.config.ModConfig.class
                        .getDeclaredMethod("fireEvent", net.minecraftforge.fml.config.IConfigEvent.class);
                fire.setAccessible(true);
                fire.invoke(mc, net.minecraftforge.fml.config.IConfigEvent.reloading(mc));
                live = true;
            }
        } catch (Throwable ignored) {
            // on se rabat sur l'ecriture du fichier
        }
        if (!live) {
            set(fileName, section, key, value instanceof String str ? "\"" + str + "\"" : String.valueOf(value));
        }
    }

    /** Remplace la valeur (deja formatee : 12, true, "TEXTE") ; false si la cle est absente. */
    static boolean set(String fileName, String section, String key, String value) {
        try {
            Path f = file(fileName);
            List<String> lines = new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8));
            String cur = "";
            for (int i = 0; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("[") && t.endsWith("]")) {
                    cur = t.substring(1, t.length() - 1).trim();
                } else if (cur.equals(section) && (t.startsWith(key + " ") || t.startsWith(key + "="))) {
                    String indent = lines.get(i).substring(0, lines.get(i).indexOf(t.charAt(0)));
                    lines.set(i, indent + key + " = " + value);
                    Files.write(f, lines, StandardCharsets.UTF_8);
                    return true;
                }
            }
        } catch (Exception ignored) {
            // fichier absent ou en lecture seule
        }
        return false;
    }
}
