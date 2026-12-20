package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CPlay;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Menu PLAY (remplace la liste de cartes de codmatchmaking) : le joueur choisit un mode puis une carte.
 * Carte libre : on la passe dans ce mode puis on y entre. Carte occupee : on rejoint la partie telle quelle.
 * La Survie (menu SURVIE) et les parties classees ne passent pas par ici.
 */
public final class PlayMenu {
    private PlayMenu() {
    }

    /** Modes proposes en haut du menu, dans cet ordre. */
    static final FlMode[] MODES = {FlMode.TDM, FlMode.FFA, FlMode.DOMINATION, FlMode.ELIMINATION, FlMode.GUNGAME_FFA,
            FlMode.GUNGAME_TEAM, FlMode.INFECTED, FlMode.BR};

    public static void handle(ServerPlayer p, String action, String map, String mode) {
        switch (action) {
            case "open" -> send(p, "", false);
            case "join" -> join(p, map, FlMode.parse(mode));
            case "quick" -> quick(p, FlMode.parse(mode));
            default -> {
            }
        }
    }

    private static String state(GameSession s) {
        if (s == null) {
            return "";
        }
        return switch (s.getState()) {
            case WAITING -> "en attente";
            case COUNTDOWN -> "départ imminent";
            case PLAYING -> "en cours";
            case ENDED, VOTING -> "fin de partie";
        };
    }

    private static boolean joinable(GameSession s, MapDefinition def) {
        if (s == null) {
            return true;
        }
        if (RankedManager.isRanked(s) || CoopManager.isCoopMap(s)) {
            return false;
        }
        return s.getState() != MatchState.ENDED && s.getState() != MatchState.VOTING && s.getPlayerCount() < def.getMaxPlayers();
    }

    public static void send(ServerPlayer p, String message, boolean close) {
        S2CPlay msg = new S2CPlay();
        for (FlMode m : MODES) {
            msg.modes.add(new S2CPlay.Mode(m.name(), m.displayName));
        }
        GameManager gm = GameManager.getInstance();
        for (MapDefinition def : MapRegistry.getInstance().getAllMaps()) {
            if (!def.hasValidSpawns()) {
                continue;
            }
            GameSession s = gm.getSession(def.getName());
            int players = s == null ? 0 : s.getPlayerCount();
            boolean free = MapModes.isFree(def, null);
            FlMode cur = MapModes.current(def);
            List<String> modes = new ArrayList<>();
            for (FlMode m : MODES) {
                if (MapModes.canHost(def, m)) {
                    modes.add(m.name());
                }
            }
            boolean ranked = s != null && RankedManager.isRanked(s);
            boolean coop = s != null && CoopManager.isCoopMap(s) && players > 0;
            int secs = s == null || s.getState() != MatchState.PLAYING ? -1 : s.getRemainingTicks() / 20;
            msg.maps.add(new S2CPlay.MapRow(def.getName(), players, def.getMaxPlayers(), state(s), cur.name(), modes, free,
                    joinable(s, def), ranked ? "ranked" : coop ? "survie" : "", secs));
        }
        msg.message = message;
        msg.close = close;
        FlNetwork.sendTo(p, msg);
    }

    /**
     * Partie rapide : entre dans un match deja lance. Priorite aux matchs en cours, puis au mode choisi en haut,
     * puis au plus de joueurs.
     */
    private static void quick(ServerPlayer p, FlMode prefer) {
        GameManager gm = GameManager.getInstance();
        MapDefinition best = null;
        int bestScore = Integer.MIN_VALUE;
        for (MapDefinition def : MapRegistry.getInstance().getAllMaps()) {
            GameSession s = gm.getSession(def.getName());
            if (s == null || s.getPlayerCount() == 0 || !def.hasValidSpawns() || !joinable(s, def)) {
                continue;
            }
            int score = (s.getState() == MatchState.PLAYING ? 1000 : s.getState() == MatchState.COUNTDOWN ? 500 : 0)
                    + (prefer != null && MapModes.current(def) == prefer ? 200 : 0) + s.getPlayerCount();
            if (score > bestScore) {
                bestScore = score;
                best = def;
            }
        }
        if (best == null) {
            send(p, "Aucune partie en cours à rejoindre : choisis un mode et une carte.", false);
            return;
        }
        join(p, best.getName(), MapModes.current(best));
    }

    private static void join(ServerPlayer p, String map, FlMode mode) {
        GameManager gm = GameManager.getInstance();
        MapDefinition def = MapRegistry.getInstance().getMap(map);
        if (def == null) {
            send(p, "Carte introuvable.", false);
            return;
        }
        if (gm.isPlayerInGame(p.getUUID())) {
            send(p, "Tu es déjà dans une partie : quitte-la d'abord.", false);
            return;
        }
        GameSession s = gm.getSession(def.getName());
        if (!joinable(s, def)) {
            send(p, "Impossible de rejoindre cette partie.", false);
            return;
        }
        if (MapModes.isFree(def, null)) {
            if (mode == null || mode == FlMode.COOP || !MapModes.canHost(def, mode)) {
                send(p, "Cette carte ne peut pas accueillir ce mode.", false);
                return;
            }
            if (!MapModes.apply(p.server, def.getName(), mode)) {
                send(p, "Le mode n'a pas pu être appliqué à la carte.", false);
                return;
            }
        }
        GameManager.JoinResult r = gm.joinGame(p, def.getName());
        if (r != GameManager.JoinResult.SUCCESS) {
            send(p, switch (r) {
                case FULL -> "Partie pleine.";
                case MATCH_ENDING -> "La partie se termine, réessaie dans un instant.";
                case NO_SPAWNS -> "Carte sans points d'apparition.";
                default -> "Impossible de rejoindre (" + r.name() + ").";
            }, false);
            return;
        }
        FlMode now = MapModes.current(def);
        p.sendSystemMessage(Component.literal("Tu rejoins " + def.getName() + " en " + now.displayName + ".").withStyle(ChatFormatting.GREEN));
        send(p, "", true);
    }
}
