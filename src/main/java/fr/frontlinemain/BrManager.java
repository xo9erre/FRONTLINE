package fr.frontlinemain;

import com.codmatchmaking.config.TDMConfig;
import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.loadout.LoadoutManager;
import com.codmatchmaking.map.SpawnPoint;
import fr.frontlinemain.mixin.GameSessionAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Logique du Battle Royale. Appelee par GameSessionMixin (cycle de vie de la partie codmatchmaking)
 * et par les evenements Forge ci-dessous.
 */
public final class BrManager {
    private static final Map<GameSession, BrMatch> MATCHES = Collections.synchronizedMap(new WeakHashMap<>());
    /** Joueurs elimines a renvoyer au lobby au prochain tick serveur. */
    private static final Set<UUID> PENDING_LEAVE = ConcurrentHashMap.newKeySet();
    /** Joueurs partis en pleine partie : renvoyes au lobby a la reconnexion. */
    private static final Set<UUID> LOBBY_ON_LOGIN = ConcurrentHashMap.newKeySet();

    private BrManager() {
    }

    private static GameSessionAccessor acc(GameSession s) {
        return (GameSessionAccessor) (Object) s;
    }

    public static boolean isBrSession(GameSession s) {
        return s != null && s.isFFA() && !s.isGunGame() && BrMaps.isEnabled(s.getMapDefinition().getName());
    }

    public static BrMatch match(GameSession s) {
        return s == null ? null : MATCHES.get(s);
    }

    public static List<BrMatch> matches() {
        synchronized (MATCHES) {
            return new ArrayList<>(MATCHES.values());
        }
    }

    private static BrMatch matchOfAlive(UUID uuid) {
        synchronized (MATCHES) {
            for (BrMatch m : MATCHES.values()) {
                if (m.alive.contains(uuid)) {
                    return m;
                }
            }
        }
        return null;
    }

