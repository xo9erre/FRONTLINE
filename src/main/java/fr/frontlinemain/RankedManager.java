package fr.frontlinemain;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import fr.frontlinemain.mixin.GameSessionAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * Parties classees : carte libre au hasard + mode au hasard parmi ceux qu'elle accueille.
 * Points : rankedKillPoints par kill, rankedDeathPoints par mort, uniquement dans une partie classee.
 * En fin de partie, pas de vote : on enchaine sur une nouvelle carte/mode au hasard.
 */
public final class RankedManager {
    private static final Set<GameSession> RANKED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final ThreadLocal<Boolean> JOINING = ThreadLocal.withInitial(() -> false);

    private RankedManager() {
    }

    public static boolean isRanked(GameSession s) {
        return s != null && RANKED.contains(s);
    }

    public static boolean isJoiningRanked() {
        return JOINING.get();
    }

    private record Pick(MapDefinition map, FlMode mode) {
    }

    /** Couple (carte libre, mode accueilli) tire au hasard ; {@code except} compte comme libre. */
    private static Pick pick(GameSession except, RandomSource random) {
        List<Pick> all = new ArrayList<>();
        for (MapDefinition def : MapRegistry.getInstance().getAllMaps()) {
            if (!MapModes.isFree(def, except)) {
                continue;
            }
            for (FlMode m : FlMode.values()) {
                // Infecte : pas de points ranked (un infecte n'a qu'un couteau, les kills ne sont pas comparables).
                if (m != FlMode.INFECTED && MapModes.canHost(def, m)) {
                    all.add(new Pick(def, m));
                }
            }
        }
        if (all.isEmpty()) {
            return null;
        }
        // Tirage en deux temps (mode puis carte) pour ne pas favoriser les modes presents sur beaucoup de cartes.
        List<FlMode> modes = new ArrayList<>();
        for (Pick p : all) {
            if (!modes.contains(p.mode())) {
                modes.add(p.mode());
            }
        }
        FlMode mode = modes.get(random.nextInt(modes.size()));
        List<Pick> ofMode = all.stream().filter(p -> p.mode() == mode).toList();
        return ofMode.get(random.nextInt(ofMode.size()));
    }

    private static GameManager.JoinResult join(ServerPlayer player, String map) {
        JOINING.set(true);
        try {
            return GameManager.getInstance().joinGame(player, map);
        } finally {
            JOINING.set(false);
        }
    }

    /** /ranked ou bouton RANKED du menu. */
    public static void joinRanked(ServerPlayer player) {
        GameManager gm = GameManager.getInstance();
        if (gm.isPlayerInGame(player.getUUID())) {
            player.sendSystemMessage(Component.literal("Tu es deja dans une partie (/leave pour en sortir).").withStyle(ChatFormatting.RED));
            return;
        }
        // 1. Une partie classee qui attend des joueurs ?
        synchronized (RANKED) {
            for (GameSession s : new ArrayList<>(RANKED)) {
                String map = s.getMapDefinition().getName();
                if (gm.getSession(map) == s
                        && (s.getState() == MatchState.WAITING || s.getState() == MatchState.COUNTDOWN)
                        && s.getPlayerCount() < s.getMapDefinition().getMaxPlayers()) {
                    if (join(player, map) == GameManager.JoinResult.SUCCESS) {
                        player.sendSystemMessage(Component.literal("Partie classee : " + map + " ("
                                + MapModes.current(s.getMapDefinition()).displayName + ")").withStyle(ChatFormatting.GOLD));
                        return;
                    }
                }
            }
        }
        // 2. Sinon on en ouvre une.
        MinecraftServer server = player.getServer();
        Pick p = server == null ? null : pick(null, player.getRandom());
        if (p == null) {
            player.sendSystemMessage(Component.literal("Aucune carte libre pour une partie classee.").withStyle(ChatFormatting.RED));
            return;
        }
        String map = p.map().getName();
        MapModes.apply(server, map, p.mode());
        GameManager.JoinResult r = join(player, map);
        if (r != GameManager.JoinResult.SUCCESS) {
            player.sendSystemMessage(Component.literal("Impossible d'ouvrir la partie classee (" + r + ").").withStyle(ChatFormatting.RED));
            return;
        }
        RANKED.add(gm.getSession(map));
        server.getPlayerList().broadcastSystemMessage(Component.literal("[RANKED] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(player.getName().getString() + " ouvre une partie classee : " + map + " ("
                        + p.mode().displayName + "). Rejoins avec /ranked").withStyle(ChatFormatting.YELLOW)), false);
    }

    /**
     * Fin d'une partie classee (au moment ou codmatchmaking lancerait le vote).
     * @return true : vote d'origine annule
     */
    public static boolean onMatchFinished(GameSession s) {
        GameSessionAccessor a = (GameSessionAccessor) (Object) s;
        Set<UUID> players = new HashSet<>(s.getPlayerUUIDs());
        for (UUID uuid : players) {
            StatsStore.get(uuid, null).rankedMatches++;
        }
        StatsStore.markDirty();
        RANKED.remove(s);

        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        Pick p = server == null || players.isEmpty() ? null : pick(s, server.overworld().getRandom());
        if (p == null) {
            a.frontline$broadcastMessage(Component.literal("Aucune carte libre : fin de la session classee.").withStyle(ChatFormatting.RED));
            a.frontline$resetMatch();
            return true;
        }
        String map = p.map().getName();
        MapModes.apply(server, map, p.mode());
        a.frontline$broadcastMessage(Component.literal("[RANKED] Partie suivante : ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(map + " - " + p.mode().displayName).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)));
        GameManager gm = GameManager.getInstance();
        gm.transitionPlayers(players, s.getMapDefinition().getName(), map);
        GameSession next = gm.getSession(map);
        if (next != null) {
            RANKED.add(next);
        }
        a.frontline$setShouldRemove(true);
        return true;
    }

    /** Applique les points d'un kill / d'une mort dans une partie classee. */
    public static void onKill(ServerPlayer killer, ServerPlayer victim) {
        BrConfig c = BrConfig.get();
        if (killer != null) {
            StatsStore.PlayerStats k = StatsStore.get(killer.getUUID(), killer.getName().getString());
            k.rankedKills++;
            int[] r = Ranks.apply(k, Math.max(c.rankedMinPoints, k.points + c.rankedKillPoints));
            killer.displayClientMessage(Component.literal("+" + c.rankedKillPoints + " RP").withStyle(ChatFormatting.GOLD), true);
            if (r[1] > r[0]) {
                killer.sendSystemMessage(Component.literal("PROMOTION : " + c.rankName(r[1]).toUpperCase(java.util.Locale.ROOT))
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                Rewards.announceUnlocked(killer, r[0], r[1]);
                Crates.onPromotion(killer, r[0], r[1]);
            }
        }
        StatsStore.PlayerStats v = StatsStore.get(victim.getUUID(), victim.getName().getString());
        v.rankedDeaths++;
        int[] r = Ranks.apply(v, Math.max(c.rankedMinPoints, v.points + c.rankedDeathPoints));
        if (r[1] < r[0]) {
            victim.sendSystemMessage(Component.literal("Retrograde : " + c.rankName(r[1])
                    + " (les recompenses au-dessus ne sont plus equipables)").withStyle(ChatFormatting.RED));
        }
        StatsStore.markDirty();
        // Le classement a pu bouger : rangs et positions de tout le monde a jour (recompenses "top").
        Rewards.syncRankAll(victim.getServer());
    }
}
