package fr.fallenlegion;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Sources de caisses (config/fallenlegion/crates.json). Les caisses elles-memes (contenu, raretes,
 * stock des joueurs) sont celles de codlrfix (config/fallenlegion-cases.json) : voir {@link CaseBridge}.
 *
 *  - connexion : 1 caisse par jour (premiere connexion de la journee, fuseau {@code timezone}) ;
 *  - series : N jours de connexion d'affilee (7, 30...), redonnee a chaque multiple ; un jour manque = serie a 1 ;
 *  - temps de jeu : X minutes cumulees dans la journee (sans l'AFK), 1 fois par jour ;
 *  - rang : 1 caisse par palier ranked (rang + division) atteint, 1 fois par palier et par saison.
 * Donnees : <monde>/frontlinemain/crates.json.
 */
public final class Crates {
    private Crates() {
    }

    public static class Streak {
        public int days;
        public String caseId;

        public Streak() {
        }

        Streak(int days, String caseId) {
            this.days = days;
            this.caseId = caseId;
        }
    }

    public static class Config {
        public String timezone = "Europe/Paris";
        /**
         * Caisse codlrfix de la premiere connexion du jour ("" = aucune). Si tu l'utilises, vide
         * cases.daily.case dans fallenlegion-xp.properties, sinon les joueurs en recoivent deux.
         */
        public String dailyCase = "quotidienne";
        public List<Streak> streaks = new ArrayList<>(List.of(new Streak(7, "serie_7j"), new Streak(30, "serie_30j")));
        /** Temps de jeu cumule dans la journee (0 = desactive). */
        public int playtimeMinutes = 180;
        public String playtimeCase = "endurance";
        /** Sans bouger ni tourner la camera pendant ce temps : le temps de jeu ne compte plus. */
        public int afkMinutes = 5;
        /** Caisse par palier ranked atteint ("" = aucune). */
        public String rankCase = "rang";
        /** Caisse differente selon le rang, ex. "Diamant" -> "rang_diamant" (sinon rankCase). */
        public Map<String, String> rankCaseByRank = new LinkedHashMap<>();
        /** Caisse donnee au 1er defi de la semaine termine ("" = aucune). */
        public String firstWeeklyCase = "arsenal";
        /** Caisse donnee quand tous les defis de la semaine sont termines ("" = aucune). */
        public String allWeeklyCase = "prototype";
        /** Ouvrir une caisse pendant une partie. */
        public boolean openDuringMatch = false;
        /**
         * Doublon d'arme ou de skin : XP rendue selon la rarete du lot, en % de l'XP du prochain
         * niveau (5 % par cran de rarete). Rarete absente : duplicateXpDefault.
         */
        public Map<String, Double> duplicateXpByTier = defaultDuplicates();
        public double duplicateXpDefault = 10;

        private static Map<String, Double> defaultDuplicates() {
            Map<String, Double> m = new LinkedHashMap<>();
            m.put("commun", 5.0);
            m.put("peucommun", 10.0);
            m.put("rare", 15.0);
            m.put("epique", 20.0);
            m.put("legendaire", 25.0);
            m.put("mythique", 30.0);
            m.put("couteau", 25.0);
            return m;
        }

        public double duplicatePercent(String tier) {
            Double v = duplicateXpByTier == null || tier == null ? null : duplicateXpByTier.get(tier);
            return Math.max(0, Math.min(100, v == null ? duplicateXpDefault : v));
        }
    }

    private static Config config = new Config();

    public static void load() {
        Config c = Json.load("crates.json", Config.class, Config::new);
        if (c.streaks == null) {
            c.streaks = new ArrayList<>();
        }
        c.streaks.removeIf(s -> s == null || s.days <= 0 || s.caseId == null || s.caseId.isBlank());
        if (c.rankCaseByRank == null) {
            c.rankCaseByRank = new LinkedHashMap<>();
        }
        if (c.duplicateXpByTier == null) {
            c.duplicateXpByTier = new LinkedHashMap<>();
        }
        config = c;
        Json.save("crates.json", c);
        CaseBridge.reloadIcons();
    }

    public static Config get() {
        return config;
    }

    // ------------------------------------------------------------------ donnees joueurs

    public static class PData {
        public String lastDay = "";
        public int streak;
        public int bestStreak;
        public String playDay = "";
        public int playSeconds;
        public boolean playClaimed;
        /** Paliers deja recompenses : "S<saison>:<palier>". */
        public Set<String> rankClaimed = new HashSet<>();
    }

    private static Map<String, PData> data = new HashMap<>();
    private static Path file;
    private static boolean dirty;
    private static final Map<UUID, double[]> LAST_POS = new HashMap<>();
    private static final Map<UUID, Integer> LAST_MOVE = new HashMap<>();

    public static void loadData(MinecraftServer server) {
        file = Legacy.dir(server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion"), server.getWorldPath(LevelResource.ROOT).resolve("frontlinemain")).resolve("crates.json");
        data = new HashMap<>();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, PData> raw = Json.GSON.fromJson(r, new com.google.gson.reflect.TypeToken<Map<String, PData>>() {
                }.getType());
                if (raw != null) {
                    for (PData p : raw.values()) {
                        if (p.rankClaimed == null) {
                            p.rankClaimed = new HashSet<>();
                        }
                        if (p.lastDay == null) {
                            p.lastDay = "";
                        }
                        if (p.playDay == null) {
                            p.playDay = "";
                        }
                    }
                    data.putAll(raw);
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] crates.json (donnees joueurs) illisible", e);
            }
        }
    }

    public static PData data(UUID uuid) {
        return data.computeIfAbsent(uuid.toString(), k -> new PData());
    }

    public static void saveIfDirty() {
        if (!dirty || file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("crates.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(data, w);
            }
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (Exception e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde des caisses impossible", e);
        }
    }

    // ------------------------------------------------------------------ temps

    private static ZoneId zone() {
        try {
            return ZoneId.of(config.timezone);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    static LocalDate today() {
        return LocalDate.now(zone());
    }

    /** Toutes les secondes : connexion du jour, series, temps de jeu. */
    public static void tick(MinecraftServer server) {
        String today = today().toString();
        String yesterday = today().minusDays(1).toString();
        int now = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PData d = data(p.getUUID());
            if (!today.equals(d.lastDay)) {
                d.streak = yesterday.equals(d.lastDay) ? d.streak + 1 : 1;
                d.bestStreak = Math.max(d.bestStreak, d.streak);
                d.lastDay = today;
                dirty = true;
                give(p, config.dailyCase, "connexion du jour");
                for (Streak s : config.streaks) {
                    if (d.streak % s.days == 0) {
                        give(p, s.caseId, d.streak + " jours de connexion d'affilee");
                    }
                }
                if (d.streak > 1) {
                    Chat.send(p, Chat.Tag.CAISSE, Chat.text("Série de connexion : ").append(Chat.hl(Chat.Tag.CAISSE, d.streak + " jours")));
                }
            }
            if (!today.equals(d.playDay)) {
                d.playDay = today;
                d.playSeconds = 0;
                d.playClaimed = false;
                dirty = true;
            }
            if (config.playtimeMinutes > 0 && !d.playClaimed && !isAfk(p, now)) {
                d.playSeconds++;
                dirty = true;
                if (d.playSeconds >= config.playtimeMinutes * 60) {
                    d.playClaimed = true;
                    give(p, config.playtimeCase, formatMinutes(config.playtimeMinutes) + " de jeu aujourd'hui");
                }
            }
        }
    }

    private static boolean isAfk(ServerPlayer p, int now) {
        double[] pos = {p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
        double[] last = LAST_POS.put(p.getUUID(), pos);
        boolean moved = last == null;
        if (last != null) {
            for (int i = 0; i < pos.length; i++) {
                if (Math.abs(pos[i] - last[i]) > 0.01) {
                    moved = true;
                    break;
                }
            }
        }
        if (moved) {
            LAST_MOVE.put(p.getUUID(), now);
        }
        int since = now - LAST_MOVE.getOrDefault(p.getUUID(), now);
        return config.afkMinutes > 0 && since > config.afkMinutes * 60 * 20;
    }

    public static void onLogout(ServerPlayer p) {
        LAST_POS.remove(p.getUUID());
        LAST_MOVE.remove(p.getUUID());
        CaseBridge.onLogout(p);
    }

    public static String formatMinutes(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        return h > 0 ? (m > 0 ? h + "h" + (m < 10 ? "0" : "") + m : h + "h") : m + " min";
    }

    // ------------------------------------------------------------------ rang

    /** Promotion ranked : une caisse par palier nouvellement atteint dans la saison. */
    public static void onPromotion(ServerPlayer player, int before, int after) {
        if (config.rankCase == null || config.rankCase.isBlank() || after <= before) {
            return;
        }
        PData d = data(player.getUUID());
        BrConfig cfg = BrConfig.get();
        for (int palier = Math.max(1, before + 1); palier <= after; palier++) {
            if (!d.rankClaimed.add("S" + Seasons.number() + ":" + palier)) {
                continue;
            }
            dirty = true;
            String tier = cfg.rankNames.get(Math.min(cfg.rankNames.size() - 1, cfg.rankTier(palier)));
            give(player, config.rankCaseByRank.getOrDefault(tier, config.rankCase), "rang " + cfg.rankName(palier) + " atteint");
        }
    }

    // ------------------------------------------------------------------ don

    /** Donne 1 caisse codlrfix et previent le joueur (lien vers le menu). */
    public static void give(ServerPlayer player, String caseId, String reason) {
        if (caseId == null || caseId.isBlank()) {
            return;
        }
        String name = CaseBridge.give(player.getUUID(), caseId, 1);
        if (name == null) {
            FallenLegion.LOGGER.warn("[FallenLegion] caisse '{}' absente de fallenlegion-cases.json ({} non donnee)", caseId, reason);
            return;
        }
        Component open = Component.literal("  [OUVRIR]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/caisses"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Ouvrir le menu des caisses"))));
        Chat.send(player, Chat.Tag.CAISSE, Chat.text("Tu reçois ").append(Chat.hl(Chat.Tag.CAISSE, name))
                .append(Chat.muted(reason == null || reason.isBlank() ? "" : " · " + reason))
                .append(open));
        CaseBridge.sync(player, false);
    }

    /**
     * Sources de caisses pour le menu, une ligne par source :
     * "@serie|jours d'affilee|record|connecte aujourd'hui (0/1)" puis
     * "#caseId|titre|comment l'obtenir|actuel|objectif|etat" (objectif 0 = pas de barre).
     */
    public static List<String> infoLines(UUID uuid) {
        PData d = data(uuid);
        List<String> out = new ArrayList<>();
        boolean todayDone = today().toString().equals(d.lastDay);
        out.add("@serie|" + d.streak + "|" + d.bestStreak + "|" + (todayDone ? 1 : 0));
        if (Noel.active()) {
            int n = Noel.opened(uuid);
            out.add(src(Noel.get().crateId, "Noël : calendrier de l'Avent (1 case par jour) et défis de Noël", n, Noel.total(),
                    Noel.openedToday(uuid) ? n + " case(s) ouverte(s), fin dans " + Noel.daysLeft() : "Case du jour à ouvrir : /noel (une case ratée est perdue)"));
        }
        if (config.dailyCase != null && !config.dailyCase.isBlank()) {
            out.add(src(config.dailyCase, "Connexion du jour", todayDone ? 1 : 0, 1, todayDone ? "Reçue aujourd'hui" : "À la connexion"));
        }
        for (Streak st : config.streaks) {
            int cur = d.streak % st.days;
            if (cur == 0 && d.streak > 0 && todayDone) {
                cur = st.days;
            }
            out.add(src(st.caseId, st.days + " jours de connexion d'affilée", cur, st.days,
                    cur >= st.days ? "Reçue aujourd'hui" : "Encore " + (st.days - cur) + " j"));
        }
        if (config.playtimeMinutes > 0) {
            boolean todayRow = today().toString().equals(d.playDay);
            int done = todayRow ? d.playSeconds / 60 : 0;
            boolean got = todayRow && d.playClaimed;
            out.add(src(config.playtimeCase, formatMinutes(config.playtimeMinutes) + " de jeu dans la journée",
                    got ? config.playtimeMinutes : done, config.playtimeMinutes,
                    got ? "Reçue aujourd'hui" : formatMinutes(done) + " / " + formatMinutes(config.playtimeMinutes)));
        }
        int wDone = 0;
        int wTotal = 0;
        for (Challenges.Row r : Challenges.rows(uuid)) {
            if (r.weekly()) {
                wTotal++;
                if (r.progress() >= r.target()) {
                    wDone++;
                }
            }
        }
        if (config.firstWeeklyCase != null && !config.firstWeeklyCase.isBlank() && wTotal > 0) {
            out.add(src(config.firstWeeklyCase, "1er défi de la semaine terminé", Math.min(1, wDone), 1,
                    wDone >= 1 ? "Reçue cette semaine" : "Menu DÉFIS"));
        }
        if (config.allWeeklyCase != null && !config.allWeeklyCase.isBlank() && wTotal > 0) {
            out.add(src(config.allWeeklyCase, "Tous les défis de la semaine", wDone, wTotal,
                    wDone >= wTotal ? "Reçue cette semaine" : wDone + " / " + wTotal + " défis"));
        }
        if (config.rankCase != null && !config.rankCase.isBlank()) {
            out.add(src(config.rankCase, "Chaque nouveau rang ranked (saison " + Seasons.number() + ")", 0, 0, "Mode RANKED"));
        }
        return out;
    }

    private static String src(String caseId, String how, int cur, int max, String state) {
        return "#" + caseId + "|" + CaseBridge.caseName(caseId) + "|" + how + "|" + cur + "|" + max + "|" + state;
    }

    public static void markDirty() {
        dirty = true;
    }
}
