package fr.fallenlegion;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Saisons ranked. La fin est declenchee A LA MAIN par un admin (/fl saison fin), jamais
 * automatiquement. Une date de fin prevue peut etre affichee (/fl saison date AAAA-MM-JJ). A la fin :
 *  - chaque joueur classe recoit un badge permanent "S<n> <meilleur palier de la saison>" ;
 *  - les commandes seasonRewards de son meilleur rang sont lancees ;
 *  - reset complet : tout le monde repart Bronze I (points, kills, morts, parties ranked) ;
 *  - la saison suivante commence.
 * Etat : <monde>/frontlinemain/season.json.
 */
public final class Seasons {
    private Seasons() {
    }

    public static class State {
        public int number = 1;
        public long startDay;
        /** Fin prevue, affichee seulement (0 = non annoncee). */
        public long plannedEndDay;
    }

    private static State state = new State();
    private static java.nio.file.Path file;

    public static void load(MinecraftServer server) {
        file = Legacy.dir(server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion"), server.getWorldPath(LevelResource.ROOT).resolve("frontlinemain")).resolve("season.json");
        State s = null;
        if (java.nio.file.Files.exists(file)) {
            try (java.io.Reader r = java.nio.file.Files.newBufferedReader(file)) {
                s = Json.GSON.fromJson(r, State.class);
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] season.json illisible", e);
            }
        }
        if (s == null || s.startDay == 0) {
            s = new State();
            s.startDay = LocalDate.now().toEpochDay();
        }
        state = s;
        save();
    }

    private static void save() {
        if (file == null) {
            return;
        }
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            try (java.io.Writer w = java.nio.file.Files.newBufferedWriter(file)) {
                Json.GSON.toJson(state, w);
            }
        } catch (Exception e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde de season.json impossible", e);
        }
    }

    public static boolean enabled() {
        return BrConfig.get().seasons;
    }

    public static int number() {
        return state.number;
    }

    /** Annonce une date de fin (affichage seulement : le reset reste manuel). null = retirer. */
    public static void setPlannedEnd(LocalDate date) {
        state.plannedEndDay = date == null ? 0 : date.toEpochDay();
        save();
    }

    /** "Saison 2 - fin prevue le 2027-02-01 (12 j)" ou "Saison 2" ; "" sans saisons. */
    public static String label() {
        if (!enabled()) {
            return "";
        }
        if (state.plannedEndDay <= 0) {
            return "Saison " + state.number;
        }
        long d = Math.max(0, state.plannedEndDay - LocalDate.now().toEpochDay());
        return "Saison " + state.number + " - fin prevue le " + LocalDate.ofEpochDay(state.plannedEndDay)
                + " (" + d + " j)";
    }

    public static void end(MinecraftServer server) {
        BrConfig cfg = BrConfig.get();
        int n = state.number;
        int ranked = 0;
        for (StatsStore.PlayerStats p : StatsStore.all().values()) {
            boolean played = p.rankedMatches > 0 || p.rankedKills > 0 || p.rankedDeaths > 0;
            if (!played && p.seasonBest == null) {
                continue;
            }
            int best = Math.max(p.seasonBest == null ? 0 : p.seasonBest, Ranks.held(p));
            String rank = cfg.rankName(best);
            if (p.badges == null) {
                p.badges = new ArrayList<>();
            }
            p.badges.add("S" + n + " " + rank);
            String tierName = cfg.rankNames.get(cfg.rankTier(best));
            List<String> cmds = cfg.seasonRewards.get(tierName);
            if (cmds != null && p.name != null && !p.name.isEmpty()) {
                Grants.commands(server, cmds, p.name, Map.of("rank", rank));
            }
            ranked++;
        }
        StatsStore.resetRanked();
        StatsStore.save();
        state.number = n + 1;
        state.startDay = LocalDate.now().toEpochDay();
        state.plannedEndDay = 0;
        save();
        Chat.broadcast(server, Chat.Tag.SAISON, Chat.text("Fin de la saison " + n + " : " + ranked + " joueurs reçoivent leur badge. ")
                .append(Chat.hl(Chat.Tag.SAISON, "Saison " + state.number)).append(Chat.text(" lancée, tout le monde repart Bronze I.")));
        Rewards.syncRankAll(server);
    }
}
