package fr.fallenlegion.core.elim;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import fr.fallenlegion.core.LrBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Mode "manches a elimination" (TDM en plusieurs manches) pour COD Matchmaking.
 *
 * - Une map dont le nom commence par "elim" (reglable) utilise ce mode.
 * - Une mort = elimine jusqu'a la fin de la manche : le joueur est envoye au lobby, sans arme.
 * - La manche se termine quand une equipe n'a plus aucun joueur en vie (ou au chrono : l'equipe avec le plus
 *   de survivants gagne).
 * - Le score affiche (rouge/bleu) = manches gagnees. La premiere equipe a 2 manches gagne (3 manches max).
 *
 * Tout passe par reflexion sur GameSession : aucun acces direct aux classes du mod.
 */
public final class RoundManager {

    private static final class State {
        boolean active;
        boolean matchOver;
        boolean finishing;
        int round = 1;
        int roundsPlayed;
        int redWins;
        int blueWins;
        int betweenTicks;
        int startRed;
        int startBlue;
        final Set<UUID> participants = new HashSet<>();
        final Set<UUID> eliminated = new HashSet<>();
    }

    private static final Map<Object, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private RoundManager() {}

    // ------------------------------------------------------------------ hooks (appeles par le mixin)

    /** Debut de match : si la map est une map "elim", on demarre la manche 1. */
    public static void onStartMatch(Object session) {
        try {
            ElimConfig.load();
            if (!isElimMap(session)) {
                return;
            }
            State st = new State();
            st.round = 1;
            beginRound(session, st, false);
            STATES.put(session, st);
            LrBridge.LOGGER.info("[FallenLegion] Mode manches a elimination demarre ({} manches max, {} pour gagner).",
                    ElimConfig.maxRounds, ElimConfig.roundsToWin);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onStartMatch : {}", String.valueOf(t));
        }
    }

