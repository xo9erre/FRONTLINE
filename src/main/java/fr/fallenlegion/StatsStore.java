package fr.fallenlegion;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Stats par joueur, sauvegardees avec le monde : <monde>/frontlinemain/stats.json
 * (points ranked + kills/morts par arme).
 */
public final class StatsStore {
    private static Data data = new Data();
    private static Path file;
    private static boolean dirty;

    private StatsStore() {
    }

    public static class Data {
        public Map<String, PlayerStats> players = new LinkedHashMap<>();
    }

    public static class PlayerStats {
        public String name = "";
        public int points;
        public int rankedKills;
        public int rankedDeaths;
        public int rankedMatches;
        /** Palier tenu (protection anti-retrogradation, voir Ranks). null = calcule depuis les points. */
        public Integer rankHeld;
        /** Meilleur palier tenu pendant la saison en cours. */
        public Integer seasonBest;
        /** Badges permanents de fin de saison, ex. "S1 Or III". */
        public List<String> badges = new ArrayList<>();
        /** Propriete "textures" du profil Mojang (skin), relevee a la connexion. */
        public String skinValue;
        public String skinSignature;
        public Map<String, WeaponStat> weapons = new LinkedHashMap<>();
    }

    public static class WeaponStat {
        public int kills;
        public int deaths;
        /** Objet affiche (SNBT), vide pour une arme sans objet (projectile). */
        public String icon;
        /** Nom (JSON de Component, traduit cote client). */
        public String name;
    }

    public static void load(MinecraftServer server) {
        Path dir = Legacy.dir(server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion"), server.getWorldPath(LevelResource.ROOT).resolve("frontlinemain"));
        file = dir.resolve("stats.json");
        data = new Data();
        dirty = false;
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Data d = Json.GSON.fromJson(r, Data.class);
                if (d != null && d.players != null) {
                    data = d;
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] stats.json illisible", e);
            }
        }
        for (PlayerStats p : data.players.values()) {
            if (p.weapons == null) {
                p.weapons = new LinkedHashMap<>();
            }
            if (p.badges == null) {
                p.badges = new ArrayList<>();
            }
        }
    }

    public static void saveIfDirty() {
        if (dirty) {
            save();
        }
    }

    public static synchronized void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("stats.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(data, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde des stats impossible", e);
        }
    }

    public static PlayerStats get(UUID uuid, String name) {
        PlayerStats p = data.players.computeIfAbsent(uuid.toString(), k -> new PlayerStats());
        if (name != null && !name.isEmpty()) {
            p.name = name;
        }
        if (p.weapons == null) {
            p.weapons = new LinkedHashMap<>();
        }
        return p;
    }

    public static Map<String, PlayerStats> all() {
        return data.players;
    }

    public static PlayerStats peek(UUID uuid) {
        return data.players.get(uuid.toString());
    }

    public static void markDirty() {
        dirty = true;
    }

    /** Classement : joueurs ayant joue au moins une partie classee ou marque des points. */
    public static List<Map.Entry<String, PlayerStats>> leaderboard() {
        List<Map.Entry<String, PlayerStats>> list = new ArrayList<>();
        for (Map.Entry<String, PlayerStats> e : data.players.entrySet()) {
            PlayerStats p = e.getValue();
            if (p.rankedMatches > 0 || p.rankedKills > 0 || p.rankedDeaths > 0) {
                list.add(e);
            }
        }
        list.sort(Comparator.<Map.Entry<String, PlayerStats>>comparingInt(e -> e.getValue().points).reversed()
                .thenComparing(e -> e.getValue().name));
        return list;
    }

    public static void resetRanked() {
        for (PlayerStats p : data.players.values()) {
            p.points = 0;
            p.rankedKills = 0;
            p.rankedDeaths = 0;
            p.rankedMatches = 0;
            p.rankHeld = null;
            p.seasonBest = null;
        }
        dirty = true;
    }
}
