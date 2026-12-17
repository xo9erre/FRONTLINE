package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Event de Noel (config/fallenlegion/noel.json).
 * Calendrier de l'Avent : un cadeau par jour de connexion pendant l'event (le n-ieme jour de
 * connexion donne le n-ieme cadeau, un retard ne fait donc rien perdre). Le dernier cadeau est
 * l'exclusif. Les defis de Noel sont dans challenges.json ("noel"), actifs seulement pendant l'event.
 * Progression : <monde>/fallenlegion/noel.json.
 */
public final class Noel {
    private Noel() {
    }

    public static class Gift {
        public String label = "";
        public int xp;
        /** Caisse donnee ; vide = aucune. */
        public String crate = "";
        /** Deblocage force (arme, skin, "anim:<id>") ; vide = aucun. */
        public String unlock = "";
        public List<String> commands = new ArrayList<>();

        public Gift() {
        }

        Gift(String label, int xp, String crate, String unlock) {
            this.label = label;
            this.xp = xp;
            this.crate = crate;
            this.unlock = unlock;
        }
    }

    public static class Config {
        public boolean enabled = true;
        public String start = "2026-12-17";
        /** Dernier jour inclus. */
        public String end = "2027-01-06";
        public String timezone = "Europe/Paris";
        public String crateId = "noel";
        public List<Gift> gifts = new ArrayList<>(defaults());
        /** Arrivee du parcours du spawn de Noel "x y z" (overworld) ; vide = pas de recompense. */
        public String parkourEnd = "2938 124 3011";
        public int parkourXp = 500;
        /** Caisse en plus a l'arrivee ; vide = aucune. */
        public String parkourCrate = "";
    }

    private static List<Gift> defaults() {
        List<Gift> g = new ArrayList<>();
        for (int day = 1; day <= 21; day++) {
            if (day == 21) {
                g.add(new Gift("Fond animé « Chute de neige » (exclusif)", 3000, "noel", "anim:neige"));
            } else if (day % 7 == 0) {
                g.add(new Gift("Caisse Prototype", 1500, "prototype", ""));
            } else if (day % 3 == 0) {
                g.add(new Gift("Caisse de Noël", 750, "noel", ""));
            } else {
                g.add(new Gift("Bonus d'XP", 500 + day * 25, "", ""));
            }
        }
        return g;
    }

    public static class Data {
        /** uuid -> jours de calendrier ouverts. */
        public Map<String, Integer> opened = new HashMap<>();
        /** uuid -> dernier jour ouvert (yyyy-mm-dd). */
        public Map<String, String> lastDay = new HashMap<>();
        /** uuid -> dernier jour ou le parcours a ete recompense. */
        public Map<String, String> parkour = new HashMap<>();
    }

    private static Config config = new Config();
    private static Data data = new Data();
    private static Path file;
    private static boolean dirty;

    public static void load() {
        Config c = Json.load("noel.json", Config.class, Config::new);
        if (c.gifts == null || c.gifts.isEmpty()) {
            c.gifts = new ArrayList<>(defaults());
        }
        config = c;
        Json.save("noel.json", c);
        // L'exclusif du calendrier ne sort jamais par les niveaux.
        List<String> forced = new ArrayList<>();
        Gift last = c.gifts.get(c.gifts.size() - 1);
        if (last.unlock != null && !last.unlock.isBlank() && !last.unlock.startsWith("anim:")) {
            forced.add(last.unlock);
        }
        if (!forced.isEmpty()) {
            UnlockManager.addRewardsForced(forced);
        }
    }

    public static Config get() {
        return config;
    }

    private static LocalDate today() {
        try {
            return LocalDate.now(ZoneId.of(config.timezone));
        } catch (Exception e) {
            return LocalDate.now();
        }
    }

    public static boolean active() {
        if (!config.enabled) {
            return false;
        }
        try {
            LocalDate t = today();
            return !t.isBefore(LocalDate.parse(config.start)) && !t.isAfter(LocalDate.parse(config.end));
        } catch (Exception e) {
            return false;
        }
    }

    /** Jours ouverts par ce joueur. */
    public static synchronized int opened(UUID id) {
        return data.opened.getOrDefault(id.toString(), 0);
    }

    public static synchronized boolean openedToday(UUID id) {
        return today().toString().equals(data.lastDay.get(id.toString()));
    }

    public static int total() {
        return config.gifts.size();
    }

