package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.SpawnPoint;
import fr.fallenlegion.mixin.GameSessionAccessor;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Mode Survie (co-op), sur une carte FFA marquee "coop" (vote de mode ou /fl modes <carte> set survie).
 *
 * Tous les joueurs sont dans le meme camp (pas de degats entre joueurs). Des vagues de monstres
 * apparaissent aux spawns solo : zombies d'abord, araignees a partir de la vague 3, tireurs
 * (squelettes, pillards) a partir de la vague 5. Chaque vague est plus nombreuse et plus resistante.
 * L'equipe partage une reserve de vies : chaque mort en coute une, chaque vague nettoyee en rend une.
 * Plus de vies = fin de partie. Pas de chrono : les vagues sont infinies, le record par carte est garde.
 */
public final class CoopManager {
    private static final Map<GameSession, Match> MATCHES = Collections.synchronizedMap(new WeakHashMap<>());
    /** Monstres de toutes les parties : sert a supprimer les orphelins (redemarrage, chunk recharge). */
    private static final Set<UUID> MOBS = Collections.synchronizedSet(new HashSet<>());
    public static final String MOB_TAG = "fl_coop";

    private static final int MAX_ALIVE = 24;
    private static final int BREAK_TICKS = 20 * 8;
    private static final int LIFE_CAP = 10;

    private CoopManager() {
    }

    static final class Match {
        final Set<UUID> mobs = new HashSet<>();
        int wave;
        int toSpawn;
        int lives;
        int breakTicks = 20 * 5;
        int waveTicks;
        int ticks;
        boolean over;
    }

    // ------------------------------------------------------------------ records

    public static class Record {
        public int wave;
        public List<String> players = new ArrayList<>();
        public String date;
    }

    public static class Store {
        public Map<String, Record> maps = new HashMap<>();
    }

    private static Store store;

    private static Store store() {
        if (store == null) {
            store = Json.load("survie-records.json", Store.class, Store::new);
            if (store.maps == null) {
                store.maps = new HashMap<>();
            }
        }
        return store;
    }

    public static Record record(String map) {
        return store().maps.get(MapModes.key(map));
    }

    // ------------------------------------------------------------------ outils

    private static GameSessionAccessor acc(GameSession s) {
        return (GameSessionAccessor) (Object) s;
    }

    public static boolean isCoopMap(GameSession s) {
        return s != null && s.getMapDefinition() != null && BrMaps.isCoop(s.getMapDefinition().getName());
    }

    public static boolean isActive(GameSession s) {
        return s != null && MATCHES.containsKey(s);
    }

