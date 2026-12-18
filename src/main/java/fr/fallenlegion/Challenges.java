package fr.fallenlegion;

import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.game.Team;
import fr.fallenlegion.mixin.GameSessionAccessor;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Defis quotidiens et hebdomadaires (config/fallenlegion/challenges.json).
 * Chaque jour, {@code dailyCount} defis sont tires dans la liste "daily" (les memes pour tout le
 * monde, tirage fixe pour la journee) ; chaque semaine (lundi), {@code weeklyCount} dans "weekly".
 * Defi termine : XP codmatchmaking + commandes ({player} remplace), ex. donner une caisse.
 * Progression : <monde>/frontlinemain/challenges.json.
 */
public final class Challenges {
    private Challenges() {
    }

    public enum Type {
        KILLS("kills"),
        KNIFE_KILLS("kills au couteau"),
        EXPLOSIVE_KILLS("kills a l'explosif"),
        LONG_KILLS("kills a plus de 40 blocs"),
        RANKED_KILLS("kills en ranked"),
        MATCHES("parties terminees"),
        WINS("victoires"),
        BR_WINS("Top 1 en Battle Royale"),
        INFECTED_SURVIVE("survies en Infecte"),
        INFECTED_KILLS("contaminations en Infecte"),
        CAMOS("camos debloques"),
        COOP_WAVES("vagues nettoyees en Survie");

        public final String label;

        Type(String label) {
            this.label = label;
        }
    }

    public static class Def {
        public String id;
        public Type type;
        public int target;
        public int xp;
        /** Texte affiche ; vide = "<target> <type>". */
        public String label = "";
        public List<String> commands = new ArrayList<>();
        /** Caisse en plus donnee a la fin de CE defi ; vide = aucune (les paliers hebdo sont dans crates.json). */
        public String crate = "";

        public Def() {
        }

        Def(String id, Type type, int target, int xp) {
            this.id = id;
            this.type = type;
            this.target = target;
            this.xp = xp;
        }

        static Def noel(String id, Type type, int target, int xp, String label) {
            Def d = new Def(id, type, target, xp);
            d.label = label;
            d.crate = "noel";
            return d;
        }

        public String text() {
            return label != null && !label.isBlank() ? label : target + " " + type.label;
        }
    }

    public static class Config {
        public String timezone = "Europe/Paris";
        public int dailyCount = 3;
        public int weeklyCount = 3;
        public List<Def> daily = new ArrayList<>(List.of(
                new Def("d_kills", Type.KILLS, 25, 300),
                new Def("d_knife", Type.KNIFE_KILLS, 5, 400),
                new Def("d_explo", Type.EXPLOSIVE_KILLS, 3, 400),
                new Def("d_long", Type.LONG_KILLS, 3, 400),
                new Def("d_matches", Type.MATCHES, 3, 300),
                new Def("d_win", Type.WINS, 1, 400),
                new Def("d_ranked", Type.RANKED_KILLS, 10, 400),
                new Def("d_infect", Type.INFECTED_KILLS, 3, 300)));
        public List<Def> weekly = new ArrayList<>(List.of(
                new Def("w_kills", Type.KILLS, 200, 2000),
                new Def("w_wins", Type.WINS, 10, 2500),
                new Def("w_br", Type.BR_WINS, 1, 3000),
                new Def("w_ranked", Type.RANKED_KILLS, 75, 2500),
                new Def("w_survive", Type.INFECTED_SURVIVE, 3, 2000),
                new Def("w_camos", Type.CAMOS, 2, 2000),
                new Def("w_knife", Type.KNIFE_KILLS, 30, 2000),
                new Def("w_matches", Type.MATCHES, 20, 2000)));
        /** Defis de Noel : tires en plus des defis du jour pendant l'event (noel.json), chacun donne une caisse de Noel. */
        public int noelCount = 2;
        public List<Def> noel = new ArrayList<>(List.of(
                Def.noel("n_kills", Type.KILLS, 30, 400, "Noël : 30 kills"),
                Def.noel("n_knife", Type.KNIFE_KILLS, 3, 400, "Noël : 3 kills au couteau"),
                Def.noel("n_matches", Type.MATCHES, 4, 400, "Noël : termine 4 parties"),
                Def.noel("n_win", Type.WINS, 2, 500, "Noël : 2 victoires"),
                Def.noel("n_explo", Type.EXPLOSIVE_KILLS, 4, 400, "Noël : 4 kills à l'explosif"),
                Def.noel("n_long", Type.LONG_KILLS, 4, 400, "Noël : 4 kills à plus de 40 blocs")));
    }