    public static String daysLeft() {
        try {
            long d = LocalDate.parse(config.end).toEpochDay() - today().toEpochDay() + 1;
            return d + (d > 1 ? " jours" : " jour");
        } catch (Exception e) {
            return "?";
        }
    }

    /** Appele chaque seconde : ouvre la case du jour aux joueurs connectes. */
    public static void tick(MinecraftServer server) {
        if (!active()) {
            return;
        }
        int[] end = parkourEnd();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            open(p);
            if (end != null && p.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                    && Math.abs(p.getX() - (end[0] + 0.5)) <= 2.6 && Math.abs(p.getZ() - (end[2] + 0.5)) <= 2.6
                    && p.getY() >= end[1] - 0.5 && p.getY() <= end[1] + 2.5) {
                parkour(p);
            }
        }
    }

    private static int[] parkourEnd() {
        try {
            String[] a = config.parkourEnd.trim().split("[ ,]+");
            return new int[] {Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2])};
        } catch (Exception e) {
            return null;
        }
    }

    private static synchronized void parkour(ServerPlayer p) {
        String key = p.getUUID().toString();
        String today = today().toString();
        if (today.equals(data.parkour.get(key))) {
            return;
        }
        data.parkour.put(key, today);
        dirty = true;
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Parcours de Noël terminé ! ").append(Chat.hl(Chat.Tag.NOEL, "+" + config.parkourXp + " XP"))
                .append(Chat.text(" (une fois par jour)")));
        if (config.parkourXp > 0) {
            Grants.xp(p, config.parkourXp);
        }
        if (config.parkourCrate != null && !config.parkourCrate.isBlank()) {
            Crates.give(p, config.parkourCrate, "parcours de Noël");
        }
    }

    private static synchronized void open(ServerPlayer p) {
        String key = p.getUUID().toString();
        String today = today().toString();
        if (today.equals(data.lastDay.get(key))) {
            return;
        }
        int n = data.opened.getOrDefault(key, 0);
        data.lastDay.put(key, today);
        dirty = true;
        if (n >= config.gifts.size()) {
            return;
        }
        Gift g = config.gifts.get(n);
        data.opened.put(key, n + 1);
        boolean last = n + 1 == config.gifts.size();
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Calendrier de l'Avent, case " + (n + 1) + "/" + config.gifts.size() + " : ")
                .append(Chat.hl(Chat.Tag.NOEL, g.label.isBlank() ? "cadeau" : g.label)));
        if (g.xp > 0) {
            Grants.xp(p, g.xp);
        }
        if (g.crate != null && !g.crate.isBlank()) {
            Crates.give(p, g.crate, "calendrier de l'Avent");
        }
        if (g.unlock != null && !g.unlock.isBlank()) {
            UnlockManager.grantForced(p, g.unlock);
            if (g.unlock.startsWith("anim:")) {
                Cosmetics.sync(p);
            } else if (g.unlock.startsWith(Trims.PREFIX)) {
                Trims.sync(p);
            }
        }
        if (g.commands != null && !g.commands.isEmpty()) {
            Grants.commands(p.getServer(), g.commands, p.getName().getString(), Map.of());
        }
        if (last) {
            Chat.send(p, Chat.Tag.NOEL, "Calendrier terminé, joyeux Noël !");
        } else {
            Chat.send(p, Chat.Tag.NOEL, "Prochaine case demain. Fin de l'event dans " + daysLeft() + ".");
        }
    }

    /** Lignes du calendrier pour /noel. */
    public static List<String> lines(UUID id) {
        List<String> out = new ArrayList<>();
        int n = opened(id);
        for (int i = 0; i < config.gifts.size(); i++) {
            Gift g = config.gifts.get(i);
            out.add((i < n ? "✔ " : i == n ? "▶ " : "· ") + "Case " + (i + 1) + " : " + g.label);
        }
        return out;
    }

    // ------------------------------------------------------------------ stockage

    public static synchronized void loadData(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion").resolve("noel.json");
        data = new Data();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Data d = Json.GSON.fromJson(r, Data.class);
                if (d != null) {
                    data = d;
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] noel.json illisible", e);
            }
        }
        if (data.opened == null) {
            data.opened = new HashMap<>();
        }
        if (data.lastDay == null) {
            data.lastDay = new HashMap<>();
        }
        if (data.parkour == null) {
            data.parkour = new HashMap<>();
        }
    }

    public static synchronized void saveIfDirty() {
        if (!dirty || file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("noel.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(data, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (Exception e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde de noel.json impossible", e);
        }
    }
}