    /** Remplace recordKill : pas de score par kill, seulement kills/streak/soin (le score = manches). Renvoie true = annuler l'original. */
    @SuppressWarnings("unchecked")
    public static boolean onKill(Object session, ServerPlayer killer) {
        State st = STATES.get(session);
        if (st == null) {
            return false;
        }
        try {
            if (!isPlaying(session) || killer == null) {
                return true;
            }
            UUID id = killer.getUUID();
            Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
            if (teams.get(id) == null) {
                return true;
            }
            ((Map<UUID, Integer>) getField(session, "playerKills")).merge(id, 1, Integer::sum);
            ((Map<UUID, Integer>) getField(session, "playerKillStreaks")).merge(id, 1, Integer::sum);
            killer.setHealth(killer.getMaxHealth());
            killer.displayClientMessage(Component.literal("+1 KILL").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD), true);
            call(session, "syncScoreboardToAll");
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onKill : {}", String.valueOf(t));
        }
        return true;
    }

    /** Apres recordDeath : le joueur est elimine pour la manche. */
    @SuppressWarnings("unchecked")
    public static void onDeath(Object session, UUID victim) {
        State st = STATES.get(session);
        if (st == null || victim == null) {
            return;
        }
        try {
            if (!st.active || !isPlaying(session)) {
                return;
            }
            Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
            if (teams.get(victim) != null && st.participants.contains(victim)) {
                st.eliminated.add(victim);
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onDeath : {}", String.valueOf(t));
        }
    }

    /** Remplace respawnWithLoadout pour les elimines / joueurs arrives en cours de manche. Renvoie true = annuler l'original. */
    public static boolean onRespawn(Object session, ServerPlayer player) {
        State st = STATES.get(session);
        if (st == null || player == null || st.matchOver || !st.active) {
            return false;
        }
        try {
            UUID id = player.getUUID();
            boolean out = st.eliminated.contains(id) || !st.participants.contains(id);
            if (!out) {
                return false;
            }
            st.eliminated.add(id);
            sendOut(player);
            return true;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onRespawn : {}", String.valueOf(t));
            return false;
        }
    }

    /** Chaque tick (apres le tick original) : fin de manche, pause entre manches. */
    @SuppressWarnings("unchecked")
    public static void onTick(Object session, MinecraftServer server) {
        State st = STATES.get(session);
        if (st == null || st.matchOver) {
            return;
        }
        try {
            if (!isPlaying(session)) {
                return;
            }
            if (!st.active) {
                st.betweenTicks--;
                if (st.betweenTicks <= 0) {
                    st.round++;
                    beginRound(session, st, true);
                }
                return;
            }
            if (st.startRed <= 0 || st.startBlue <= 0) {
                return;
            }
            int[] alive = alive(session, st);
            if (alive[0] == 0 && alive[1] == 0) {
                endRound(session, st, null);
            } else if (alive[0] == 0) {
                endRound(session, st, "BLUE");
            } else if (alive[1] == 0) {
                endRound(session, st, "RED");
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onTick : {}", String.valueOf(t));
        }
    }

    /** Intercepte endMatch quand c'est juste le chrono de la manche. Renvoie true = annuler l'original. */
    public static boolean onEndMatch(Object session) {
        State st = STATES.get(session);
        if (st == null || st.finishing || st.matchOver) {
            return false;
        }
        try {
            int remaining = getInt(session, "remainingTicks");
            if (remaining > 0) {
                return false; // fin demandee par un admin (forceEnd) : on laisse faire
            }
            if (!st.active) {
                setInt(session, "remainingTicks", roundTicks(session));
                return true;
            }
            int[] alive = alive(session, st);
            String winner = alive[0] > alive[1] ? "RED" : (alive[1] > alive[0] ? "BLUE" : null);
            say(session, "Temps ecoule !", ChatFormatting.YELLOW);
            endRound(session, st, winner);
            return true;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] onEndMatch : {}", String.valueOf(t));
            return false;
        }
    }

    // ------------------------------------------------------------------ logique de manche

    @SuppressWarnings("unchecked")
    private static void beginRound(Object session, State st, boolean respawnEveryone) throws Exception {
        Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
        st.eliminated.clear();
        st.participants.clear();
        st.participants.addAll(teams.keySet());
        st.startRed = 0;
        st.startBlue = 0;
        for (UUID id : st.participants) {
            if ("RED".equals(teamName(teams.get(id)))) {
                st.startRed++;
            } else {
                st.startBlue++;
            }
        }
        st.active = true;
        setInt(session, "remainingTicks", roundTicks(session));
        if (respawnEveryone) {
            say(session, "MANCHE " + st.round + "/" + ElimConfig.maxRounds + " - GO !", ChatFormatting.GREEN);
            Method respawn = findMethod(session.getClass(), "respawnWithLoadout");
            for (UUID id : st.participants) {
                Object online = call(session, "getOnlinePlayer", id);
                if (!(online instanceof ServerPlayer player) || !isAlive(player)) {
                    continue; // un joueur encore sur l'ecran de mort sera replace quand il reapparait
                }
                player.setHealth(player.getMaxHealth());
                respawn.invoke(session, player, player.getServer());
            }
            call(session, "syncStateToAll");
            call(session, "syncScoreboardToAll");
        } else {
            say(session, "MANCHE 1/" + ElimConfig.maxRounds + " - elimination : une mort = hors jeu jusqu'a la fin de la manche. "
                    + ElimConfig.roundsToWin + " manches pour gagner.", ChatFormatting.GOLD);
        }
    }

    private static void endRound(Object session, State st, String winner) throws Exception {
        st.active = false;
        st.roundsPlayed++;
        if ("RED".equals(winner)) {
            st.redWins++;
        } else if ("BLUE".equals(winner)) {
            st.blueWins++;
        }
        setInt(session, "redScore", st.redWins);
        setInt(session, "blueScore", st.blueWins);
        setInt(session, "remainingTicks", roundTicks(session));
        String label = winner == null ? "Manche nulle !" : ("RED".equals(winner) ? "ROUGE" : "BLEU") + " remporte la manche !";
        ChatFormatting color = winner == null ? ChatFormatting.YELLOW : ("RED".equals(winner) ? ChatFormatting.RED : ChatFormatting.BLUE);
        say(session, "MANCHE " + st.round + " : " + label + "  (Rouge " + st.redWins + " - " + st.blueWins + " Bleu)", color);
        call(session, "syncStateToAll");
        call(session, "syncScoreboardToAll");

        boolean over = st.redWins >= ElimConfig.roundsToWin || st.blueWins >= ElimConfig.roundsToWin
                || st.roundsPlayed >= ElimConfig.maxRounds;
        if (over) {
            st.matchOver = true;
            st.finishing = true;
            try {
                call(session, "endMatch");
            } finally {
                st.finishing = false;
            }
        } else {
            st.betweenTicks = ElimConfig.betweenRoundsSeconds * 20;
            say(session, "Prochaine manche dans " + ElimConfig.betweenRoundsSeconds + " secondes...", ChatFormatting.GRAY);
        }
    }

    @SuppressWarnings("unchecked")
    private static int[] alive(Object session, State st) throws Exception {
        Map<UUID, Object> teams = (Map<UUID, Object>) getField(session, "playerTeams");
        int red = 0;
        int blue = 0;
        for (UUID id : st.participants) {
            Object team = teams.get(id);
            if (team == null || st.eliminated.contains(id)) {
                continue;
            }
            if ("RED".equals(teamName(team))) {
                red++;
            } else {
                blue++;
            }
        }
        return new int[]{red, blue};
    }

    private static void sendOut(ServerPlayer player) {
        try {
            ClassLoader cl = RoundManager.class.getClassLoader();
            Class<?> loadoutManager = Class.forName("com.codmatchmaking.loadout.LoadoutManager", true, cl);
            loadoutManager.getMethod("clearInventory", ServerPlayer.class).invoke(null, player);
            Class<?> gameManager = Class.forName("com.codmatchmaking.game.GameManager", true, cl);
            Object gm = gameManager.getMethod("getInstance").invoke(null);
            gameManager.getMethod("teleportToLobby", ServerPlayer.class).invoke(gm, player);
            fr.fallenlegion.Chat.send(player, fr.fallenlegion.Chat.Tag.FL, fr.fallenlegion.Chat.text("Éliminé, tu reviens à la prochaine manche."));
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Impossible d'envoyer le joueur hors jeu : {}", String.valueOf(t));
        }
    }

    // ------------------------------------------------------------------ utilitaires (reflexion)

    private static boolean isElimMap(Object session) throws Exception {
        Object mapDef = call(session, "getMapDefinition");
        Object name = call(mapDef, "getName");
        if (name == null) {
            return false;
        }
        return fr.fallenlegion.core.ModeStore.ELIMINATION.equals(fr.fallenlegion.core.ModeStore.effective(String.valueOf(name)));
    }

    private static int roundTicks(Object session) throws Exception {
        Object mapDef = call(session, "getMapDefinition");
        return ((Number) call(mapDef, "getTimerSeconds")).intValue() * 20;
    }

    private static boolean isPlaying(Object session) throws Exception {
        Object state = getField(session, "state");
        return state instanceof Enum<?> e && "PLAYING".equals(e.name());
    }

    private static String teamName(Object team) {
        return team instanceof Enum<?> e ? e.name() : String.valueOf(team);
    }

    private static boolean isAlive(ServerPlayer player) {
        try {
            Method m = player.getClass().getMethod("m_6084_");
            return (Boolean) m.invoke(player);
        } catch (Throwable t) {
            return true;
        }
    }

    private static void say(Object session, String text, ChatFormatting color) throws Exception {
        call(session, "broadcastMessage", Component.literal(text).withStyle(color));
    }

    private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // on remonte la hierarchie
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object getField(Object o, String name) throws Exception {
        return findField(o.getClass(), name).get(o);
    }

    private static int getInt(Object o, String name) throws Exception {
        return findField(o.getClass(), name).getInt(o);
    }

    private static void setInt(Object o, String name, int v) throws Exception {
        findField(o.getClass(), name).setInt(o, v);
    }

    private static Method findMethod(Class<?> c, String name) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        return findMethod(o.getClass(), name).invoke(o, args);
    }
}