    /** Ligne affichee (commande /defis et onglet DEFIS). */
    public record Row(String text, int progress, int target, boolean weekly, int xp) {
    }

    private static Config config = new Config();
    /** uuid -> "periode|id" -> progression. */
    private static Map<String, Map<String, Integer>> progress = new HashMap<>();
    private static Path file;
    private static boolean dirty;

    public static void load() {
        Config c = Json.load("challenges.json", Config.class, Config::new);
        if (c.daily == null) {
            c.daily = new ArrayList<>();
        }
        if (c.weekly == null) {
            c.weekly = new ArrayList<>();
        }
        c.daily.removeIf(d -> d == null || d.id == null || d.type == null || d.target <= 0);
        c.weekly.removeIf(d -> d == null || d.id == null || d.type == null || d.target <= 0);
        if (c.noel == null) {
            c.noel = new ArrayList<>();
        }
        c.noel.removeIf(d -> d == null || d.id == null || d.type == null || d.target <= 0);
        config = c;
        Json.save("challenges.json", c);
    }

    // ------------------------------------------------------------------ periodes

    private static ZoneId zone() {
        try {
            return ZoneId.of(config.timezone);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    private static LocalDate today() {
        return LocalDate.now(zone());
    }

    private static String dayKey() {
        return "D" + today();
    }

    private static String weekKey() {
        LocalDate d = today();
        return "W" + d.get(IsoFields.WEEK_BASED_YEAR) + "-" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    private static List<Def> pick(List<Def> pool, int count, long seed) {
        List<Def> copy = new ArrayList<>(pool);
        java.util.Collections.shuffle(copy, new Random(seed * 1_000_003L + 17));
        return copy.subList(0, Math.min(Math.max(0, count), copy.size()));
    }

    public static List<Def> activeDaily() {
        List<Def> out = new ArrayList<>(pick(config.daily, config.dailyCount, today().toEpochDay()));
        if (Noel.active()) {
            out.addAll(pick(config.noel, config.noelCount, today().toEpochDay() + 7919));
        }
        return out;
    }

    public static List<Def> activeWeekly() {
        LocalDate d = today();
        return pick(config.weekly, config.weeklyCount, d.get(IsoFields.WEEK_BASED_YEAR) * 100L + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    /** Temps restant avant le renouvellement, ex. "5 h 12 min". */
    public static String timeLeft(boolean weekly) {
        ZonedDateTime now = ZonedDateTime.now(zone());
        LocalDate next = weekly ? today().with(TemporalAdjusters.next(DayOfWeek.MONDAY)) : today().plusDays(1);
        Duration d = Duration.between(now, next.atStartOfDay(zone()));
        long h = d.toHours();
        return h >= 24 ? (h / 24) + " j " + (h % 24) + " h" : h + " h " + (d.toMinutes() % 60) + " min";
    }

    // ------------------------------------------------------------------ progression

    public static void progress(ServerPlayer player, Type type, int amount) {
        if (player == null || amount <= 0) {
            return;
        }
        apply(player, type, amount, activeDaily(), dayKey(), false);
        apply(player, type, amount, activeWeekly(), weekKey(), true);
        Quests.onChallenge(player, type, amount);
        Noel.onProgress(player, type, amount);
        SeasonPass.onProgress(player, type, amount);
        Clans.onProgress(player, type, amount);
    }

    private static void apply(ServerPlayer player, Type type, int amount, List<Def> defs, String period, boolean weekly) {
        Map<String, Integer> mine = progress.computeIfAbsent(player.getUUID().toString(), k -> new HashMap<>());
        for (Def d : defs) {
            if (d.type != type) {
                continue;
            }
            String key = period + "|" + d.id;
            int before = mine.getOrDefault(key, 0);
            if (before >= d.target) {
                continue;
            }
            int after = Math.min(d.target, before + amount);
            mine.put(key, after);
            dirty = true;
            boolean noel = config.noel.contains(d);
            if (after >= d.target) {
                int done = 0;
                for (Def o : defs) {
                    if (mine.getOrDefault(period + "|" + o.id, 0) >= o.target) {
                        done++;
                    }
                }
                complete(player, d, weekly, done, defs.size());
                if (noel) {
                    Noel.addPoints(player, Noel.get().pointsChallenge);
                }
            } else {
                Chat.bar(player, Chat.Tag.DEFI, Chat.text(d.text() + "  ").append(Chat.hl(Chat.Tag.DEFI, after + "/" + d.target)));
            }
            if (noel) {
                Noel.sendEvent(player, false);
            }
        }
    }

    private static void complete(ServerPlayer player, Def d, boolean weekly, int done, int total) {
        SeasonPass.onChallengeDone(player, weekly);
        Chat.send(player, Chat.Tag.DEFI, Chat.text((weekly ? "Défi de la semaine" : d.id.startsWith("n_") ? "Défi de Noël" : "Défi du jour") + " terminé : " + d.text() + " ")
                .append(Chat.hl(Chat.Tag.DEFI, "+" + d.xp + " XP")));
        Grants.xp(player, d.xp);
        Grants.commands(player.getServer(), d.commands, player.getName().getString(), Map.of());
        // Caisse propre au defi (champ "crate"), si elle est definie.
        if (d.crate != null && !d.crate.isBlank() && !d.crate.equalsIgnoreCase("aucune")) {
            Crates.give(player, d.crate, weekly ? "défi de la semaine" : "défi du jour");
        }
        if (!weekly) {
            return;
        }
        // Paliers de la semaine : 1er defi hebdo termine, puis tous les defis hebdo termines.
        Crates.Config cfg = Crates.get();
        if (done == 1 && isCase(cfg.firstWeeklyCase)) {
            Crates.give(player, cfg.firstWeeklyCase, "1er défi de la semaine");
        }
        if (done == total && isCase(cfg.allWeeklyCase)) {
            Crates.give(player, cfg.allWeeklyCase, "tous les défis de la semaine");
        }
    }

    private static boolean isCase(String id) {
        return id != null && !id.isBlank() && !id.equalsIgnoreCase("aucune");
    }

    /** Defis de Noel du jour (vide hors event). */
    public static List<Row> noelRows(UUID uuid) {
        Map<String, Integer> mine = progress.getOrDefault(uuid.toString(), Map.of());
        List<Row> out = new ArrayList<>();
        if (!Noel.active()) {
            return out;
        }
        for (Def d : activeDaily()) {
            if (config.noel.contains(d)) {
                out.add(new Row(d.text(), mine.getOrDefault(dayKey() + "|" + d.id, 0), d.target, false, d.xp));
            }
        }
        return out;
    }

    public static List<Row> rows(UUID uuid) {
        Map<String, Integer> mine = progress.getOrDefault(uuid.toString(), Map.of());
        List<Row> out = new ArrayList<>();
        for (Def d : activeDaily()) {
            out.add(new Row(d.text(), mine.getOrDefault(dayKey() + "|" + d.id, 0), d.target, false, d.xp));
        }
        for (Def d : activeWeekly()) {
            out.add(new Row(d.text(), mine.getOrDefault(weekKey() + "|" + d.id, 0), d.target, true, d.xp));
        }
        return out;
    }

    // ------------------------------------------------------------------ evenements de jeu

    public static void onKill(ServerPlayer killer, ServerPlayer victim, GameSession session, DamageSource source, Entity direct) {
        progress(killer, Type.KILLS, 1);
        ItemStack held = killer.getMainHandItem();
        String key = StatsEvents.weaponKey(held);
        boolean melee = direct == null || direct == killer;
        if (melee && (key.startsWith("MeleeWeaponId:") || held.getItem() instanceof SwordItem || held.getItem() instanceof AxeItem)) {
            progress(killer, Type.KNIFE_KILLS, 1);
        }
        if (source.is(DamageTypeTags.IS_EXPLOSION) || (direct != null && direct != killer && key.startsWith("ThrowableId:"))) {
            progress(killer, Type.EXPLOSIVE_KILLS, 1);
        }
        if (killer.distanceTo(victim) >= 40) {
            progress(killer, Type.LONG_KILLS, 1);
        }
        if (RankedManager.isRanked(session)) {
            progress(killer, Type.RANKED_KILLS, 1);
        }
    }

    /** Debut de endMatch : parties terminees et victoires (TDM/FFA/Gun Game ; BR et Infecte a part). */
    public static void onMatchEnd(GameSession s) {
        if (s.getState() != MatchState.PLAYING) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        for (UUID uuid : s.getPlayerUUIDs()) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null) {
                players.add(p);
                progress(p, Type.MATCHES, 1);
                Quests.onMatchFinished(p);
            }
        }
        if (BrManager.isBrSession(s) || InfectedManager.isActive(s) || CoopManager.isActive(s)) {
            return;
        }
        if (s.isFFA()) {
            Map<UUID, Integer> kills = ((GameSessionAccessor) (Object) s).frontline$getPlayerKills();
            UUID best = null;
            int bestKills = 0;
            for (Map.Entry<UUID, Integer> e : kills.entrySet()) {
                if (e.getValue() > bestKills) {
                    bestKills = e.getValue();
                    best = e.getKey();
                }
            }
            ServerPlayer winner = best == null ? null : server.getPlayerList().getPlayer(best);
            progress(winner, Type.WINS, 1);
        } else if (s.getRedScore() != s.getBlueScore()) {
            Team won = s.getRedScore() > s.getBlueScore() ? Team.RED : Team.BLUE;
            for (ServerPlayer p : players) {
                if (s.getPlayerTeam(p.getUUID()) == won) {
                    progress(p, Type.WINS, 1);
                }
            }
        }
    }

    // ------------------------------------------------------------------ stockage

    @SuppressWarnings("unchecked")
    public static void loadProgress(MinecraftServer server) {
        file = Legacy.dir(server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion"), server.getWorldPath(LevelResource.ROOT).resolve("frontlinemain")).resolve("challenges.json");
        progress = new HashMap<>();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, Map<String, Double>> raw = Json.GSON.fromJson(r, Map.class);
                if (raw != null) {
                    for (Map.Entry<String, Map<String, Double>> e : raw.entrySet()) {
                        Map<String, Integer> m = new HashMap<>();
                        e.getValue().forEach((k, v) -> m.put(k, v.intValue()));
                        progress.put(e.getKey(), m);
                    }
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] challenges.json (progression) illisible", e);
            }
        }
    }

    public static void saveIfDirty() {
        if (!dirty || file == null) {
            return;
        }
        // On ne garde que la periode en cours.
        String d = dayKey() + "|";
        String w = weekKey() + "|";
        Map<String, Map<String, Integer>> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Integer>> e : progress.entrySet()) {
            Map<String, Integer> m = new LinkedHashMap<>();
            e.getValue().forEach((k, v) -> {
                if (k.startsWith(d) || k.startsWith(w)) {
                    m.put(k, v);
                }
            });
            if (!m.isEmpty()) {
                clean.put(e.getKey(), m);
            }
        }
        progress = new HashMap<>(clean);
        try {
            Files.createDirectories(file.getParent());
            try (Writer wr = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(clean, wr);
            }
            dirty = false;
        } catch (Exception e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde des defis impossible", e);
        }
    }
}