    private static ServerPlayer online(UUID uuid) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList().getPlayer(uuid);
    }

    private static List<ServerPlayer> players(GameSession s) {
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID uuid : s.getPlayerUUIDs()) {
            ServerPlayer p = online(uuid);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    private static void say(GameSession s, Component c) {
        acc(s).frontline$broadcastMessage(c);
    }

    private static void keepClock(GameSession s) {
        // Pas de chrono en Survie : on garde le temps restant loin de zero.
        acc(s).frontline$setRemainingTicks(20 * 60 * 30);
    }

    // ------------------------------------------------------------------ cycle de partie

    public static void onStartMatchReturn(GameSession s) {
        if (!isCoopMap(s)) {
            return;
        }
        Match m = new Match();
        m.lives = Math.min(LIFE_CAP, 3 + s.getPlayerUUIDs().size());
        MATCHES.put(s, m);
        keepClock(s);
        Record r = record(s.getMapDefinition().getName());
        say(s, Component.literal("SURVIE : tenez le plus de vagues possible. " + m.lives + " vies pour l'equipe.")
                .withStyle(ChatFormatting.GREEN));
        if (r != null) {
            say(s, Component.literal("Record de la carte : vague " + r.wave + " (" + String.join(", ", r.players) + ")")
                    .withStyle(ChatFormatting.GOLD));
        }
        for (ServerPlayer p : players(s)) {
            Chat.send(p, Chat.Tag.SURVIE, Chat.hl(Chat.Tag.SURVIE, "Survie")
                    .append(Chat.text(" : pas de tir ami. Chaque mort coûte une vie à l'équipe, chaque vague nettoyée en rend une.")));
        }
    }

    public static void onTick(GameSession s) {
        Match m = MATCHES.get(s);
        if (m == null || m.over || s.getState() != MatchState.PLAYING) {
            return;
        }
        m.ticks++;
        if (m.ticks % 20 == 0) {
            keepClock(s);
        }
        List<ServerPlayer> players = players(s);
        if (players.isEmpty()) {
            return;
        }
        ServerLevel level = players.get(0).serverLevel();
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            if (m.ticks % 200 == 1) {
                say(s, Component.literal("Survie impossible : le serveur est en difficulte paisible.").withStyle(ChatFormatting.RED));
            }
            return;
        }

        if (m.breakTicks > 0) {
            if (--m.breakTicks == 0) {
                startWave(s, m, players);
            } else if (m.breakTicks % 20 == 0 && m.breakTicks <= 60) {
                for (ServerPlayer p : players) {
                    Chat.bar(p, Chat.Tag.SURVIE, Chat.text("Vague " + (m.wave + 1) + " dans " + (m.breakTicks / 20) + " s"));
                }
            }
            return;
        }

        m.waveTicks++;
        if (m.ticks % 10 == 0) {
            m.mobs.removeIf(id -> {
                Entity e = level.getEntity(id);
                if (e == null || !e.isAlive()) {
                    MOBS.remove(id);
                    return true;
                }
                return false;
            });
            spawnBatch(s, m, level, players);
        }
        if (m.ticks % 20 == 0) {
            retarget(m, level, players);
            for (ServerPlayer p : players) {
                Chat.bar(p, Chat.Tag.SURVIE, Chat.text("Vague " + m.wave + " · " + (m.mobs.size() + m.toSpawn)
                        + " monstre(s) · " + m.lives + " vie(s)"));
            }
        }
        if (m.toSpawn <= 0 && m.mobs.isEmpty()) {
            waveCleared(s, m, players);
        }
    }

    private static void startWave(GameSession s, Match m, List<ServerPlayer> players) {
        m.wave++;
        m.waveTicks = 0;
        m.toSpawn = 4 + m.wave * 2 + players.size() * 2;
        String extra = m.wave == 3 ? " Les araignees arrivent." : m.wave == 5 ? " Attention : tireurs en approche." : "";
        say(s, Component.literal("VAGUE " + m.wave + extra).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
    }

    private static void waveCleared(GameSession s, Match m, List<ServerPlayer> players) {
        int xp = 40 + m.wave * 15;
        boolean life = m.lives < LIFE_CAP;
        if (life) {
            m.lives++;
        }
        for (ServerPlayer p : players) {
            Grants.xp(p, xp);
            Challenges.progress(p, Challenges.Type.COOP_WAVES, 1);
            p.heal(p.getMaxHealth());
        }
        say(s, Component.literal("Vague " + m.wave + " nettoyee : +" + xp + " XP" + (life ? ", +1 vie (" + m.lives + ")" : ""))
                .withStyle(ChatFormatting.GREEN));
        m.breakTicks = BREAK_TICKS;
    }

    private static void spawnBatch(GameSession s, Match m, ServerLevel playerLevel, List<ServerPlayer> players) {
        if (m.toSpawn <= 0 || m.mobs.size() >= MAX_ALIVE) {
            return;
        }
        List<SpawnPoint> spawns = s.getMapDefinition().getSoloSpawns();
        if (spawns.isEmpty()) {
            return;
        }
        int n = Math.min(Math.min(3, m.toSpawn), MAX_ALIVE - m.mobs.size());
        for (int i = 0; i < n; i++) {
            SpawnPoint sp = farSpawn(spawns, players, playerLevel);
            ServerLevel level = levelOf(sp, playerLevel);
            Mob mob = createMob(level, m.wave);
            if (mob == null) {
                m.toSpawn--;
                continue;
            }
            double ox = (level.random.nextDouble() - 0.5) * 2;
            double oz = (level.random.nextDouble() - 0.5) * 2;
            mob.moveTo(sp.getX() + ox, sp.getY(), sp.getZ() + oz, level.random.nextFloat() * 360f, 0f);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(sp.getX(), sp.getY(), sp.getZ())),
                    MobSpawnType.EVENT, null, null);
            equip(mob, m.wave);
            scale(mob, m.wave);
            mob.addTag(MOB_TAG);
            mob.setPersistenceRequired();
            MOBS.add(mob.getUUID());
            if (level.addFreshEntity(mob)) {
                m.mobs.add(mob.getUUID());
            } else {
                MOBS.remove(mob.getUUID());
            }
            m.toSpawn--;
        }
    }

    private static ServerLevel levelOf(SpawnPoint sp, ServerLevel fallback) {
        if (sp.getDimension() == null) {
            return fallback;
        }
        ResourceLocation id = ResourceLocation.tryParse(sp.getDimension());
        if (id == null) {
            return fallback;
        }
        ServerLevel l = fallback.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        return l != null ? l : fallback;
    }

    /** Spawn au hasard parmi la moitie la plus eloignee des joueurs. */
    private static SpawnPoint farSpawn(List<SpawnPoint> spawns, List<ServerPlayer> players, ServerLevel level) {
        List<SpawnPoint> sorted = new ArrayList<>(spawns);
        sorted.sort((a, b) -> Double.compare(nearest(b, players), nearest(a, players)));
        int half = Math.max(1, sorted.size() / 2);
        return sorted.get(level.random.nextInt(half));
    }

    private static double nearest(SpawnPoint sp, List<ServerPlayer> players) {
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : players) {
            best = Math.min(best, p.distanceToSqr(sp.getX(), sp.getY(), sp.getZ()));
        }
        return best;
    }

    private static Mob createMob(Level level, int wave) {
        int r = level.random.nextInt(100);
        EntityType<? extends Mob> type;
        if (wave >= 5 && r < 30) {
            type = r < 18 ? EntityType.SKELETON : EntityType.PILLAGER;
        } else if (wave >= 3 && r < 50) {
            type = EntityType.SPIDER;
        } else {
            type = level.random.nextInt(4) == 0 ? EntityType.HUSK : EntityType.ZOMBIE;
        }
        return type.create(level);
    }

    private static void equip(Mob mob, int wave) {
        // Un casque empeche les morts-vivants de bruler au soleil.
        ItemStack helmet = new ItemStack(wave >= 12 ? Items.IRON_HELMET : wave >= 6 ? Items.CHAINMAIL_HELMET : Items.LEATHER_HELMET);
        mob.setItemSlot(EquipmentSlot.HEAD, helmet);
        if (wave >= 8) {
            mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(wave >= 14 ? Items.IRON_CHESTPLATE : Items.CHAINMAIL_CHESTPLATE));
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            mob.setDropChance(slot, 0f);
        }
        if (mob.getType() == EntityType.ZOMBIE || mob.getType() == EntityType.HUSK) {
            // Pas de bebes zombies : trop durs a toucher avec les armes TaCZ.
            if (mob instanceof net.minecraft.world.entity.monster.Zombie z) {
                z.setBaby(false);
            }
            mob.setItemSlot(EquipmentSlot.MAINHAND, wave >= 10 ? new ItemStack(Items.IRON_SWORD) : ItemStack.EMPTY);
        }
        mob.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        mob.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
        mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
    }

    private static void scale(Mob mob, int wave) {
        double hp = 1.0 + 0.12 * (wave - 1);
        AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.setBaseValue(health.getBaseValue() * hp);
            mob.setHealth(mob.getMaxHealth());
        }
        AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) {
            dmg.setBaseValue(dmg.getBaseValue() + 0.25 * (wave - 1));
        }
        AttributeInstance range = mob.getAttribute(Attributes.FOLLOW_RANGE);
        if (range != null) {
            range.setBaseValue(64);
        }
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && wave >= 10) {
            speed.setBaseValue(speed.getBaseValue() * 1.1);
        }
    }

    private static void retarget(Match m, ServerLevel level, List<ServerPlayer> players) {
        boolean slow = m.waveTicks > 20 * 90 && m.toSpawn <= 0;
        for (UUID id : m.mobs) {
            if (!(level.getEntity(id) instanceof Mob mob)) {
                continue;
            }
            if (mob.getTarget() == null || !mob.getTarget().isAlive() || !(mob.getTarget() instanceof ServerPlayer)) {
                ServerPlayer best = null;
                double d = Double.MAX_VALUE;
                for (ServerPlayer p : players) {
                    if (p.level() == mob.level() && p.isAlive() && !p.isSpectator()) {
                        double dd = p.distanceToSqr(mob);
                        if (dd < d) {
                            d = dd;
                            best = p;
                        }
                    }
                }
                if (best != null) {
                    mob.setTarget(best);
                }
            }
            if (slow) {
                // Vague qui traine : les derniers monstres deviennent visibles a travers les murs.
                mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 40, 0, false, false));
            }
        }
    }

    private static void loseLife(GameSession s, Match m, ServerPlayer victim) {
        m.lives--;
        if (m.lives <= 0) {
            say(s, Component.literal(victim.getName().getString() + " est tombe. Plus aucune vie !")
                    .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
            m.over = true;
            acc(s).frontline$endMatch();
        } else {
            say(s, Component.literal(victim.getName().getString()).withStyle(ChatFormatting.RED)
                    .append(Component.literal(" est tombe - " + m.lives + " vie(s) restante(s)").withStyle(ChatFormatting.GRAY)));
        }
    }

    /** Debut de endMatch : bilan, record, nettoyage des monstres. */
    public static void onEndMatchHead(GameSession s) {
        Match m = MATCHES.remove(s);
        if (m == null) {
            return;
        }
        int reached = m.breakTicks > 0 ? m.wave : m.wave - 1; // vagues nettoyees
        List<ServerPlayer> players = players(s);
        say(s, Component.literal("FIN DE LA SURVIE : " + Math.max(0, reached) + " vague(s) nettoyee(s).")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        if (reached > 0 && s.getMapDefinition() != null) {
            String map = s.getMapDefinition().getName();
            Record old = record(map);
            if (old == null || reached > old.wave) {
                Record r = new Record();
                r.wave = reached;
                r.date = LocalDate.now().toString();
                for (ServerPlayer p : players) {
                    r.players.add(p.getName().getString());
                }
                store().maps.put(MapModes.key(map), r);
                Json.save("survie-records.json", store());
                say(s, Component.literal("NOUVEAU RECORD sur " + map + " : vague " + reached
                        + (old != null ? " (ancien : " + old.wave + ")" : "")).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
                for (ServerPlayer p : players) {
                    Grants.xp(p, 250);
                }
            }
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerLevel level : server.getAllLevels()) {
                for (UUID id : m.mobs) {
                    Entity e = level.getEntity(id);
                    if (e != null) {
                        e.discard();
                    }
                }
            }
        }
        MOBS.removeAll(m.mobs);
        m.mobs.clear();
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
        if (m != null && m == matchOf(attacker)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer victim) {
            GameSession s = GameManager.getInstance().getSessionForPlayer(victim.getUUID());
            Match m = s == null ? null : MATCHES.get(s);
            if (m != null && !m.over && s.getState() == MatchState.PLAYING) {
                loseLife(s, m, victim);
            }
            return;
        }
        if (!event.getEntity().getTags().contains(MOB_TAG) || !(event.getSource().getEntity() instanceof ServerPlayer killer)) {
            return;
        }
        GameSession s = GameManager.getInstance().getSessionForPlayer(killer.getUUID());
        Match m = s == null ? null : MATCHES.get(s);
        if (m == null || !m.mobs.contains(event.getEntity().getUUID())) {
            return;
        }
        acc(s).frontline$getPlayerKills().merge(killer.getUUID(), 1, Integer::sum);
        acc(s).frontline$syncScoreboardToAll();
        Quests.event(killer, Quests.Trigger.COOP_KILLS, 1);
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity().getTags().contains(MOB_TAG)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onXp(LivingExperienceDropEvent event) {
        if (event.getEntity().getTags().contains(MOB_TAG)) {
            event.setCanceled(true);
        }
    }

    /** Monstre de Survie recharge sans partie (redemarrage, chunk) : supprime. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!event.getLevel().isClientSide() && e.getTags().contains(MOB_TAG) && !MOBS.contains(e.getUUID())) {
            event.setCanceled(true);
        }
    }
}