    private static ServerPlayer online(UUID uuid) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList().getPlayer(uuid);
    }

    private static String name(UUID uuid) {
        ServerPlayer p = online(uuid);
        return p != null ? p.getName().getString() : "???";
    }

    // ------------------------------------------------------------------ cycle de vie (mixins)

    public static void onStartMatchHead(GameSession s) {
        if (!isBrSession(s)) {
            return;
        }
        BrMatch m = new BrMatch(s);
        for (UUID uuid : s.getPlayerUUIDs()) {
            if (online(uuid) != null) {
                m.alive.add(uuid);
            }
        }
        m.startCount = m.alive.size();
        MATCHES.put(s, m);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            int n = BrChests.fill(server, BrMaps.get(m.mapName), server.overworld().getRandom());
            FrontlineMain.LOGGER.info("[frontlinemain] BR {} : {} joueurs, {} coffres remplis, zone {} blocs",
                    m.mapName, m.startCount, n, (int) m.startSize);
        }
    }

    public static void onStartMatchReturn(GameSession s) {
        BrMatch m = match(s);
        if (m == null) {
            return;
        }
        GameSessionAccessor a = acc(s);
        a.frontline$setRemainingTicks(BrConfig.get().matchTicks());
        a.frontline$broadcastMessage(Component.literal("BATTLE ROYALE ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(m.startCount + " joueurs. Fouille les coffres, reste dans la zone. Dernier en vie gagne.")
                        .withStyle(ChatFormatting.YELLOW)));
        a.frontline$syncStateToAll();
    }

    /** @return true pour annuler la reapparition normale de codmatchmaking */
    public static boolean onRespawn(GameSession s, ServerPlayer player) {
        BrMatch m = match(s);
        if (m == null) {
            return false;
        }
        UUID uuid = player.getUUID();
        if (m.alive.contains(uuid) && !m.kitted.contains(uuid)) {
            spawn(m, player);
            BrKit.giveKit(player);
            m.kitted.add(uuid);
            m.sendBorder(player);
            return true;
        }
        // Deja equipe = il est mort : pas de reapparition en BR.
        if (m.alive.contains(uuid)) {
            eliminate(m, player, null, "est mort");
        }
        PENDING_LEAVE.add(uuid);
        return true;
    }

    private static void spawn(BrMatch m, ServerPlayer player) {
        List<SpawnPoint> spawns = m.session.getMapDefinition().getSoloSpawns();
        if (spawns.isEmpty() || player.getServer() == null) {
            return;
        }
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < spawns.size(); i++) {
            if (!m.usedSpawns.contains(i)) {
                free.add(i);
            }
        }
        int idx;
        if (free.isEmpty()) {
            idx = player.getRandom().nextInt(spawns.size());
        } else {
            idx = free.get(player.getRandom().nextInt(free.size()));
            m.usedSpawns.add(idx);
        }
        spawns.get(idx).teleportPlayer(player, player.getServer());
    }

    public static void onSessionTick(GameSession s, MinecraftServer server) {
        BrMatch m = match(s);
        if (m == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        m.ticks++;
        if (m.ticks % 20 == 0) {
            BrRarity.markChests(server, BrMaps.get(m.mapName));
        }

        // Joueurs sortis de la session (/leave, deconnexion) = elimines.
        Set<UUID> inSession = new HashSet<>(s.getPlayerUUIDs());
        for (UUID uuid : new ArrayList<>(m.alive)) {
            if (!inSession.contains(uuid) || online(uuid) == null) {
                m.alive.remove(uuid);
                m.lastEliminated = uuid;
                acc(s).frontline$broadcastMessage(Component.literal(name(uuid) + " a quitte la partie. " + m.alive.size() + " en vie.")
                        .withStyle(ChatFormatting.GRAY));
            }
        }

        int threshold = m.startCount >= 2 ? 1 : 0;
        if (m.alive.size() <= threshold) {
            acc(s).frontline$endMatch();
            return;
        }

        String announce = m.tickZone();
        boolean resend = announce != null || m.ticks % 200 == 0;
        if (announce != null) {
            acc(s).frontline$broadcastMessage(Component.literal(announce).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        }

        boolean second = m.ticks % 20 == 0;
        for (UUID uuid : new ArrayList<>(m.alive)) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null) {
                continue;
            }
            if (resend) {
                m.sendBorder(p);
            }
            if (second) {
                boolean outside = m.isOutside(p);
                if (outside && p.isAlive()) {
                    p.hurt(p.damageSources().outOfBorder(), m.damagePerSecond());
                }
                if (BrConfig.get().actionBar) {
                    Component bar = Component.literal("EN VIE " + m.alive.size()).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
                            .append(Component.literal("  |  ZONE : " + m.zoneStatus()).withStyle(ChatFormatting.WHITE));
                    if (outside) {
                        bar = bar.copy().append(Component.literal("  HORS ZONE !").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                    }
                    p.displayClientMessage(bar, true);
                }
            }
        }
    }

    /** @return true si on a gere la fin (BR), false pour laisser codmatchmaking faire */
    public static boolean onEndMatch(GameSession s) {
        BrMatch m = MATCHES.remove(s);
        if (m == null) {
            return false;
        }
        GameSessionAccessor a = acc(s);
        a.frontline$setState(MatchState.ENDED);
        a.frontline$setEndDelayTicks(TDMConfig.END_DELAY_TICKS.get());

        UUID winner = null;
        if (m.alive.size() == 1) {
            winner = m.alive.iterator().next();
        } else if (m.alive.size() > 1) {
            // Fin au chrono : le survivant avec le plus de kills.
            int best = -1;
            for (UUID uuid : m.alive) {
                int k = m.kills.getOrDefault(uuid, 0);
                if (k > best) {
                    best = k;
                    winner = uuid;
                }
            }
        }
        if (winner != null) {
            ServerPlayer wp = online(winner);
            Challenges.progress(wp, Challenges.Type.BR_WINS, 1);
            Challenges.progress(wp, Challenges.Type.WINS, 1);
            a.frontline$broadcastMessage(Component.literal("TOP 1 ! ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal(name(winner)).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                    .append(Component.literal(" remporte le Battle Royale (" + m.kills.getOrDefault(winner, 0) + " kills)")
                            .withStyle(ChatFormatting.GOLD)));
        } else {
            a.frontline$broadcastMessage(Component.literal("FIN DE PARTIE : aucun survivant.").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }

        for (UUID uuid : s.getPlayerUUIDs()) {
            ServerPlayer p = online(uuid);
            if (p != null) {
                BrKit.strip(p);
                LoadoutManager.clearInventory(p);
                BrMatch.resetBorder(p);
            }
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            BrChests.clear(server, BrMaps.get(m.mapName));
        }
        a.frontline$syncStateToAll();
        a.frontline$syncScoreboardToAll();
        return true;
    }

    private static void eliminate(BrMatch m, ServerPlayer victim, ServerPlayer killer, String how) {
        UUID uuid = victim.getUUID();
        if (!m.alive.remove(uuid)) {
            return;
        }
        m.lastEliminated = uuid;
        int place = m.alive.size() + 1;
        GameSessionAccessor a = acc(m.session);
        Component msg;
        if (killer != null && !killer.getUUID().equals(uuid) && m.session.getPlayerUUIDs().contains(killer.getUUID())) {
            m.kills.merge(killer.getUUID(), 1, Integer::sum);
            a.frontline$getPlayerKills().merge(killer.getUUID(), 1, Integer::sum);
            msg = Component.literal(victim.getName().getString()).withStyle(ChatFormatting.RED)
                    .append(Component.literal(" elimine par ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(killer.getName().getString()).withStyle(ChatFormatting.YELLOW));
            killer.displayClientMessage(Component.literal("ELIMINATION").withStyle(ChatFormatting.RED, ChatFormatting.BOLD), true);
        } else {
            msg = Component.literal(victim.getName().getString() + " " + how).withStyle(ChatFormatting.RED);
        }
        a.frontline$broadcastMessage(msg.copy().append(Component.literal(" - " + m.alive.size() + " en vie").withStyle(ChatFormatting.GRAY)));
        victim.sendSystemMessage(Component.literal("Tu termines #" + place + " sur " + m.startCount).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        a.frontline$syncScoreboardToAll();
    }

    // ------------------------------------------------------------------ evenements Forge

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        BrMatch m = matchOfAlive(victim.getUUID());
        if (m == null || m.session.getState() != MatchState.PLAYING) {
            return;
        }
        BrKit.strip(victim);
        if (BrConfig.get().dropLootOnDeath && victim.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            victim.getInventory().dropAll();
        }
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k ? k : null;
        eliminate(m, victim, killer, "est mort");
    }

    /** Nos objets marques ne tombent jamais au sol (ni sur un cadavre). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof ServerPlayer) {
            event.getDrops().removeIf(e -> BrKit.isTagged(e.getItem()));
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (BrKit.isTagged(event.getEntity().getItem())) {
            event.setCanceled(true);
        }
    }

    /**
     * Les cases verrouillees sont des barrieres : sans ca, un joueur pourrait les poser
     * (et la case se reremplit a chaque tick).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (BrKit.isLock(event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (BrKit.isLock(event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (BrKit.isLock(event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    /** LOWEST : passe apres codmatchmaking, qui remet la faim a fond a chaque tick. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        BrMatch m = matchOfAlive(p.getUUID());
        if (m == null || !m.kitted.contains(p.getUUID()) || m.session.getState() != MatchState.PLAYING) {
            return;
        }
        BrKit.enforce(p);
        if (BrConfig.get().disableNaturalRegen) {
            // 17 < 18 : pas de regeneration naturelle, mais le sprint reste possible.
            p.getFoodData().setFoodLevel(17);
            p.getFoodData().setSaturation(0.0F);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING_LEAVE.isEmpty()) {
            return;
        }
        for (UUID uuid : new ArrayList<>(PENDING_LEAVE)) {
            PENDING_LEAVE.remove(uuid);
            ServerPlayer p = online(uuid);
            if (p == null) {
                continue;
            }
            BrKit.strip(p);
            GameManager gm = GameManager.getInstance();
            if (gm.isPlayerInGame(uuid)) {
                gm.leaveGame(p);
            } else {
                gm.teleportToLobby(p);
            }
            BrMatch.resetBorder(p);
            p.sendSystemMessage(Component.literal("Elimine : retour au lobby. Rejoue avec /play quand la partie est finie.")
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        BrMatch m = matchOfAlive(p.getUUID());
        if (m == null) {
            return;
        }
        BrKit.strip(p);
        // Son butin reste dans la partie.
        p.getInventory().dropAll();
        eliminate(m, p, null, "s'est deconnecte");
        LOBBY_ON_LOGIN.add(p.getUUID());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        // Securite (crash serveur en pleine partie) : jamais de barrieres/caisse BR hors partie.
        BrKit.strip(p);
        if (LOBBY_ON_LOGIN.remove(p.getUUID())) {
            GameManager.getInstance().teleportToLobby(p);
        }
    }
}
