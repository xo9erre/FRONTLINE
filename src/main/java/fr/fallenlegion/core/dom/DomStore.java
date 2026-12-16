package fr.fallenlegion.core.dom;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import fr.fallenlegion.core.LrBridge;

/** Points de capture par map : config/fallenlegion-dom-points.txt (map;nom;dimension;x;y;z;rayon). */
public final class DomStore {

    private static final Map<String, List<DomPoint>> POINTS = new LinkedHashMap<>();
    private static boolean loaded;

    private DomStore() {}

    private static Path file() {
        return fr.fallenlegion.Legacy.config("dom-points.txt");
    }

    private static String key(String map) {
        return map == null ? "" : map.toLowerCase(Locale.ROOT);
    }

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            if (!Files.exists(file())) {
                return;
            }
            for (String line : Files.readAllLines(file())) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split(";");
                if (f.length < 7) {
                    continue;
                }
                POINTS.computeIfAbsent(key(f[0]), k -> new ArrayList<>()).add(new DomPoint(f[1], f[2],
                        Double.parseDouble(f[3]), Double.parseDouble(f[4]), Double.parseDouble(f[5]), Double.parseDouble(f[6])));
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-dom-points.txt impossible : {}", String.valueOf(e));
        }
    }

    private static synchronized void save() {
        try {
            Files.createDirectories(file().getParent());
            List<String> lines = new ArrayList<>();
            lines.add("# Core - points de capture : map;nom;dimension;x;y;z;rayon");
            for (Map.Entry<String, List<DomPoint>> e : POINTS.entrySet()) {
                for (DomPoint p : e.getValue()) {
                    lines.add(e.getKey() + ";" + p.name + ";" + p.dimension + ";" + p.x + ";" + p.y + ";" + p.z + ";" + p.radius);
                }
            }
            Files.write(file(), lines);
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-dom-points.txt impossible : {}", String.valueOf(e));
        }
    }

    public static synchronized List<DomPoint> get(String map) {
        load();
        List<DomPoint> l = POINTS.get(key(map));
        return l == null ? new ArrayList<>() : new ArrayList<>(l);
    }

    /** Ajoute (ou remplace) un point. */
    public static synchronized void put(String map, DomPoint point) {
        load();
        List<DomPoint> l = POINTS.computeIfAbsent(key(map), k -> new ArrayList<>());
        l.removeIf(p -> p.name.equalsIgnoreCase(point.name));
        l.add(point);
        save();
    }

    public static synchronized boolean remove(String map, String name) {
        load();
        List<DomPoint> l = POINTS.get(key(map));
        boolean removed = l != null && l.removeIf(p -> p.name.equalsIgnoreCase(name));
        if (removed) {
            if (l.isEmpty()) {
                POINTS.remove(key(map));
            }
            save();
        }
        return removed;
    }

    public static synchronized boolean setRadius(String map, String name, double radius) {
        load();
        List<DomPoint> l = POINTS.get(key(map));
        if (l != null) {
            for (DomPoint p : l) {
                if (p.name.equalsIgnoreCase(name)) {
                    p.radius = radius;
                    save();
                    return true;
                }
            }
        }
        return false;
    }

    public static synchronized boolean clear(String map) {
        load();
        boolean had = POINTS.remove(key(map)) != null;
        if (had) {
            save();
        }
        return had;
    }
}
