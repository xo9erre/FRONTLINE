package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.loadout.LoadoutManager;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.fallenlegion.mixin.GameSessionAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Mode Infecte, sur une carte FFA marquee "infected" (vote de mode ou /fl modes <carte> set infecte).
 *
 * Debut : 1 infecte pour {@code infectedRatio} joueurs (au moins 1), les autres survivent avec leur classe.
 * Un survivant tue devient infecte (couteau seul, plus rapide). Les infectes reapparaissent infectes.
 * Fin : plus aucun survivant = victoire des infectes ; fin du chrono = victoire des survivants restants.
 * Pas de tir ami entre survivants ni entre infectes. Le dernier survivant brille (visible a travers les murs).
 */
public final class InfectedManager {
    private static final Map<GameSession, Match> MATCHES = Collections.synchronizedMap(new WeakHashMap<>());

    private InfectedManager() {
    }

    static final class Match {
        final Set<UUID> survivors = new HashSet<>();
        final Set<UUID> infected = new HashSet<>();
        boolean lastAnnounced;
        int ticks;
    }

    private static GameSessionAccessor acc(GameSession s) {
        return (GameSessionAccessor) (Object) s;
    }

    public static boolean isInfectedMap(GameSession s) {
        return s != null && s.getMapDefinition() != null && BrMaps.isInfected(s.getMapDefinition().getName());
    }

    public static boolean isActive(GameSession s) {
        return s != null && MATCHES.containsKey(s);
    }

    /** Camp d'une entite dans une partie Infecte : bot (son etat) ou joueur (liste des infectes). */
    public static boolean isInfected(GameSession s, net.minecraft.world.entity.Entity e) {
        if (e instanceof BotEntity b) {
            return Bots.isInfected(b);
        }
        Match m = MATCHES.get(s);
        return m != null && m.infected.contains(e.getUUID());
    }

    private static int survivorBots(GameSession s) {
        int n = 0;
        for (BotEntity b : Bots.botsOf(s)) {
            if (!Bots.isInfected(b)) {
                n++;
            }
        }
        return n;
    }

    private static int survivorsLeft(GameSession s, Match m) {
        return m.survivors.size() + survivorBots(s);
    }

