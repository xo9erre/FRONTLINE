package fr.fallenlegion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** config/fallenlegion/maps.json : cartes BR, zone et coffres. */
public final class BrMaps {
    private static Store store = new Store();

    private BrMaps() {
    }

    public static class Store {
        public Map<String, MapData> maps = new LinkedHashMap<>();
    }

    public static class MapData {
        public boolean enabled = false;
        /** Carte en mode Infecte (FFA + regles Infecte). */
        public boolean infected = false;
        /** Carte en mode Survie (FFA + vagues de monstres). */
        public boolean coop = false;
        /** null = zone automatique (calculee depuis les spawns solo). */
        public Double zoneCenterX;
        public Double zoneCenterZ;
        public Double zoneSize;
        public List<ChestPos> chests = new ArrayList<>();
        /** Modes interdits par l'admin sur cette carte (sinon detectes automatiquement). */
        public List<String> disabledModes = new ArrayList<>();
        /** Points d'apparition des monstres, utilises seulement en Survie (sinon : spawns solo de la carte). */
        public List<ChestPos> coopSpawns = new ArrayList<>();
    }

    public static class ChestPos {
        public String dim;
        public int x;
        public int y;
        public int z;

        public ChestPos() {
        }

        public ChestPos(String dim, int x, int y, int z) {
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public boolean same(ChestPos o) {
            return o != null && x == o.x && y == o.y && z == o.z && String.valueOf(dim).equals(String.valueOf(o.dim));
        }

        @Override
        public String toString() {
            return x + " " + y + " " + z + " (" + dim + ")";
        }
    }

    private static String key(String mapName) {
        return mapName.toLowerCase(Locale.ROOT);
    }

    public static void load() {
        Store s = Json.load("maps.json", Store.class, Store::new);
        if (s.maps == null) {
            s.maps = new LinkedHashMap<>();
        }
        Map<String, MapData> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, MapData> e : s.maps.entrySet()) {
            MapData d = e.getValue() == null ? new MapData() : e.getValue();
            if (d.chests == null) {
                d.chests = new ArrayList<>();
            }
            if (d.disabledModes == null) {
                d.disabledModes = new ArrayList<>();
            }
            normalized.put(key(e.getKey()), d);
        }
        s.maps = normalized;
        store = s;
    }

    public static void save() {
        Json.save("maps.json", store);
    }

    public static MapData get(String mapName) {
        return mapName == null ? null : store.maps.get(key(mapName));
    }

    public static MapData getOrCreate(String mapName) {
        return store.maps.computeIfAbsent(key(mapName), k -> new MapData());
    }

    public static boolean isEnabled(String mapName) {
        MapData d = get(mapName);
        return d != null && d.enabled;
    }

    public static boolean isCoop(String mapName) {
        MapData d = get(mapName);
        return d != null && d.coop;
    }

    public static boolean isInfected(String mapName) {
        MapData d = get(mapName);
        return d != null && d.infected;
    }
}
