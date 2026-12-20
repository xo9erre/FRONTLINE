package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.SpawnPoint;
import com.codmatchmaking.loadout.LoadoutManager;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.fallenlegion.mixin.GameSessionAccessor;
import net.minecraft.world.level.block.Blocks;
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
    static final int LIFE_CAP = 10;

    private CoopManager() {
    }

    static final class Match {
        final Set<UUID> mobs = new HashSet<>();
        /** Difficulte choisie dans le menu SURVIE (Normal par defaut). */
        SurvieLobby.Diff diff = SurvieLobby.Diff.NORMAL;
        /** Contrat de la vague en cours (CoopContracts) : 0 en cours, 1 reussi, 2 rate. */
        CoopContracts.Type contract;
        int contractState;
        UUID elite;
        int eliteDeadline;
        net.minecraft.world.phys.Vec3 zone;
        int zoneTicks;
        int livesLost;
        /** Joueurs deja equipes dans cette partie (les autres arrivent en cours : kit et achats). */
        final Set<UUID> joined = new HashSet<>();
        /** Joueurs qui ont accepte le contrat propose. */
        final Set<UUID> contractAccepted = new HashSet<>();
        int wave;
        int toSpawn;
        /** Ravageurs restant a faire apparaitre (vagues boss). */
        int bosses;
        int lives;
        int breakTicks = 20 * 5;
        int waveTicks;
        int ticks;
        boolean over;
        /** Caisses de ravitaillement posees (vague en cours). */
        final List<Crate> crates = new ArrayList<>();
        /** Inventaire au moment de la mort : rendu a la reapparition. */
        final Map<UUID, List<ItemStack>> saved = new HashMap<>();
        /** Bonus choisis toutes les 2 vagues. */
        final CoopBonuses.State bonuses = new CoopBonuses.State();
        /** Boutique : preparation avant la vague 1, puis toutes les 2 vagues avec les cartes. */
        final SurvieShop.State shop = new SurvieShop.State();
    }

    static Match match(GameSession s) {
        return s == null ? null : MATCHES.get(s);
    }

    static Match matchOfPlayer(ServerPlayer p) {
        return matchOf(p);
    }

    static List<ServerPlayer> playersOf(GameSession s) {
        return players(s);
    }

    static ServerPlayer onlinePlayer(UUID id) {
        return online(id);
    }

    record Crate(ResourceKey<Level> dim, BlockPos pos) {
    }

    /** Caisses posees, toutes parties : retirees au demarrage si le serveur s'est arrete en pleine partie. */
    public static class CrateStore {
        public List<String> crates = new ArrayList<>();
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

    static void say(GameSession s, Component c) {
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
        m.diff = SurvieLobby.diffFor(s);
        MATCHES.put(s, m);
        keepClock(s);
        Record r = record(s.getMapDefinition().getName());
        say(s, Component.literal("SURVIE (" + m.diff.label + ") : tenez le plus de vagues possible.")
                .withStyle(ChatFormatting.GREEN));
        if (r != null) {
            say(s, Component.literal("Record de la carte : vague " + r.wave + " (" + String.join(", ", r.players) + ")")
                    .withStyle(ChatFormatting.GOLD));
        }
        for (ServerPlayer p : players(s)) {
            m.joined.add(p.getUUID());
            kit(p);
            m.lives += SurvieLobby.applyShop(s, m, p);
            Chat.send(p, Chat.Tag.SURVIE, Chat.hl(Chat.Tag.SURVIE, "Survie")
                    .append(Chat.text(" : couteau seul au départ. Fouille les caisses de ravitaillement (coffres) pour trouver des armes. "
                            + "Chaque mort coûte une vie à l'équipe, chaque vague nettoyée en rend une.")));
        }
        placeCrates(s, m);
        say(s, Component.literal(m.lives + " vies pour l'equipe.").withStyle(ChatFormatting.GREEN));
        SurvieShop.openPrep(s, m, players(s));
    }

    /** Vague en cours (menu SURVIE). */
    public static int wave(GameSession s) {
        Match m = MATCHES.get(s);
        return m == null ? 0 : m.wave;
    }

    public static void onTick(GameSession s) {
        Match m = MATCHES.get(s);
        if (m == null || m.over || s.getState() != MatchState.PLAYING) {
            return;
        }
        m.ticks++;
        if (m.ticks % 20 == 0) {
            keepClock(s);
            CoopBonuses.tick(m, players(s));
            // Joueur parti en cours de partie : il ne garde pas ses bonus au lobby.
            for (UUID id : new ArrayList<>(m.bonuses.owned.keySet())) {
                if (!s.getPlayerUUIDs().contains(id)) {
                    m.bonuses.owned.remove(id);
                    m.bonuses.offers.remove(id);
                    ServerPlayer gone = online(id);
                    if (gone != null) {
                        CoopBonuses.clear(gone);
                    }
                }
            }
        }
        if (m.ticks % 10 == 0) {
            crateParticles(m);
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

        if (SurvieShop.isOpen(m)) {
            if (SurvieShop.tick(s, m, players)) {
                m.breakTicks = 20 * 5;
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
                        + " monstre(s) · " + m.lives + " vie(s)" + CoopContracts.bar(m)));
            }
        }
        CoopContracts.tick(s, m, level, players);
        if (m.toSpawn <= 0 && m.mobs.isEmpty()) {
            CoopContracts.onWaveCleared(s, m, players);
            if (m.over) {
                return;
            }
            waveCleared(s, m, players);
        }
    }

    private static void startWave(GameSession s, Match m, List<ServerPlayer> players) {
        CoopBonuses.autoPick(s, m);
        CoopBonuses.onWaveStart(m);
        m.wave++;
        m.waveTicks = 0;
        m.toSpawn = (int) Math.round((4 + m.wave * 2 + players.size() * 2) * m.diff.count);
        m.bosses = bossCount(m.wave, players.size());
        m.toSpawn += m.bosses;
        say(s, Component.literal("VAGUE " + m.wave).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        acc(s).frontline$syncStateToAll(); // score du HUD = vague
        List<String> fresh = new ArrayList<>();
        for (Kind k : KINDS) {
            if (k.from() == m.wave) {
                fresh.add(k.label());
            }
        }
        if (!fresh.isEmpty()) {
            say(s, Component.literal("Nouveaux ennemis : " + String.join(", ", fresh)).withStyle(ChatFormatting.GOLD));
        }
        if (m.bosses > 0) {
            say(s, Component.literal("BOSS : " + m.bosses + " ravageur(s) !").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        }
        CoopContracts.onWaveStart(s, m, players);
    }

    /** Contrat rate : une vie d'equipe en moins, fin de partie a zero. */
    static void contractPenalty(GameSession s, Match m) {
        if (m.over) {
            return;
        }
        m.lives = Math.max(0, m.lives - 1);
        if (m.lives <= 0) {
            say(s, Component.literal("Contrat raté : plus aucune vie !").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
            m.over = true;
            acc(s).frontline$endMatch();
        }
    }

    private static void waveCleared(GameSession s, Match m, List<ServerPlayer> players) {
        int xp = (int) Math.round((40 + m.wave * 15) * m.diff.reward);
        int coins = (int) Math.round((5 + 2 * m.wave) * m.diff.reward);
        boolean life = m.lives < LIFE_CAP;
        if (life) {
            m.lives++;
        }
        for (ServerPlayer p : players) {
            Grants.xp(p, xp);
            SurvieLobby.addCoins(p.getUUID(), CoopBonuses.coins(m, p, coins));
            Challenges.progress(p, Challenges.Type.COOP_WAVES, 1);
            p.heal(p.getMaxHealth());
        }
        say(s, Component.literal("Vague " + m.wave + " nettoyee : +" + xp + " XP, +" + coins + " $" + (life ? ", +1 vie (" + m.lives + ")" : ""))
                .withStyle(ChatFormatting.GREEN));
        m.breakTicks = BREAK_TICKS;
        placeCrates(s, m);
        if (m.wave % CoopBonuses.EVERY == 0) {
            CoopBonuses.offer(s, m.bonuses, players);
            SurvieShop.openWave(s, m, players);
        }
        CoopContracts.offer(s, m, players);
    }

    private static void spawnBatch(GameSession s, Match m, ServerLevel playerLevel, List<ServerPlayer> players) {
        if (m.toSpawn <= 0 || m.mobs.size() >= MAX_ALIVE) {
            return;
        }
        List<SpawnPoint> spawns = mobSpawns(s);
        if (spawns.isEmpty()) {
            return;
        }
        int n = Math.min(Math.min(3, m.toSpawn), MAX_ALIVE - m.mobs.size());
        for (int i = 0; i < n; i++) {
            SpawnPoint sp = farSpawn(spawns, players, playerLevel);
            ServerLevel level = levelOf(sp, playerLevel);
            boolean boss = m.bosses > 0;
            Mob mob = boss ? EntityType.RAVAGER.create(level) : createMob(level, m.wave);
            if (boss) {
                m.bosses--;
            }
            if (mob == null) {
                m.toSpawn--;
                continue;
            }
            double ox = (level.random.nextDouble() - 0.5) * 2;
            double oz = (level.random.nextDouble() - 0.5) * 2;
            mob.moveTo(sp.getX() + ox, sp.getY(), sp.getZ() + oz, level.random.nextFloat() * 360f, 0f);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(sp.getX(), sp.getY(), sp.getZ())),
                    MobSpawnType.EVENT, null, null);
            // Pas de montures ni de cavaliers generes par finalizeSpawn (jockeys) : ils ne seraient pas suivis.
            mob.getPassengers().forEach(Entity::discard);
            if (mob.getVehicle() != null) {
                mob.getVehicle().discard();
            }
            equip(mob, m.wave);
            scale(mob, m.wave, m.diff);
            if (boss) {
                mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 20 * 60 * 30, 0, false, false));
            }
            mob.addTag(MOB_TAG);
            mob.setPersistenceRequired();
            CoopContracts.onMobSpawned(m, mob);
            MOBS.add(mob.getUUID());
            if (level.addFreshEntity(mob)) {
                m.mobs.add(mob.getUUID());
            } else {
                MOBS.remove(mob.getUUID());
            }
            m.toSpawn--;
        }
    }

    /** Spawns des monstres : ceux reserves a la Survie (/fl survie spawn), sinon les spawns solo de la carte. */
    private static List<SpawnPoint> mobSpawns(GameSession s) {
        BrMaps.MapData d = BrMaps.get(s.getMapDefinition().getName());
        if (d != null && d.coopSpawns != null && !d.coopSpawns.isEmpty()) {
            List<SpawnPoint> out = new ArrayList<>();
            for (BrMaps.ChestPos cp : d.coopSpawns) {
                out.add(new SpawnPoint(cp.x + 0.5, cp.y, cp.z + 0.5, 0f, 0f, cp.dim));
            }
            return out;
        }
        return s.getMapDefinition().getSoloSpawns();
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

    /** Type de monstre, vague d'apparition, poids, nom annonce. Le zombie (vague 1) a un poids degressif. */
    private record Kind(EntityType<? extends Mob> type, int from, int weight, String label) {
    }

    private static final List<Kind> KINDS = List.of(
            new Kind(EntityType.ZOMBIE, 1, 0, "Zombies"),
            new Kind(EntityType.HUSK, 3, 14, "Zombies du desert"),
            new Kind(EntityType.SPIDER, 4, 12, "Araignees"),
            new Kind(EntityType.SKELETON, 5, 10, "Squelettes"),
            new Kind(EntityType.ZOMBIE_VILLAGER, 6, 8, "Villageois zombies"),
            new Kind(EntityType.CAVE_SPIDER, 6, 5, "Araignees venimeuses"),
            new Kind(EntityType.PILLAGER, 7, 8, "Pillards"),
            new Kind(EntityType.STRAY, 8, 8, "Vagabonds"),
            new Kind(EntityType.VINDICATOR, 9, 7, "Vindicateurs"),
            new Kind(EntityType.WITCH, 11, 4, "Sorcieres"),
            new Kind(EntityType.PHANTOM, 12, 5, "Phantoms"),
            new Kind(EntityType.VEX, 13, 4, "Vex"),
            new Kind(EntityType.EVOKER, 15, 2, "Evocateurs"));

    /** Ravageurs : vague 10 puis toutes les 5 vagues. */
    private static int bossCount(int wave, int players) {
        if (wave < 10 || wave % 5 != 0) {
            return 0;
        }
        return Math.max(1, players / 2) + (wave - 10) / 10;
    }

    private static Mob createMob(Level level, int wave) {
        int total = 0;
        int[] w = new int[KINDS.size()];
        for (int i = 0; i < w.length; i++) {
            Kind k = KINDS.get(i);
            if (wave >= k.from()) {
                w[i] = k.type() == EntityType.ZOMBIE ? Math.max(15, 60 - 3 * wave) : k.weight();
                total += w[i];
            }
        }
        int r = level.random.nextInt(total);
        for (int i = 0; i < w.length; i++) {
            r -= w[i];
            if (r < 0) {
                return KINDS.get(i).type().create(level);
            }
        }
        return EntityType.ZOMBIE.create(level);
    }

    private static void equip(Mob mob, int wave) {
        // Armure pour les morts-vivants humanoides uniquement (les autres n'ont pas de modele d'armure).
        boolean undead = mob instanceof net.minecraft.world.entity.monster.Zombie
                || mob instanceof net.minecraft.world.entity.monster.AbstractSkeleton;
        if (undead) {
            ItemStack helmet = new ItemStack(wave >= 12 ? Items.IRON_HELMET : wave >= 6 ? Items.CHAINMAIL_HELMET : Items.LEATHER_HELMET);
            mob.setItemSlot(EquipmentSlot.HEAD, helmet);
            if (wave >= 8) {
                mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(wave >= 14 ? Items.IRON_CHESTPLATE : Items.CHAINMAIL_CHESTPLATE));
            }
            mob.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
            mob.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            mob.setDropChance(slot, 0f);
        }
        if (mob instanceof net.minecraft.world.entity.monster.Zombie) {
            // Pas de bebes zombies : trop durs a toucher avec les armes TaCZ.
            if (mob instanceof net.minecraft.world.entity.monster.Zombie z) {
                z.setBaby(false);
            }
            mob.setItemSlot(EquipmentSlot.MAINHAND, wave >= 10 ? new ItemStack(Items.IRON_SWORD) : ItemStack.EMPTY);
        }
        // Vex (epee en fer) et vindicateurs (hache en fer) : l'arme de finalizeSpawn s'ajoutait au bonus de vague.
        if (mob instanceof net.minecraft.world.entity.monster.Vex || mob instanceof net.minecraft.world.entity.monster.Vindicator) {
            mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
    }

    /** Plafond des degats d'un coup de monstre sur un joueur (en points de vie, avant armure). */
    static float damageCap(Match m) {
        return (float) (Math.min(10.0, 5.0 + 0.15 * m.wave) * m.diff.dmg);
    }

    private static void scale(Mob mob, int wave, SurvieLobby.Diff diff) {
        double hp = 0.75 * (1.0 + 0.10 * (wave - 1)) * diff.hp;
        AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.setBaseValue(health.getBaseValue() * hp);
            mob.setHealth(mob.getMaxHealth());
        }
        AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) {
            // Le serveur est en facile (degats des monstres reduits) : bonus fixe puis progression par vague.
            dmg.setBaseValue((dmg.getBaseValue() + BrConfig.get().coopDamageBonus + 0.3 * (wave - 1)) * diff.dmg);
        }
        AttributeInstance kb = mob.getAttribute(Attributes.ATTACK_KNOCKBACK);
        if (kb != null) {
            kb.setBaseValue(0);
        }
        AttributeInstance range = mob.getAttribute(Attributes.FOLLOW_RANGE);
        if (range != null) {
            range.setBaseValue(64);
        }
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            boolean zombie = mob instanceof net.minecraft.world.entity.monster.Zombie;
            double k = zombie ? BrConfig.get().coopZombieSpeed + 0.02 * (wave - 1) : 1.0 + 0.01 * (wave - 1);
            speed.setBaseValue(speed.getBaseValue() * Math.min(zombie ? 1.8 : 1.3, k));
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
        if (m.lives > 0) {
            CoopContracts.onLifeLost(s, m);
        }
        if (m.over) {
            return;
        }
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
        SurvieLobby.record(s, Math.max(0, reached), players, m.diff);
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
        removeCrates(m);
        m.saved.clear();
        for (ServerPlayer p : players) {
            CoopBonuses.clear(p);
        }
    }

    // ------------------------------------------------------------------ equipement et caisses

    /** Depart : couteau et caisse de munitions infinie, rien d'autre. Les armes se trouvent dans les caisses. */
    private static void kit(ServerPlayer p) {
        LoadoutManager.clearInventory(p);
        ItemStack knife = TaczLoadoutBuilder.buildGrenadeStack(BrConfig.get().coopWeapon);
        if (knife.isEmpty()) {
            knife = new ItemStack(Items.IRON_SWORD);
        }
        p.getInventory().setItem(0, knife);
        ItemStack ammo = TaczLoadoutBuilder.buildCreativeAmmoBox();
        if (!ammo.isEmpty()) {
            p.getInventory().setItem(8, ammo);
        }
        p.getInventory().selected = 0;
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
        p.inventoryMenu.broadcastChanges();
    }

    /** Apres une reapparition codmatchmaking : on rend l'inventaire d'avant la mort (sinon le kit de depart). */
    public static void afterRespawn(GameSession s, ServerPlayer p) {
        Match m = MATCHES.get(s);
        if (m == null || s.getState() != MatchState.PLAYING) {
            return;
        }
        CoopBonuses.apply(m, p);
        p.setHealth(p.getMaxHealth());
        List<ItemStack> items = m.saved.remove(p.getUUID());
        if (items == null) {
            kit(p);
            if (m.joined.add(p.getUUID())) {
                // Arrive en cours de partie : achats de la boutique et annonce.
                m.lives = Math.min(LIFE_CAP, m.lives + SurvieLobby.applyShop(s, m, p));
                say(s, Component.literal(p.getName().getString() + " rejoint la partie (vague " + m.wave + ").").withStyle(ChatFormatting.GREEN));
                keepClock(s);
                SurvieShop.onLateJoin(s, m, p);
            }
            return;
        }
        LoadoutManager.clearInventory(p);
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        for (int i = 0; i < items.size() && i < inv.getContainerSize(); i++) {
            inv.setItem(i, items.get(i));
        }
        p.inventoryMenu.broadcastChanges();
    }

    private static void placeCrates(GameSession s, Match m) {
        removeCrates(m);
        List<ServerPlayer> players = players(s);
        List<SpawnPoint> spawns = new ArrayList<>(s.getMapDefinition().getSoloSpawns());
        if (players.isEmpty() || spawns.isEmpty()) {
            return;
        }
        ServerLevel base = players.get(0).serverLevel();
        Collections.shuffle(spawns, new java.util.Random(base.random.nextLong()));
        int want = Math.min(BrConfig.get().coopCratesMax, players.size() + 2);
        for (SpawnPoint sp : spawns) {
            if (m.crates.size() >= want) {
                break;
            }
            ServerLevel level = levelOf(sp, base);
            BlockPos pos = BlockPos.containing(sp.getX(), sp.getY(), sp.getZ());
            if (!level.getBlockState(pos).isAir()) {
                pos = pos.above();
                if (!level.getBlockState(pos).isAir()) {
                    continue;
                }
            }
            placeCrate(m, level, pos);
        }
        saveCrates();
        if (!m.crates.isEmpty()) {
            say(s, Component.literal(m.crates.size() + " caisse(s) de ravitaillement posee(s) sur la carte.").withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void placeCrate(Match m, ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container ct) {
            BrChests.fillOne(ct, level.random);
            // Accessoires TaCZ (viseurs, poignees, chargeurs...) : 60 % des caisses en ont un, 2 a partir de la vague 8.
            int extra = level.random.nextFloat() < 0.6f ? (m.wave >= 8 ? 2 : 1) : 0;
            for (int i = 0; i < extra; i++) {
                ItemStack att = SurvieAttachments.random(i == 0 && level.random.nextBoolean() ? "SCOPE" : null, level.random);
                if (att.isEmpty()) {
                    break;
                }
                for (int slot = 0; slot < ct.getContainerSize(); slot++) {
                    int at = (slot * 7 + level.random.nextInt(ct.getContainerSize())) % ct.getContainerSize();
                    if (ct.getItem(at).isEmpty()) {
                        ct.setItem(at, att);
                        break;
                    }
                }
            }
        }
        m.crates.add(new Crate(level.dimension(), pos));
    }

    /** Bonus Largage perso : une caisse sur une case libre a cote du joueur. */
    static void personalCrate(GameSession s, Match m, ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos at = p.blockPosition();
        for (BlockPos pos : List.of(at.north(), at.south(), at.east(), at.west(), at.north().east(), at.south().west(), at)) {
            if (level.getBlockState(pos).isAir() && !level.getBlockState(pos.below()).isAir()) {
                placeCrate(m, level, pos);
                saveCrates();
                return;
            }
        }
        Chat.send(p, Chat.Tag.SURVIE, "Pas de place pour la caisse ici : elle tombera à la prochaine vague.");
        m.bonuses.owned.get(p.getUUID()).merge(CoopBonuses.Bonus.LARGAGE, -1, Integer::sum);
    }

    private static void removeCrates(Match m) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (Crate c : m.crates) {
                ServerLevel level = server.getLevel(c.dim());
                if (level != null && level.getBlockState(c.pos()).is(Blocks.CHEST)) {
                    if (level.getBlockEntity(c.pos()) instanceof net.minecraft.world.Container ct) {
                        ct.clearContent();
                    }
                    level.setBlock(c.pos(), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        m.crates.clear();
        saveCrates();
    }

    private static void crateParticles(Match m) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (Crate c : m.crates) {
            ServerLevel level = server.getLevel(c.dim());
            if (level != null) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        c.pos().getX() + 0.5, c.pos().getY() + 1.4, c.pos().getZ() + 0.5, 2, 0.15, 0.4, 0.15, 0.01);
            }
        }
    }

    private static void saveCrates() {
        CrateStore st = new CrateStore();
        synchronized (MATCHES) {
            for (Match mm : MATCHES.values()) {
                for (Crate c : mm.crates) {
                    st.crates.add(c.dim().location() + " " + c.pos().getX() + " " + c.pos().getY() + " " + c.pos().getZ());
                }
            }
        }
        Json.save("survie-caisses.json", st);
    }

    /** Demarrage du serveur : retire les caisses laissees par une partie interrompue. */
    public static void cleanupCrates(MinecraftServer server) {
        CrateStore st = Json.load("survie-caisses.json", CrateStore.class, CrateStore::new);
        if (st.crates == null || st.crates.isEmpty()) {
            return;
        }
        int n = 0;
        for (String line : st.crates) {
            String[] p = line.split(" ");
            if (p.length != 4) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(p[0]);
            ServerLevel level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
            if (level == null) {
                continue;
            }
            BlockPos pos = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            if (level.getBlockState(pos).is(Blocks.CHEST)) {
                if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container ct) {
                    ct.clearContent();
                }
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                n++;
            }
        }
        Json.save("survie-caisses.json", new CrateStore());
        FallenLegion.LOGGER.info("[FallenLegion] Survie : {} caisse(s) orpheline(s) retiree(s)", n);
    }

    // ------------------------------------------------------------------ XP de kill

    /** Kills de monstres de Survie en attente d'XP (joueur -> nombre), vide a chaque fin de tick. */
    private static final Map<UUID, Integer> PENDING_XP = new HashMap<>();
    private static boolean scaling;

    /** Debut de ProgressionManager.awardKillXp : reduit l'XP si ce kill est un monstre de Survie. */
    public static void beginKillXp(ServerPlayer p) {
        Integer n = PENDING_XP.get(p.getUUID());
        scaling = n != null && n > 0;
        if (scaling) {
            if (n == 1) {
                PENDING_XP.remove(p.getUUID());
            } else {
                PENDING_XP.put(p.getUUID(), n - 1);
            }
        }
    }

    public static void endKillXp() {
        scaling = false;
    }

    public static int scaleKillXp(int xp) {
        if (!scaling) {
            return xp;
        }
        int pct = Math.max(0, Math.min(100, BrConfig.get().coopKillXpPercent));
        return Math.max(pct > 0 ? 1 : 0, Math.round(xp * pct / 100f));
    }

    /** Fin de tick : les kills sans XP codmatchmaking (couteau) recoivent l'XP de kill reduite. */
    @SubscribeEvent
    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END || PENDING_XP.isEmpty()) {
            return;
        }
        Map<UUID, Integer> left = new HashMap<>(PENDING_XP);
        PENDING_XP.clear();
        for (Map.Entry<UUID, Integer> en : left.entrySet()) {
            ServerPlayer p = online(en.getKey());
            if (p == null) {
                continue;
            }
            for (int i = 0; i < en.getValue(); i++) {
                PENDING_XP.put(p.getUUID(), 1);
                try {
                    com.codmatchmaking.progression.ProgressionManager.getInstance().awardKillXp(p, false);
                } catch (Throwable t) {
                    FallenLegion.LOGGER.warn("[FallenLegion] Survie : XP de kill : {}", String.valueOf(t));
                }
                PENDING_XP.remove(p.getUUID());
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
        // Monstres de la Survie insensibles au feu : les phantoms bruleraient au soleil.
        if (event.getEntity().getTags().contains(MOB_TAG)
                && event.getSource().is(net.minecraft.tags.DamageTypeTags.IS_FIRE)) {
            event.getEntity().clearFire();
            event.setCanceled(true);
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer victim) || !(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || attacker == victim) {
            return;
        }
        Match m = matchOf(victim);
        if (m != null && m == matchOf(attacker)) {
            event.setCanceled(true);
        }
    }

    /** Coup de monstre sur un joueur en Survie : degats plafonnes selon la vague. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlayerHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getSource().getEntity() instanceof Mob)) {
            return;
        }
        Match m = matchOf(p);
        if (m != null) {
            event.setAmount(Math.min(event.getAmount(), damageCap(m)));
        }
    }

    /** Recul des joueurs en Survie fortement reduit : plus de joueurs projetes par les vindicateurs ou ravageurs. */
    @SubscribeEvent
    public static void onKnockback(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && matchOf(p) != null) {
            event.setStrength(event.getStrength() * 0.35f);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof net.minecraft.world.entity.monster.Vex) {
            MOBS.remove(event.getEntity().getUUID());
        }
        if (event.getEntity() instanceof ServerPlayer victim) {
            GameSession s = GameManager.getInstance().getSessionForPlayer(victim.getUUID());
            Match m = s == null ? null : MATCHES.get(s);
            if (m != null && !m.over && s.getState() == MatchState.PLAYING) {
                List<ItemStack> items = new ArrayList<>();
                net.minecraft.world.entity.player.Inventory inv = victim.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    items.add(inv.getItem(i).copy());
                }
                m.saved.put(victim.getUUID(), items);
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
        // XP de kill reduite : consommee par codmatchmaking (kill a l'arme TaCZ, juste apres dans le meme tick)
        // ou donnee en fin de tick (kill au couteau, que codmatchmaking ne traite plus pour ces monstres).
        PENDING_XP.merge(killer.getUUID(), 1, Integer::sum);
        SurvieLobby.addCoins(killer.getUUID(), Math.max(1, (int) Math.round(m.diff.reward)));
        Quests.event(killer, Quests.Trigger.COOP_KILLS, 1);
        CoopBonuses.onKill(m, killer, event.getEntity());
        if (event.getEntity() instanceof Mob mob) {
            CoopContracts.onMobDeath(s, m, mob, players(s));
        }
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity().getTags().contains(MOB_TAG)) {
            event.setCanceled(true);
            return;
        }
        // Joueur en Survie : son inventaire lui est rendu a la reapparition, rien ne tombe au sol.
        if (event.getEntity() instanceof ServerPlayer p && matchOf(p) != null) {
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
        if (event.getLevel().isClientSide()) {
            return;
        }
        // Vex invoques par un evocateur de la Survie : suivis comme les autres (pas de butin ni d'XP), sans bloquer la vague.
        if (e instanceof net.minecraft.world.entity.monster.Vex vex && vex.getOwner() != null
                && vex.getOwner().getTags().contains(MOB_TAG) && !e.getTags().contains(MOB_TAG)) {
            e.addTag(MOB_TAG);
            MOBS.add(e.getUUID());
            vex.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            vex.setDropChance(EquipmentSlot.MAINHAND, 0f);
            return;
        }
        if (e.getTags().contains(MOB_TAG) && !MOBS.contains(e.getUUID())) {
            event.setCanceled(true);
        }
    }
}
