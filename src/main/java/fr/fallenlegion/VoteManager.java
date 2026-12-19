package fr.fallenlegion;

import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.MapDefinition;
import fr.fallenlegion.mixin.GameSessionAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Vote de fin de match en deux temps, avec l'ecran de vote de codmatchmaking tel quel
 * (il n'affiche que des textes) :
 *  1. vote du MODE parmi ceux qu'au moins une carte libre peut accueillir ;
 *  2. vote de la CARTE parmi les cartes libres configurees pour ce mode ;
 *  puis la carte gagnante passe dans le mode gagnant et codmatchmaking y transfere les joueurs.
 * Les parties classees ne votent pas : RankedManager enchaine sur une carte et un mode au hasard.
 */
public final class VoteManager {
    private enum Phase { MODE, MAP }

    private static final class VoteState {
        Phase phase = Phase.MODE;
        FlMode mode;
    }

    private static final Map<GameSession, VoteState> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private VoteManager() {
    }

    private static GameSessionAccessor acc(GameSession s) {
        return (GameSessionAccessor) (Object) s;
    }

    /** @return true pour annuler startVoting d'origine */
    public static boolean onStartVoting(GameSession s) {
        if (SurvieLobby.onStartVoting(s)) {
            return true;
        }
        if (RankedManager.isRanked(s)) {
            return RankedManager.onMatchFinished(s);
        }
        if (!BrConfig.get().modeVote) {
            return false;
        }
        List<FlMode> modes = new ArrayList<>();
        for (FlMode m : FlMode.values()) {
            // La Survie se lance depuis son menu (Stats > SURVIE), pas au vote.
            if (m != FlMode.COOP && !MapModes.freeMapsFor(m, s).isEmpty()) {
                modes.add(m);
            }
        }
        if (modes.isEmpty()) {
            return false;
        }
        Collections.shuffle(modes);
        int max = BrConfig.get().maxVoteOptions;
        if (modes.size() > max) {
            modes = new ArrayList<>(modes.subList(0, max));
        }
        VoteState st = new VoteState();
        STATES.put(s, st);
        GameSessionAccessor a = acc(s);
        a.frontline$setState(MatchState.VOTING);
        if (modes.size() == 1) {
            // Un seul mode possible : on passe directement au vote de carte.
            if (!startMapPhase(s, st, modes.get(0))) {
                STATES.remove(s);
                return false;
            }
            return true;
        }
        List<String> entries = new ArrayList<>();
        for (FlMode m : modes) {
            entries.add(m.voteEntry());
        }
        a.frontline$setVotable(entries);
        a.frontline$getPlayerVotes().clear();
        a.frontline$setVotingTicks(BrConfig.get().modeVoteSeconds * 20);
        a.frontline$broadcastMessage(Component.literal("VOTE DU MODE DE JEU").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
        a.frontline$syncStateToAll();
        a.frontline$syncVoteStateToAll();
        return true;
    }

    private static boolean startMapPhase(GameSession s, VoteState st, FlMode mode) {
        List<MapDefinition> maps = MapModes.freeMapsFor(mode, s);
        if (maps.isEmpty()) {
            return false;
        }
        Collections.shuffle(maps);
        int max = BrConfig.get().maxVoteOptions;
        List<String> names = new ArrayList<>();
        for (MapDefinition def : maps) {
            if (names.size() >= max) {
                break;
            }
            names.add(def.getName().toLowerCase(Locale.ROOT));
        }
        st.phase = Phase.MAP;
        st.mode = mode;
        GameSessionAccessor a = acc(s);
        a.frontline$setVotable(names);
        a.frontline$getPlayerVotes().clear();
        // Une seule carte : rien a voter, on laisse juste 3 s pour lire le resultat.
        a.frontline$setVotingTicks(names.size() > 1 ? BrConfig.get().mapVoteSeconds * 20 : 60);
        a.frontline$broadcastMessage(Component.literal("Mode : ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(mode.displayName).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD))
                .append(Component.literal(names.size() > 1 ? ". Votez pour la carte !" : ". Carte : " + names.get(0))
                        .withStyle(ChatFormatting.GOLD)));
        a.frontline$syncStateToAll();
        a.frontline$syncVoteStateToAll();
        return true;
    }

    /** @return true pour annuler concludeVote d'origine (on relance un second vote) */
    public static boolean onConcludeVote(GameSession s) {
        VoteState st = STATES.get(s);
        if (st == null) {
            return false;
        }
        GameSessionAccessor a = acc(s);
        String winner = a.frontline$getVoteWinner();
        if (st.phase == Phase.MODE) {
            FlMode mode = FlMode.fromVoteEntry(winner);
            if (mode == null || !startMapPhase(s, st, mode)) {
                STATES.remove(s);
                a.frontline$broadcastMessage(Component.literal("Plus aucune carte libre pour ce mode. Retour au lobby.")
                        .withStyle(ChatFormatting.RED));
                a.frontline$resetMatch();
                return true;
            }
            return true;
        }

        // Phase carte : on passe la carte dans le mode choisi, puis codmatchmaking fait le transfert.
        STATES.remove(s);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (winner == null || server == null) {
            return false;
        }
        MapModes.apply(server, winner, st.mode);
        // Une seule entree, aucun vote : le tirage d'origine retombe forcement sur cette carte.
        List<String> only = new ArrayList<>();
        only.add(winner);
        a.frontline$setVotable(only);
        a.frontline$getPlayerVotes().clear();
        return false;
    }
}