    private static ServerPlayer online(UUID uuid) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList().getPlayer(uuid);
    }

    private static String name(UUID uuid) {
        ServerPlayer p = online(uuid);
        return p != null ? p.getName().getString() : "?";
    }

    // ------------------------------------------------------------------ cycle de partie

    public static void onStartMatchReturn(GameSession s) {
        if (!isInfectedMap(s)) {
            return;
        }
        Match m = new Match();
        List<UUID> players = new ArrayList<>(s.getPlayerUUIDs());
        Collections.shuffle(players);
        int count = players.size() < 2 ? 0 : Math.max(1, players.size() / Math.max(2, BrConfig.get().infectedRatio));
        for (int i = 0; i < players.size(); i++) {
            (i < count ? m.infected : m.survivors).add(players.get(i));
        }
        MATCHES.put(s, m);
        // Chrono de l'Infecte : infectedMinutes, quel que soit celui de la carte.
        int minutes = Math.max(1, BrConfig.get().infectedMinutes);
        acc(s).frontline$setRemainingTicks(minutes * 60 * 20);
        for (UUID uuid : m.infected) {
            ServerPlayer p = online(uuid);
            if (p != null) {
                infectKit(p);
                Chat.send(p, Chat.Tag.INFECTE, Chat.hl(Chat.Tag.INFECTE, "Tu es infecté").append(Chat.text(" : contamine tous les survivants !")));
            }
        }
        for (UUID uuid : m.survivors) {
            ServerPlayer p = online(uuid);
            if (p != null) {
                Chat.send(p, Chat.Tag.INFECTE, Chat.hl(Chat.Tag.INFECTE, "Survis").append(Chat.text(" " + Math.max(1, BrConfig.get().infectedMinutes) + " min. Une mort et tu rejoins les infectés.")));
            }
        }
        acc(s).frontline$broadcastMessage(Component.literal("INFECTE : " + m.infected.size() + " infecte(s), "
                + m.survivors.size() + " survivant(s).").withStyle(ChatFormatting.GREEN));
    }

    /** Apres une reapparition codmatchmaking : un non-survivant (mort, arrive en cours) est infecte. */
    public static void afterRespawn(GameSession s, ServerPlayer p) {
        Match m = MATCHES.get(s);
        if (m == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        if (!m.survivors.contains(p.getUUID())) {
            m.infected.add(p.getUUID());
            infectKit(p);
        }
    }

    private static void infectKit(ServerPlayer p) {
        LoadoutManager.clearInventory(p);
        ItemStack weapon = TaczLoadoutBuilder.buildGrenadeStack(BrConfig.get().infectedWeapon);
        if (!weapon.isEmpty()) {
            p.getInventory().setItem(0, weapon);
            p.getInventory().selected = 0;
        }
        int speed = BrConfig.get().infectedSpeed;
        if (speed >= 0) {
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 20 * 60 * 60, speed, false, false, true));
        }
        p.addEffect(new MobEffectInstance(MobEffects.JUMP, 20 * 60 * 60, 0, false, false, true));
        p.inventoryMenu.broadcastChanges();
        Chat.bar(p, Chat.Tag.INFECTE, Chat.text("Tu as été contaminé"));
    }

    private static void clearEffects(ServerPlayer p) {
        p.removeEffect(MobEffects.MOVEMENT_SPEED);
        p.removeEffect(MobEffects.JUMP);
        p.removeEffect(MobEffects.GLOWING);
    }

    public static void onTick(GameSession s) {
        Match m = MATCHES.get(s);
        if (m == null || s.getState() != MatchState.PLAYING || ++m.ticks % 20 != 0) {
            return;
        }
        Set<UUID> present = s.getPlayerUUIDs();
        m.survivors.retainAll(present);
        m.infected.retainAll(present);
        for (UUID uuid : present) {
            if (!m.survivors.contains(uuid)) {
                m.infected.add(uuid);
            }
        }
        List<BotEntity> bots = Bots.botsOf(s);
        int botSurvivors = 0;
        int botInfected = 0;
        for (BotEntity b : bots) {
            if (Bots.isInfected(b)) {
                botInfected++;
            } else {
                botSurvivors++;
            }
        }
        if (m.survivors.isEmpty() && botSurvivors == 0) {
            acc(s).frontline$endMatch();
            return;
        }
        if (m.infected.isEmpty() && botInfected == 0 && botSurvivors > 0 && m.survivors.size() + botSurvivors >= 2) {
            // Personne d'infecte (joueur seul avec des bots, ou infectes partis) : un bot est contamine.
            List<BotEntity> list = new ArrayList<>();
            for (BotEntity b : bots) {
                if (!Bots.isInfected(b)) {
                    list.add(b);
                }
            }
            BotEntity pick = list.get(new java.util.Random().nextInt(list.size()));
            Bots.equipInfected(pick);
            acc(s).frontline$broadcastMessage(Component.literal(pick.getName().getString() + " est le premier infecte !")
                    .withStyle(ChatFormatting.DARK_GREEN));
        } else if (m.infected.isEmpty() && botInfected == 0 && m.survivors.size() >= 2) {
            // Les infectes sont tous partis : on en designe un nouveau.
            List<UUID> list = new ArrayList<>(m.survivors);
            UUID pick = list.get(new java.util.Random().nextInt(list.size()));
            m.survivors.remove(pick);
            m.infected.add(pick);
            ServerPlayer p = online(pick);
            if (p != null) {
                infectKit(p);
            }
            acc(s).frontline$broadcastMessage(Component.literal(name(pick) + " est le nouvel infecte !").withStyle(ChatFormatting.DARK_GREEN));
        }
        if (m.survivors.size() == 1 && botSurvivors == 0) {
            ServerPlayer last = online(m.survivors.iterator().next());
            if (last != null) {
                last.addEffect(new MobEffectInstance(MobEffects.GLOWING, 40, 0, false, false, false));
                if (!m.lastAnnounced) {
                    m.lastAnnounced = true;
                    acc(s).frontline$broadcastMessage(Component.literal("DERNIER SURVIVANT : " + last.getName().getString())
                            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                }
            }
        }
    }

    /** Debut de endMatch (chrono ecoule ou plus de survivants) : resultat et gains. */
    public static void onEndMatchHead(GameSession s) {
        Match m = MATCHES.remove(s);
        if (m == null) {
            return;
        }
        GameSessionAccessor a = acc(s);
        List<String> botNames = new ArrayList<>();
        for (BotEntity b : Bots.botsOf(s)) {
            if (!Bots.isInfected(b)) {
                botNames.add(b.getName().getString());
            }
        }
        if (m.survivors.isEmpty() && botNames.isEmpty()) {
            a.frontline$broadcastMessage(Component.literal("LES INFECTES GAGNENT : plus aucun survivant.")
                    .withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD));
        } else {
            List<String> names = new ArrayList<>();
            for (UUID uuid : m.survivors) {
                names.add(name(uuid));
            }
            names.addAll(botNames);
            a.frontline$broadcastMessage(Component.literal("LES SURVIVANTS GAGNENT : " + String.join(", ", names))
                    .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
            for (UUID uuid : m.survivors) {
                ServerPlayer p = online(uuid);
                if (p != null) {
                    Grants.xp(p, BrConfig.get().infectedSurviveXp);
                    Challenges.progress(p, Challenges.Type.INFECTED_SURVIVE, 1);
                }
            }
        }
        for (UUID uuid : s.getPlayerUUIDs()) {
            ServerPlayer p = online(uuid);
            if (p != null) {
                clearEffects(p);
            }
        }
    }

    // ------------------------------------------------------------------ evenements

    private static Match matchOf(ServerPlayer p) {
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        return s == null ? null : MATCHES.get(s);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim) || !(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || attacker == victim) {
            return;
        }
        Match m = matchOf(victim);
        if (m == null || m != matchOf(attacker)) {
            return;
        }
        boolean vInf = m.infected.contains(victim.getUUID());
        boolean aInf = m.infected.contains(attacker.getUUID());
        if (vInf == aInf) {
            event.setCanceled(true);
        }
    }

    /** Mort d'un bot en Infecte : kill pour le joueur, et un bot survivant tue rejoint les infectes (remplace par Bots). */
    private static void onBotDeath(BotEntity bot, LivingDeathEvent event) {
        GameSession s = Bots.sessionOf(bot);
        Match m = s == null ? null : MATCHES.get(s);
        if (m == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        if (event.getSource().getEntity() instanceof ServerPlayer k && s.getPlayerUUIDs().contains(k.getUUID())) {
            acc(s).frontline$getPlayerKills().merge(k.getUUID(), 1, Integer::sum);
            if (m.infected.contains(k.getUUID())) {
                Challenges.progress(k, Challenges.Type.INFECTED_KILLS, 1);
            }
            acc(s).frontline$syncScoreboardToAll();
        }
        if (!Bots.isInfected(bot)) {
            net.minecraft.world.entity.Entity src = event.getSource().getEntity();
            String by = src != null && src != bot && isInfected(s, src) ? " a ete infecte par " + src.getName().getString() : " est tombe";
            acc(s).frontline$broadcastMessage(Component.literal(bot.getName().getString()).withStyle(ChatFormatting.RED)
                    .append(Component.literal(by + " - " + survivorsLeft(s, m) + " survivant(s)").withStyle(ChatFormatting.GRAY)));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof BotEntity bot) {
            onBotDeath(bot, event);
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        GameSession s = GameManager.getInstance().getSessionForPlayer(victim.getUUID());
        Match m = s == null ? null : MATCHES.get(s);
        if (m == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k && k != victim ? k : null;
        BotEntity botKiller = event.getSource().getEntity() instanceof BotEntity bk ? bk : null;
        GameSessionAccessor a = acc(s);
        if (killer != null && s.getPlayerUUIDs().contains(killer.getUUID())) {
            a.frontline$getPlayerKills().merge(killer.getUUID(), 1, Integer::sum);
            if (m.infected.contains(killer.getUUID())) {
                Challenges.progress(killer, Challenges.Type.INFECTED_KILLS, 1);
            }
        }
        if (m.survivors.remove(victim.getUUID())) {
            m.infected.add(victim.getUUID());
            Component msg = Component.literal(victim.getName().getString()).withStyle(ChatFormatting.RED)
                    .append(Component.literal(killer != null && m.infected.contains(killer.getUUID())
                            ? " a ete infecte par " + killer.getName().getString()
                            : botKiller != null && Bots.isInfected(botKiller) ? " a ete infecte par " + botKiller.getName().getString()
                            : " est tombe et rejoint les infectes")
                            .withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(" - " + survivorsLeft(s, m) + " survivant(s)").withStyle(ChatFormatting.GRAY));
            a.frontline$broadcastMessage(msg);
        }
        a.frontline$syncScoreboardToAll();
    }
}
