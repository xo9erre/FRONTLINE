package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.game.Team;
import com.codmatchmaking.map.SpawnPoint;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CGlow;
import fr.fallenlegion.net.S2CStreak;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Series de kills (remplace killstreaksystem). Comptees sur la mort des joueurs dans une partie
 * codmatchmaking en cours (toutes armes : TaCZ, couteaux, grenades). Chaque joueur equipe 3 series
 * (StreakDefs) : les ACTIVES utilisent un compteur remis a zero a la mort, les PASSIVES un compteur
 * garde a la mort (remis a zero en debut de partie, et apres la passive la plus chere equipee).
 * Les kills de l'helico et de la frappe ne comptent pas. Desactivees en Battle Royale et en Infecte.
 */
public final class Killstreaks {
    private Killstreaks() {
    }


    private static final String HELI_TAG = "fl_ks_heli";
    private static final ResourceLocation HELI_TYPE = new ResourceLocation("superbwarfare", "ah_6");
    private static final float HELI_HP = 80f;
    private static final int HELI_TICKS = 20 * 180;
    private static final int RADAR_TICKS = 20 * 15;
    private static final double RADAR_RANGE = 60;
    /** Intervalle entre deux impulsions du radar (ticks). */
    private static final int RADAR_PULSE = 40;
    private static final double HELI_RANGE = 70;
    private static final double ORBIT_RADIUS = 14;
    private static final float SHOT_DAMAGE = 3.0f;
    private static final int MAX_HELIS_PER_MATCH = 2;

    private static final Map<UUID, Integer> STREAK = new HashMap<>();
    /** Compteur des series passives : garde a la mort. */
    private static final Map<UUID, Integer> SUPPORT = new HashMap<>();
    private static final List<Strike> STRIKES = new ArrayList<>();
    /** Pendant l'explosion d'une frappe : son proprietaire (kills hors serie, allies proteges). */
    private static final ThreadLocal<Strike> IN_STRIKE = new ThreadLocal<>();
    private static final int TEAM_RADAR_TICKS = 20 * 20;
    private static final int STRIKE_DELAY = 40;
    private static final int STRIKE_SHELLS = 6;
    private static final Map<UUID, GameSession> STREAK_SESSION = new HashMap<>();
    private static final Map<UUID, Radar> RADARS = new HashMap<>();
    private static final List<Heli> HELIS = new ArrayList<>();
    /** Entites helico creees par ce systeme (les autres portant le tag sont des restes d'un arret serveur). */
    private static final Set<UUID> OWN_HELIS = new HashSet<>();

    private static final class Radar {
        final GameSession session;
        final double range;
        int left;
        int age;

        Radar(GameSession session, int ticks, double range) {
            this.session = session;
            this.left = ticks;
            this.range = range;
        }
    }

    private static final class Strike {
        final UUID owner;
        final GameSession session;
        final ServerLevel level;
        final Vec3 target;
        /** Points d'impact fixes (bombardier) ; vide = au hasard autour de la cible (artillerie). */
        final List<Vec3> points;
        final int shells;
        int ticks;
        int fired;
        /** Livraison du Pere Noel : grelots et neige au lieu de la fumee et du sifflement. */
        boolean festive;

        Strike(ServerPlayer owner, GameSession session, Vec3 target, List<Vec3> points, int shells) {
            this.owner = owner.getUUID();
            this.session = session;
            this.level = owner.serverLevel();
            this.target = target;
            this.points = points;
            this.shells = shells;
        }
    }

    private static final String DOG_TAG = "fl_ks_dog";
    private static final String DRONE_TAG = "fl_ks_drone";
    /** Hauteur d'apparition du drone au-dessus des yeux du joueur (blocs, limitee par le plafond). */
    private static final double DRONE_SPAWN_HEIGHT = 3.0;
    private static final class Pet {
        final Entity entity;
        final UUID owner;
        final GameSession session;
        final int life;
        int ticks;

        Pet(Entity entity, UUID owner, GameSession session, int life) {
            this.entity = entity;
            this.owner = owner;
            this.session = session;
            this.life = life;
        }
    }
    private static final List<Pet> PETS = new ArrayList<>();
    /** Taches differees (etapes du drone). */
    private static final List<Object[]> LATER = new ArrayList<>();
    /** Fin (tick serveur) de Fantome et de l'invisibilite tactique. */
    private static final Map<UUID, Long> GHOSTS = new HashMap<>();
    private static final Map<UUID, Long> INVISIBLE = new HashMap<>();

    private static final class Heli {
        final Entity entity;
        final UUID owner;
        final String ownerName;
        final GameSession session;
        final Vec3 center;
        float hp = HELI_HP;
        int ticks;
        double angle;
        ServerPlayer target;
        int retarget;
        int burstShots;
        int cooldown = 40;

        Heli(Entity entity, ServerPlayer owner, GameSession session, Vec3 center, double angle) {
            this.entity = entity;
            this.owner = owner.getUUID();
            this.ownerName = owner.getName().getString();
            this.session = session;
            this.center = center;
            this.angle = angle;
        }
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.register(Killstreaks.class);
        registerTaczHook();
    }

    // ------------------------------------------------------------------ comptage

    private static boolean enabled(GameSession s) {
        return s != null && s.getState() == MatchState.PLAYING
                && !BrManager.isBrSession(s) && !InfectedManager.isActive(s);
    }

    /** Appele par StatsEvents pour chaque mort de joueur dans une partie en cours. */
    public static void onPlayerDeath(ServerPlayer victim, ServerPlayer killer, GameSession session, Entity direct) {
        STREAK.put(victim.getUUID(), 0);
        send(victim, -1);
        RADARS.remove(victim.getUUID());
        if (killer == null || !enabled(session) || isStreakKill(killer, direct)) {
            return;
        }
        UUID id = killer.getUUID();
        if (STREAK_SESSION.get(id) != session) {
            STREAK.put(id, 0);
            SUPPORT.put(id, 0);
        }
        STREAK_SESSION.put(id, session);
        int n = STREAK.getOrDefault(id, 0) + 1;
        int sup = SUPPORT.getOrDefault(id, 0) + 1;
        STREAK.put(id, n);
        SUPPORT.put(id, sup);
        List<StreakDefs.Def> slots = StreakDefs.equipped(id);
        int earned = -1;
        int maxPassive = 0;
        for (int i = 0; i < slots.size(); i++) {
            StreakDefs.Def d = slots.get(i);
            if (d.passive()) {
                maxPassive = Math.max(maxPassive, d.cost());
            }
            if ((d.passive() ? sup : n) == d.cost()) {
                earned = i;
                trigger(killer, session, d.id());
            }
        }
        if (maxPassive > 0 && sup >= maxPassive) {
            // Toutes les passives obtenues : le compteur passif repart pour un nouveau cycle.
            SUPPORT.put(id, 0);
        }
        send(killer, earned);
    }

    private static void trigger(ServerPlayer p, GameSession s, String id) {
        switch (id) {
            case "sprint" -> sprint(p);
            case "gilet" -> vest(p);
            case "radar" -> radar(p, s);
            case "frappe" -> strike(p, s);
            case "helico" -> heli(p, s);
            case "soins" -> heal(p, s);
            case "radar_equipe" -> teamRadar(p, s);
            case "iem" -> emp(p, s);
            case "adrenaline" -> adrenaline(p, s);
            case "loups" -> dogs(p, s);
            case "drone" -> drone(p, s);
            case "bombardier" -> bomber(p, s);
            case "invisible" -> invisible(p);
            case "fantome" -> ghost(p);
            case "ravito" -> resupply(p);
            case "cadeau" -> giftTrap(p, s);
            case "blizzard" -> blizzard(p, s);
            case "pere_noel" -> santa(p, s);
            case "esprit" -> christmasSpirit(p, s);
            default -> {
            }
        }
    }

    private static void send(ServerPlayer p, int earned) {
        List<S2CStreak.Slot> slots = new ArrayList<>();
        for (StreakDefs.Def d : StreakDefs.equipped(p.getUUID())) {
            slots.add(new S2CStreak.Slot(d.name(), d.cost(), d.passive(), d.icon()));
        }
        FlNetwork.sendTo(p, new S2CStreak(STREAK.getOrDefault(p.getUUID(), 0), SUPPORT.getOrDefault(p.getUUID(), 0), earned, slots));
    }

    /** Emplacements changes : le HUD se met a jour. */
    public static void resync(ServerPlayer p) {
        send(p, -1);
    }

    /** Debut de partie : toutes les series de la session repartent de zero. */
    public static void onMatchStart(GameSession s) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        for (UUID id : s.getPlayerUUIDs()) {
            STREAK_SESSION.put(id, s);
            RADARS.remove(id);
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(id);
            STREAK.put(id, 0);
            SUPPORT.put(id, 0);
            if (p != null) {
                send(p, -1);
            }
        }
    }

    /** Fin de partie : l'helico repart, le radar s'eteint. */
    public static void onMatchEnd(GameSession s) {
        RADARS.values().removeIf(r -> r.session == s);
        STRIKES.removeIf(st -> st.session == s);
        for (Trap t : TRAPS) {
            if (t.strike.session == s) {
                t.ticks = TRAP_TICKS;
            }
        }
        BLIZZARDS.removeIf(b -> b.session == s);
        for (Pet pet : PETS) {
            if (pet.session == s) {
                pet.ticks = pet.life;
            }
        }
        for (Heli h : HELIS) {
            if (h.session == s) {
                h.ticks = HELI_TICKS;
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        STREAK.remove(e.getEntity().getUUID());
        SUPPORT.remove(e.getEntity().getUUID());
        STREAK_SESSION.remove(e.getEntity().getUUID());
        RADARS.remove(e.getEntity().getUUID());
        GHOSTS.remove(e.getEntity().getUUID());
        INVISIBLE.remove(e.getEntity().getUUID());
    }

    // ------------------------------------------------------------------ recompenses

    private static void announce(ServerPlayer p, GameSession s, String what, boolean enemiesWarned) {
        Chat.send(p, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, what))
                .append(Chat.muted("  (série)")));
        p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.8f, 1.4f);
        if (!enemiesWarned) {
            return;
        }
        MinecraftServer server = p.getServer();
        for (UUID id : s.getPlayerUUIDs()) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o != null && o != p) {
                boolean enemy = isEnemy(s, p.getUUID(), o.getUUID());
                Chat.send(o, Chat.Tag.SERIE, Component.empty().append(Chat.text(p.getName().getString() + " : "))
                        .append(Chat.hl(Chat.Tag.SERIE, what))
                        .append(Chat.muted(enemy ? "  (ennemi)" : "  (allié)")));
                if (enemy) {
                    o.playNotifySound(SoundEvents.BELL_BLOCK, SoundSource.MASTER, 0.7f, 0.6f);
                }
            }
        }
    }

    private static void sprint(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 20 * 30, 1, false, false, true));
        announce(p, null, "SPRINT", false);
    }

    private static void radar(ServerPlayer p, GameSession s) {
        RADARS.put(p.getUUID(), new Radar(s, RADAR_TICKS, RADAR_RANGE));
        announce(p, s, "RADAR", true);
    }

    private static void vest(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * 60, 2, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 15, 0, false, false, true));
        announce(p, null, "GILET LOURD", false);
    }

    /** Toi et tes allies en vie dans la partie (en FFA : toi seul). */
    private static List<ServerPlayer> allies(GameSession s, ServerPlayer p) {
        List<ServerPlayer> out = new ArrayList<>();
        out.add(p);
        if (s.isFFA()) {
            return out;
        }
        for (UUID id : s.getPlayerUUIDs()) {
            ServerPlayer o = p.server.getPlayerList().getPlayer(id);
            if (o != null && o != p && o.isAlive() && !isEnemy(s, p.getUUID(), id)) {
                out.add(o);
            }
        }
        return out;
    }

    private static void heal(ServerPlayer p, GameSession s) {
        for (ServerPlayer a : allies(s, p)) {
            a.heal(a.getMaxHealth());
            a.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 10, 1, false, false, true));
        }
        announce(p, s, "SOINS D'ÉQUIPE", false);
    }

    private static void teamRadar(ServerPlayer p, GameSession s) {
        for (ServerPlayer a : allies(s, p)) {
            RADARS.put(a.getUUID(), new Radar(s, TEAM_RADAR_TICKS, 512));
            if (a != p) {
                Chat.send(a, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, "RADAR D'ÉQUIPE"))
                        .append(Chat.muted("  de " + p.getName().getString())));
            }
        }
        announce(p, s, "RADAR D'ÉQUIPE", true);
    }

    private static void emp(ServerPlayer p, GameSession s) {
        for (ServerPlayer o : enemies(s, p.getUUID(), p.serverLevel(), p.position(), 512, false)) {
            o.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 20 * 8, 0, false, false, true));
            o.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20 * 8, 0, false, false, true));
        }
        announce(p, s, "IEM", true);
    }

    private static void adrenaline(ServerPlayer p, GameSession s) {
        for (ServerPlayer a : allies(s, p)) {
            a.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 20 * 30, 0, false, false, true));
            a.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 30, 0, false, false, true));
        }
        announce(p, s, "ADRÉNALINE", false);
    }

    // ------------------------------------------------------------------ nouvelles series

    private static final int DOG_COUNT = 3;
    private static final int DOG_TICKS = 20 * 40;
    private static final int DRONE_TICKS = 20 * 120;
    private static final int BOMBER_SHELLS = 10;

    /** 3 loups affaiblis (10 PV, 3 degats) qui traquent les ennemis 40 s ; leurs kills reviennent au joueur. */
    private static void dogs(ServerPlayer p, GameSession s) {
        ServerLevel level = p.serverLevel();
        for (int i = 0; i < DOG_COUNT; i++) {
            net.minecraft.world.entity.animal.Wolf w = EntityType.WOLF.create(level);
            if (w == null) {
                continue;
            }
            double a = i * Math.PI * 2 / DOG_COUNT;
            w.moveTo(p.getX() + Math.cos(a) * 1.5, p.getY(), p.getZ() + Math.sin(a) * 1.5, p.getYRot(), 0f);
            w.tame(p);
            w.addTag(DOG_TAG);
            w.setPersistenceRequired();
            w.setCustomName(Component.literal("Chien de " + p.getName().getString()));
            var hp = w.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (hp != null) {
                hp.setBaseValue(10);
            }
            w.setHealth(10);
            var dmg = w.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            if (dmg != null) {
                dmg.setBaseValue(3);
            }
            if (level.addFreshEntity(w)) {
                PETS.add(new Pet(w, p.getUUID(), s, DOG_TICKS));
            }
        }
        announce(p, s, "CHIENS D'ATTAQUE", true);
    }

    /**
     * Drone kamikaze Superb Warfare en 3 etapes : le drone apparait (deja lie au joueur), puis le moniteur
     * lie, puis la roquette RPG a accrocher au drone (clic droit dessus) avant de plonger.
     */
    private static void drone(ServerPlayer p, GameSession s) {
        ServerLevel level = p.serverLevel();
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("superbwarfare", "drone"));
        net.minecraft.world.item.Item monitor = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "monitor"));
        net.minecraft.world.item.Item rocket = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "rpg_rocket_standard"));
        if (type == null || monitor == null || rocket == null || monitor == net.minecraft.world.item.Items.AIR) {
            radar(p, s);
            return;
        }
        Entity d = type.create(level);
        if (d == null) {
            radar(p, s);
            return;
        }
        // Au-dessus du joueur (et un peu devant), sous un eventuel plafond : avant, il apparaissait
        // a hauteur de hanche et percutait le sol ou le joueur au premier mouvement.
        Vec3 look = new Vec3(p.getLookAngle().x, 0, p.getLookAngle().z);
        look = look.lengthSqr() < 1e-4 ? Vec3.ZERO : look.normalize();
        Vec3 base = new Vec3(p.getX() + look.x * 1.5, p.getEyeY(), p.getZ() + look.z * 1.5);
        Vec3 top = base.add(0, DRONE_SPAWN_HEIGHT, 0);
        net.minecraft.world.phys.BlockHitResult ceil = level.clip(new ClipContext(base, top, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double y = ceil.getType() == HitResult.Type.MISS ? top.y : Math.max(base.y, ceil.getLocation().y - 1.0);
        d.moveTo(base.x, y, base.z, p.getYRot(), 0f);
        net.minecraft.nbt.CompoundTag tag = d.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        tag.putBoolean("Linked", true);
        tag.putString("Controller", p.getStringUUID());
        d.load(tag);
        d.addTag(DRONE_TAG);
        if (!level.addFreshEntity(d)) {
            radar(p, s);
            return;
        }
        PETS.add(new Pet(d, p.getUUID(), s, DRONE_TICKS));
        announce(p, s, "DRONE KAMIKAZE", true);
        Chat.send(p, Chat.Tag.SERIE, "Drone 1/3 · ton drone est prêt");
        String droneId = d.getStringUUID();
        UUID owner = p.getUUID();
        later(p.server, 20, () -> {
            ServerPlayer o = p.server.getPlayerList().getPlayer(owner);
            if (o != null && !d.isRemoved()) {
                net.minecraft.world.item.ItemStack m = new net.minecraft.world.item.ItemStack(monitor);
                m.getOrCreateTag().putBoolean("Linked", true);
                m.getOrCreateTag().putString("LinkedDrone", droneId);
                o.getInventory().add(m);
                Chat.send(o, Chat.Tag.SERIE, "Drone 2/3 · moniteur lié : prends-le en main pour piloter");
            }
        });
        later(p.server, 40, () -> {
            ServerPlayer o = p.server.getPlayerList().getPlayer(owner);
            if (o != null && !d.isRemoved()) {
                o.getInventory().add(new net.minecraft.world.item.ItemStack(rocket));
                Chat.send(o, Chat.Tag.SERIE, "Drone 3/3 · roquette : clic droit sur le drone pour l'accrocher");
            }
        });
    }

    /** 10 explosions en ligne dans la direction visee, a partir de 8 blocs devant soi. */
    private static void bomber(ServerPlayer p, GameSession s) {
        ServerLevel level = p.serverLevel();
        Vec3 dir = new Vec3(p.getLookAngle().x, 0, p.getLookAngle().z);
        if (dir.lengthSqr() < 1e-4) {
            dir = new Vec3(0, 0, 1);
        }
        dir = dir.normalize();
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i < BOMBER_SHELLS; i++) {
            double x = p.getX() + dir.x * (8 + i * 4);
            double z = p.getZ() + dir.z * (8 + i * 4);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
            pts.add(new Vec3(x, y, z));
        }
        STRIKES.add(new Strike(p, s, pts.get(0), pts, BOMBER_SHELLS));
        announce(p, s, "BOMBARDIER", true);
    }

    private static void invisible(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 20 * 10, 0, false, false, true));
        INVISIBLE.put(p.getUUID(), (long) p.server.getTickCount() + 20 * 10);
        announce(p, null, "INVISIBILITÉ TACTIQUE", false);
    }

    /** Tir ou coup porte : l'invisibilite tactique s'arrete. */
    private static void breakInvisibility(ServerPlayer p) {
        Long until = INVISIBLE.remove(p.getUUID());
        if (until != null && until > p.server.getTickCount()) {
            p.removeEffect(MobEffects.INVISIBILITY);
        }
    }

    private static void ghost(ServerPlayer p) {
        GHOSTS.put(p.getUUID(), (long) p.server.getTickCount() + 20 * 60);
        announce(p, null, "FANTÔME", false);
    }

    /** Rend la grenade et les objets de la classe active (cmm). */
    private static void resupply(ServerPlayer p) {
        try {
            var data = com.codmatchmaking.loadout.PlayerLoadoutManager.getInstance().getOrCreate(p.getUUID());
            var lo = data == null ? null : data.getActiveLoadout();
            if (lo != null) {
                List<String> ids = new ArrayList<>();
                ids.add(lo.getGrenadeId());
                for (int i = 0; i < com.codmatchmaking.loadout.CustomLoadout.MAX_ITEMS; i++) {
                    ids.add(lo.getItemId(i));
                }
                for (String id : ids) {
                    if (id == null || id.isBlank()) {
                        continue;
                    }
                    net.minecraft.world.item.ItemStack st = fr.fallenlegion.core.LrBridge.buildStack(id);
                    if (st.isEmpty() && ResourceLocation.isValidResourceLocation(id)) {
                        net.minecraft.world.item.Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
                        if (it != null && it != net.minecraft.world.item.Items.AIR) {
                            st = new net.minecraft.world.item.ItemStack(it);
                        }
                    }
                    if (!st.isEmpty()) {
                        p.getInventory().add(st);
                    }
                }
            }
        } catch (Throwable t) {
            FallenLegion.LOGGER.debug("[Killstreaks] ravitaillement : {}", t.toString());
        }
        announce(p, null, "RAVITAILLEMENT", false);
    }

    private static void later(MinecraftServer server, int delay, Runnable r) {
        LATER.add(new Object[]{(long) server.getTickCount() + delay, r});
    }

    private static void tickLater(MinecraftServer server) {
        long now = server.getTickCount();
        List<Runnable> due = new ArrayList<>();
        LATER.removeIf(o -> {
            if ((Long) o[0] <= now) {
                due.add((Runnable) o[1]);
                return true;
            }
            return false;
        });
        due.forEach(Runnable::run);
        GHOSTS.values().removeIf(t -> t <= now);
        INVISIBLE.values().removeIf(t -> t <= now);
    }

    private static void tickPets(MinecraftServer server) {
        Iterator<Pet> it = PETS.iterator();
        while (it.hasNext()) {
            Pet pet = it.next();
            Entity e = pet.entity;
            pet.ticks++;
            if (e.isRemoved() || !e.isAlive() || pet.ticks >= pet.life || pet.session.getState() != MatchState.PLAYING) {
                if (!e.isRemoved()) {
                    ((ServerLevel) e.level()).sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.5, e.getZ(), 10, 0.3, 0.3, 0.3, 0.02);
                    e.discard();
                }
                it.remove();
                continue;
            }
            if (e instanceof net.minecraft.world.entity.animal.Wolf w && pet.ticks % 20 == 1) {
                ServerPlayer best = null;
                double bd = 40 * 40;
                for (ServerPlayer o : enemies(pet.session, pet.owner, (ServerLevel) w.level(), w.position(), 40)) {
                    double d = o.distanceToSqr(w);
                    if (d < bd) {
                        bd = d;
                        best = o;
                    }
                }
                w.setTarget(best);
            }
        }
    }

    /** Morsure d'un chien : seulement les ennemis, et le kill revient au maitre. */
    @SubscribeEvent
    public static void onPetAttack(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        Entity src = e.getSource().getEntity();
        if (src instanceof ServerPlayer sp && e.getSource().getDirectEntity() == sp && e.getEntity() != sp) {
            breakInvisibility(sp);
        }
        if (!(src instanceof net.minecraft.world.entity.animal.Wolf w) || !w.getTags().contains(DOG_TAG)) {
            return;
        }
        Pet pet = null;
        for (Pet pt : PETS) {
            if (pt.entity == w) {
                pet = pt;
                break;
            }
        }
        e.setCanceled(true);
        if (pet == null || !(e.getEntity() instanceof ServerPlayer v) || !isEnemy(pet.session, pet.owner, v.getUUID())) {
            return;
        }
        ServerPlayer owner = w.getServer().getPlayerList().getPlayer(pet.owner);
        if (owner == null) {
            return;
        }
        DamageSource ds = new DamageSource(w.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(DamageTypes.MOB_ATTACK), w, owner);
        v.hurt(ds, e.getAmount());
    }

    // ------------------------------------------------------------------ series de Noel

    private static final String TRAP_TAG = "fl_ks_gift";
    private static final int TRAP_TICKS = 20 * 90;
    private static final double TRAP_RADIUS = 2.6;
    private static final int BLIZZARD_TICKS = 20 * 8;
    private static final int SANTA_SHELLS = 8;
    private static final List<Trap> TRAPS = new ArrayList<>();
    private static final List<Blizzard> BLIZZARDS = new ArrayList<>();

    private static final class Trap {
        final net.minecraft.world.entity.decoration.ArmorStand stand;
        final Strike strike;
        int ticks;

        Trap(net.minecraft.world.entity.decoration.ArmorStand stand, Strike strike) {
            this.stand = stand;
            this.strike = strike;
        }
    }

    private static final class Blizzard {
        final UUID owner;
        final GameSession session;
        final ServerLevel level;
        int left = BLIZZARD_TICKS;

        Blizzard(ServerPlayer owner, GameSession session) {
            this.owner = owner.getUUID();
            this.session = session;
            this.level = owner.serverLevel();
        }
    }

    /** Cadeau piege pose aux pieds : explose quand un ennemi approche (90 s max). */
    private static void giftTrap(ServerPlayer p, GameSession s) {
        ServerLevel level = p.serverLevel();
        net.minecraft.world.entity.decoration.ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        if (stand == null) {
            return;
        }
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putBoolean("Small", true);
        tag.putBoolean("Invisible", true);
        tag.putBoolean("Marker", true);
        tag.putBoolean("NoBasePlate", true);
        stand.readAdditionalSaveData(tag);
        stand.setInvulnerable(true);
        stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RED_SHULKER_BOX));
        stand.moveTo(p.getX(), p.getY() - 0.45, p.getZ(), p.getYRot(), 0f);
        stand.addTag(TRAP_TAG);
        if (level.addFreshEntity(stand)) {
            Strike st = new Strike(p, s, stand.position(), List.of(), 1);
            st.festive = true;
            TRAPS.add(new Trap(stand, st));
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 1f, 1.6f);
        }
        announce(p, s, "CADEAU PIÉGÉ", false);
    }

    private static void tickTraps(MinecraftServer server) {
        Iterator<Trap> it = TRAPS.iterator();
        while (it.hasNext()) {
            Trap t = it.next();
            t.ticks++;
            net.minecraft.world.entity.decoration.ArmorStand stand = t.stand;
            ServerLevel level = (ServerLevel) stand.level();
            if (stand.isRemoved() || t.ticks >= TRAP_TICKS || t.strike.session.getState() != MatchState.PLAYING) {
                if (!stand.isRemoved()) {
                    level.sendParticles(ParticleTypes.POOF, stand.getX(), stand.getY() + 0.8, stand.getZ(), 8, 0.2, 0.2, 0.2, 0.02);
                    stand.discard();
                }
                it.remove();
                continue;
            }
            if (t.ticks % 30 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, stand.getX(), stand.getY() + 1.1, stand.getZ(), 1, 0.15, 0.1, 0.15, 0.0);
            }
            if (t.ticks < 20 || t.ticks % 2 != 0) {
                continue;
            }
            Vec3 at = stand.position().add(0, 0.6, 0);
            if (enemies(t.strike.session, t.strike.owner, level, at, TRAP_RADIUS, false).isEmpty()) {
                continue;
            }
            ServerPlayer owner = server.getPlayerList().getPlayer(t.strike.owner);
            stand.discard();
            it.remove();
            IN_STRIKE.set(t.strike);
            try {
                level.explode(owner, at.x, at.y, at.z, 3.6f, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            } finally {
                IN_STRIKE.remove();
            }
            level.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y, at.z, 40, 1, 1, 1, 0.15);
            level.sendParticles(ParticleTypes.FIREWORK, at.x, at.y, at.z, 30, 0.5, 0.5, 0.5, 0.15);
        }
    }

    /** Blizzard : ennemis ralentis, vue givree (sans degats de gel) pendant 8 s. */
    private static void blizzard(ServerPlayer p, GameSession s) {
        for (ServerPlayer o : enemies(s, p.getUUID(), p.serverLevel(), p.position(), 512, false)) {
            o.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, BLIZZARD_TICKS, 0, false, false, true));
            o.playNotifySound(SoundEvents.POWDER_SNOW_STEP, SoundSource.MASTER, 1f, 0.6f);
        }
        BLIZZARDS.add(new Blizzard(p, s));
        announce(p, s, "BLIZZARD", true);
    }

    private static void tickBlizzards(MinecraftServer server) {
        Iterator<Blizzard> it = BLIZZARDS.iterator();
        while (it.hasNext()) {
            Blizzard b = it.next();
            b.left--;
            boolean over = b.left <= 0 || b.session.getState() != MatchState.PLAYING;
            for (ServerPlayer o : enemies(b.session, b.owner, b.level, Vec3.ZERO, 1e7, false)) {
                // 139 : givre plein ecran sans atteindre le seuil des degats de gel (140).
                o.setTicksFrozen(over ? 0 : Math.max(o.getTicksFrozen(), 139));
                if (!over && b.left % 5 == 0) {
                    b.level.sendParticles(ParticleTypes.SNOWFLAKE, o.getX(), o.getY() + 1.2, o.getZ(), 4, 0.5, 0.6, 0.5, 0.01);
                }
            }
            if (over) {
                it.remove();
            }
        }
    }

    /** Livraison du Pere Noel : grelots puis 8 cadeaux explosifs autour du point vise. */
    private static void santa(ServerPlayer p, GameSession s) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(150));
        HitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        Vec3 target = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : eye.add(p.getLookAngle().scale(40));
        Strike st = new Strike(p, s, target, List.of(), SANTA_SHELLS);
        st.festive = true;
        STRIKES.add(st);
        announce(p, s, "LIVRAISON DU PÈRE NOËL", true);
    }

    /** Esprit de Noel (passive) : toi et tes allies, Regeneration I 20 s et 2 coeurs d'or. */
    private static void christmasSpirit(ServerPlayer p, GameSession s) {
        for (ServerPlayer a : allies(s, p)) {
            a.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 20, 0, false, false, true));
            a.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * 30, 0, false, false, true));
            a.serverLevel().sendParticles(ParticleTypes.SNOWFLAKE, a.getX(), a.getY() + 1, a.getZ(), 20, 0.5, 0.8, 0.5, 0.02);
            if (a != p) {
                Chat.send(a, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, "ESPRIT DE NOËL"))
                        .append(Chat.muted("  de " + p.getName().getString())));
            }
        }
        announce(p, s, "ESPRIT DE NOËL", false);
    }

    // ------------------------------------------------------------------ frappe d'artillerie

    /** Vise le bloc regarde (150 blocs max), ou devant soi a defaut. */
    private static void strike(ServerPlayer p, GameSession s) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(150));
        HitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        Vec3 target = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : eye.add(p.getLookAngle().scale(40));
        STRIKES.add(new Strike(p, s, target, List.of(), STRIKE_SHELLS));
        announce(p, s, "FRAPPE D'ARTILLERIE", true);
    }

    private static void tickStrikes(MinecraftServer server) {
        Iterator<Strike> it = STRIKES.iterator();
        while (it.hasNext()) {
            Strike st = it.next();
            st.ticks++;
            if (st.session.getState() != MatchState.PLAYING) {
                it.remove();
                continue;
            }
            if (st.ticks <= STRIKE_DELAY) {
                // Alerte : fumee rouge au sol, sifflement.
                if (st.festive) {
                    if (st.ticks % 3 == 0) {
                        st.level.sendParticles(ParticleTypes.SNOWFLAKE, st.target.x, st.target.y + 6, st.target.z, 12, 4, 2, 4, 0.02);
                    }
                    if (st.ticks % 8 == 1) {
                        st.level.playSound(null, st.target.x, st.target.y + 10, st.target.z, SoundEvents.NOTE_BLOCK_BELL.value(),
                                SoundSource.HOSTILE, 3f, 1.4f + (st.ticks % 16 == 1 ? 0.3f : 0f));
                    }
                    continue;
                }
                if (st.ticks % 4 == 0) {
                    st.level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, st.target.x, st.target.y + 0.5, st.target.z, 3, 2.5, 0.2, 2.5, 0.01);
                }
                if (st.ticks == 1 || st.ticks == STRIKE_DELAY - 10) {
                    st.level.playSound(null, st.target.x, st.target.y, st.target.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 3f, 0.5f);
                }
                continue;
            }
            if ((st.ticks - STRIKE_DELAY) % 6 != 1) {
                continue;
            }
            ServerPlayer owner = server.getPlayerList().getPlayer(st.owner);
            double x;
            double y = st.target.y + 0.5;
            double z;
            if (st.fired < st.points.size()) {
                Vec3 pt = st.points.get(st.fired);
                x = pt.x;
                y = pt.y + 0.5;
                z = pt.z;
            } else {
                double a = st.level.random.nextDouble() * Math.PI * 2;
                double r = st.level.random.nextDouble() * 6;
                x = st.target.x + Math.cos(a) * r;
                z = st.target.z + Math.sin(a) * r;
            }
            IN_STRIKE.set(st);
            try {
                // Pas de casse de blocs ; le tueur est le proprietaire (kill compte dans cmm, pas dans les series).
                st.level.explode(owner, x, y, z, 3.2f, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            } finally {
                IN_STRIKE.remove();
            }
            if (st.festive) {
                st.level.sendParticles(ParticleTypes.SNOWFLAKE, x, y + 0.5, z, 40, 1.2, 1.2, 1.2, 0.15);
                st.level.sendParticles(ParticleTypes.FIREWORK, x, y + 0.5, z, 25, 0.6, 0.6, 0.6, 0.12);
            }
            if (++st.fired >= st.shells) {
                it.remove();
            }
        }
    }

    /** Les obus epargnent les allies du proprietaire (et lui-meme). */
    @SubscribeEvent
    public static void onStrikeHurt(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        Strike st = IN_STRIKE.get();
        if (st == null || !(e.getEntity() instanceof ServerPlayer v)) {
            return;
        }
        if (v.getUUID().equals(st.owner) || !isEnemy(st.session, st.owner, v.getUUID())) {
            e.setCanceled(true);
        }
    }

    static boolean isEnemy(GameSession s, UUID a, UUID b) {
        if (a.equals(b)) {
            return false;
        }
        if (s.isFFA()) {
            return true;
        }
        Team ta = s.getPlayerTeam(a);
        Team tb = s.getPlayerTeam(b);
        return ta == null || tb == null || ta != tb;
    }

    private static List<ServerPlayer> enemies(GameSession s, UUID owner, ServerLevel level, Vec3 from, double range) {
        return enemies(s, owner, level, from, range, true);
    }

    /** detection = radar / helico : les joueurs sous Fantome sont ignores. */
    private static List<ServerPlayer> enemies(GameSession s, UUID owner, ServerLevel level, Vec3 from, double range, boolean detection) {
        long now = level.getServer().getTickCount();
        List<ServerPlayer> out = new ArrayList<>();
        MinecraftServer server = level.getServer();
        for (UUID id : s.getPlayerUUIDs()) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o == null || o.level() != level || !o.isAlive() || o.isSpectator() || !isEnemy(s, owner, id)) {
                continue;
            }
            if (detection && GHOSTS.getOrDefault(id, 0L) > now) {
                continue;
            }
            if (o.position().distanceToSqr(from) <= range * range) {
                out.add(o);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ helico

    public static boolean isHeli(Entity e) {
        return e != null && e.getTags().contains(HELI_TAG);
    }

    /** Kill fait par une serie (helico, chiens, frappe, bombardier, drone, cadeaux) : hors compteur. */
    private static boolean isStreakKill(ServerPlayer killer, Entity direct) {
        if (IN_STRIKE.get() != null || isHeli(direct)) {
            return true;
        }
        if (direct != null && (direct.getTags().contains(DOG_TAG) || direct.getTags().contains(DRONE_TAG))) {
            return true;
        }
        // Drone kamikaze pilote depuis le moniteur.
        ResourceLocation held = ForgeRegistries.ITEMS.getKey(killer.getMainHandItem().getItem());
        return held != null && "superbwarfare".equals(held.getNamespace()) && "monitor".equals(held.getPath());
    }

    private static void heli(ServerPlayer p, GameSession s) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(HELI_TYPE);
        long inMatch = HELIS.stream().filter(h -> h.session == s).count();
        if (type == null || !HELI_TYPE.equals(ForgeRegistries.ENTITY_TYPES.getKey(type)) || inMatch >= MAX_HELIS_PER_MATCH) {
            // Pas de Superb Warfare ou ciel deja occupe : radar a la place.
            radar(p, s);
            return;
        }
        ServerLevel level = p.serverLevel();
        Vec3 center = mapCenter(s, level, p);
        Entity e = type.create(level);
        if (e == null) {
            radar(p, s);
            return;
        }
        double angle = level.random.nextDouble() * Math.PI * 2;
        e.moveTo(center.x + Math.cos(angle) * ORBIT_RADIUS, center.y, center.z + Math.sin(angle) * ORBIT_RADIUS, 0f, 0f);
        e.addTag(HELI_TAG);
        e.setCustomName(Component.literal("Hélico de " + p.getName().getString()));
        OWN_HELIS.add(e.getUUID());
        if (!level.addFreshEntity(e)) {
            OWN_HELIS.remove(e.getUUID());
            radar(p, s);
            return;
        }
        Heli h = new Heli(e, p, s, center, angle);
        syncHealth(h);
        HELIS.add(h);
        announce(p, s, "HÉLICO DE COMBAT", true);
    }

    /** Centre des points d'apparition de la carte, assez haut pour survoler les batiments. */
    private static Vec3 mapCenter(GameSession s, ServerLevel level, ServerPlayer fallback) {
        List<SpawnPoint> pts = new ArrayList<>();
        if (s.getMapDefinition() != null) {
            pts.addAll(s.getMapDefinition().getRedSpawns());
            pts.addAll(s.getMapDefinition().getBlueSpawns());
            pts.addAll(s.getMapDefinition().getSoloSpawns());
        }
        String dim = level.dimension().location().toString();
        pts.removeIf(sp -> sp.getDimension() != null && !sp.getDimension().equals(dim));
        double x = fallback.getX();
        double z = fallback.getZ();
        double maxY = fallback.getY();
        if (!pts.isEmpty()) {
            x = 0;
            z = 0;
            maxY = -1e9;
            for (SpawnPoint sp : pts) {
                x += sp.getX();
                z += sp.getZ();
                maxY = Math.max(maxY, sp.getY());
            }
            x /= pts.size();
            z /= pts.size();
        }
        double y = maxY + 18;
        // Au-dessus du plus haut bloc sous l'orbite.
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x + Math.cos(a) * ORBIT_RADIUS), Mth.floor(z + Math.sin(a) * ORBIT_RADIUS));
            y = Math.max(y, top + 8);
        }
        y = Math.max(y, level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z)) + 8);
        y = Math.min(y, maxY + 45);
        return new Vec3(x, y, z);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        tickRadars(server);
        tickStrikes(server);
        tickTraps(server);
        tickBlizzards(server);
        tickPets(server);
        tickLater(server);
        Iterator<Heli> it = HELIS.iterator();
        while (it.hasNext()) {
            Heli h = it.next();
            if (!tickHeli(server, h)) {
                it.remove();
                OWN_HELIS.remove(h.entity.getUUID());
            }
        }
    }

    private static void tickRadars(MinecraftServer server) {
        Iterator<Map.Entry<UUID, Radar>> it = RADARS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Radar> en = it.next();
            Radar r = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            r.left--;
            if (p == null || r.left <= 0 || r.session.getState() != MatchState.PLAYING) {
                it.remove();
                if (p != null) {
                    FlNetwork.sendTo(p, new S2CGlow(new int[0], 0));
                }
                continue;
            }
            // Impulsion toutes les 2 s : onde + bip cote client, chaque ennemi s'allume quand l'onde l'atteint.
            if (r.age++ % RADAR_PULSE == 0) {
                List<ServerPlayer> list = enemies(r.session, p.getUUID(), p.serverLevel(), p.position(), r.range);
                int[] ids = new int[list.size()];
                float[] dists = new float[list.size()];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = list.get(i).getId();
                    dists[i] = (float) list.get(i).distanceTo(p);
                }
                FlNetwork.sendTo(p, new fr.fallenlegion.net.S2CRadarPulse(ids, dists, (float) r.range, RADAR_PULSE + 6));
            }
        }
    }

    /** @return false quand l'helico est fini (retire du monde). */
    private static boolean tickHeli(MinecraftServer server, Heli h) {
        Entity e = h.entity;
        if (e.isRemoved()) {
            return false;
        }
        h.ticks++;
        ServerPlayer owner = server.getPlayerList().getPlayer(h.owner);
        GameSession now = owner == null ? null : GameManager.getInstance().getSessionForPlayer(h.owner);
        ServerLevel level = (ServerLevel) e.level();

        // Degats subis par d'autres voies que les balles TaCZ (explosions, RPG...) : on suit Superb Warfare.
        float frac = sbwHealthFraction(e);
        if (frac >= 0 && frac * HELI_HP < h.hp - 0.5f) {
            h.hp = frac * HELI_HP;
        }
        if (h.hp <= 0) {
            downed(server, h, null);
            return false;
        }
        if (h.ticks >= HELI_TICKS || now != h.session || h.session.getState() != MatchState.PLAYING) {
            level.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY() + 1, e.getZ(), 30, 1.5, 1, 1.5, 0.05);
            e.discard();
            if (owner != null && h.ticks >= HELI_TICKS) {
                Chat.send(owner, Chat.Tag.SERIE, "Ton hélico quitte la zone.");
            }
            return false;
        }

        // Vol : orbite lente autour du centre, tourne vers sa cible.
        h.angle += 0.010;
        double bob = Math.sin(h.ticks * 0.05) * 0.6;
        double x = h.center.x + Math.cos(h.angle) * ORBIT_RADIUS;
        double z = h.center.z + Math.sin(h.angle) * ORBIT_RADIUS;
        float yaw;
        if (h.target != null && h.target.isAlive()) {
            yaw = (float) (Mth.atan2(h.target.getZ() - z, h.target.getX() - x) * (180 / Math.PI)) - 90f;
        } else {
            yaw = (float) (h.angle * (180 / Math.PI));
        }
        spinRotors(e);
        e.setPos(x, h.center.y + bob, z);
        e.setDeltaMovement(Vec3.ZERO);
        e.setYRot(yaw);
        e.setYHeadRot(yaw);
        e.fallDistance = 0;

        if (owner == null) {
            return true;
        }
        // Cible : ennemi visible le plus proche, revu toutes les 10 ticks.
        Vec3 muzzle = e.position().add(0, 0.2, 0);
        if (--h.retarget <= 0) {
            h.retarget = 10;
            ServerPlayer best = null;
            double bestD = Double.MAX_VALUE;
            for (ServerPlayer o : enemies(h.session, h.owner, level, muzzle, HELI_RANGE)) {
                if (h.session.isInvincible(o.getUUID()) || !visible(level, e, muzzle, o.getEyePosition())) {
                    continue;
                }
                double d = o.distanceToSqr(muzzle);
                if (d < bestD) {
                    bestD = d;
                    best = o;
                }
            }
            h.target = best;
        }
        if (h.cooldown > 0) {
            h.cooldown--;
            return true;
        }
        if (h.target == null || !h.target.isAlive()) {
            return true;
        }
        // Rafales de 8 coups (1 toutes les 3 ticks) puis 1,2 s de pause.
        if (h.ticks % 3 != 0) {
            return true;
        }
        fire(level, h, owner, muzzle, h.target);
        if (++h.burstShots >= 8) {
            h.burstShots = 0;
            h.cooldown = 24;
        }
        return true;
    }

    private static boolean visible(ServerLevel level, Entity heli, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, heli)).getType() == HitResult.Type.MISS;
    }

    /** Visee moyenne : ~40 % de touches, moins sur une cible qui sprinte ou qui est loin. */
    private static void fire(ServerLevel level, Heli h, ServerPlayer owner, Vec3 muzzle, ServerPlayer target) {
        RandomSource r = level.random;
        double chance = 0.40;
        if (target.isSprinting()) {
            chance -= 0.15;
        }
        if (target.isCrouching()) {
            chance -= 0.05;
        }
        if (target.distanceToSqr(muzzle) > 40 * 40) {
            chance -= 0.10;
        }
        Vec3 aim = target.position().add(0, target.getBbHeight() * 0.6, 0);
        boolean hit = r.nextDouble() < chance && visible(level, h.entity, muzzle, aim);
        Vec3 end;
        if (hit) {
            end = aim;
        } else {
            Vec3 off = new Vec3(r.nextGaussian(), r.nextGaussian() * 0.4, r.nextGaussian()).normalize().scale(1.2 + r.nextDouble() * 2.0);
            Vec3 miss = aim.add(off);
            Vec3 dir = miss.subtract(muzzle).normalize();
            var res = level.clip(new ClipContext(muzzle, muzzle.add(dir.scale(HELI_RANGE + 10)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, h.entity));
            end = res.getLocation();
            level.sendParticles(ParticleTypes.SMOKE, end.x, end.y, end.z, 3, 0.1, 0.1, 0.1, 0.01);
        }
        // Traceur
        Vec3 d = end.subtract(muzzle);
        int steps = Math.max(4, (int) (d.length() / 2.5));
        for (int i = 1; i <= steps; i++) {
            Vec3 pt = muzzle.add(d.scale(i / (double) steps));
            level.sendParticles(ParticleTypes.CRIT, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
        }
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, shotSound(), SoundSource.HOSTILE, 2.5f, 0.9f + r.nextFloat() * 0.2f);
        if (hit) {
            DamageSource src = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DamageTypes.MOB_PROJECTILE), h.entity, owner);
            target.invulnerableTime = 0;
            target.hurt(src, SHOT_DAMAGE);
        }
    }

    private static SoundEvent shotSound() {
        SoundEvent s = ForgeRegistries.SOUND_EVENTS.getValue(new ResourceLocation("superbwarfare", "ah_6_cannon_fire_3p"));
        return s != null ? s : SoundEvents.GENERIC_EXPLODE;
    }

    private static void downed(MinecraftServer server, Heli h, ServerPlayer by) {
        Entity e = h.entity;
        ServerLevel level = (ServerLevel) e.level();
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, e.getX(), e.getY(), e.getZ(), 1, 0, 0, 0, 0);
        level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 4f, 0.8f);
        e.discard();
        String who = by != null ? by.getName().getString() : "l'ennemi";
        for (UUID id : h.session.getPlayerUUIDs()) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o != null) {
                Chat.send(o, Chat.Tag.SERIE, Component.empty().append(Chat.text("Hélico de " + h.ownerName + " abattu par "))
                        .append(Chat.hl(Chat.Tag.SERIE, who)));
            }
        }
    }

    private static Heli find(Entity e) {
        for (Heli h : HELIS) {
            if (h.entity == e) {
                return h;
            }
        }
        return null;
    }

    /** Pas de pilote : personne ne monte dans l'helico de serie. */
    @SubscribeEvent
    public static void onMount(EntityMountEvent e) {
        if (e.isMounting() && isHeli(e.getEntityBeingMounted())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract e) {
        if (isHeli(e.getTarget())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInteractAt(PlayerInteractEvent.EntityInteractSpecific e) {
        if (isHeli(e.getTarget())) {
            e.setCanceled(true);
        }
    }

    /** Un helico de serie recharge depuis la sauvegarde (arret serveur en pleine partie) est supprime. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && isHeli(e.getEntity()) && !OWN_HELIS.contains(e.getEntity().getUUID())) {
            e.setCanceled(true);
        }
        if (!e.getLevel().isClientSide() && e.getEntity().getTags().contains(TRAP_TAG)
                && TRAPS.stream().noneMatch(t -> t.stand == e.getEntity())) {
            e.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ PV propres

    private static Method getHealth;
    private static Method setHealth;
    private static Method getMaxHealth;
    private static Method setPower;
    private static boolean powerLooked;
    /** Puissance moteur imposee a l'helico de serie : fait tourner les rotors (et le son moteur). */
    private static final float HELI_POWER = 0.12f;

    /**
     * Sans pilote, Superb Warfare laisse retomber "power" a 0 : rotors figes et moteur muet. On la
     * maintient a chaque tick ; la portance ajoutee est sans effet (position imposee juste apres).
     */
    private static void spinRotors(Entity e) {
        if (!powerLooked) {
            powerLooked = true;
            try {
                setPower = e.getClass().getMethod("setPower", float.class);
            } catch (Throwable t) {
                FallenLegion.LOGGER.warn("[Killstreaks] Puissance Superb Warfare introuvable, rotors figes : {}", t.toString());
            }
        }
        if (setPower != null) {
            try {
                setPower.invoke(e, HELI_POWER);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void sbwMethods(Entity e) {
        if (getHealth != null) {
            return;
        }
        try {
            Class<?> c = e.getClass();
            getHealth = c.getMethod("getHealth");
            setHealth = c.getMethod("setHealth", float.class);
            getMaxHealth = c.getMethod("getMaxHealth");
        } catch (Throwable t) {
            FallenLegion.LOGGER.warn("[Killstreaks] PV Superb Warfare introuvables : {}", t.toString());
        }
    }

    /** Fraction de vie cote Superb Warfare, ou -1. */
    private static float sbwHealthFraction(Entity e) {
        sbwMethods(e);
        try {
            if (getHealth != null) {
                float max = ((Number) getMaxHealth.invoke(e)).floatValue();
                return max <= 0 ? -1 : ((Number) getHealth.invoke(e)).floatValue() / max;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Recopie nos PV dans la barre de vie de Superb Warfare. */
    private static void syncHealth(Heli h) {
        sbwMethods(h.entity);
        try {
            if (setHealth != null) {
                float max = ((Number) getMaxHealth.invoke(h.entity)).floatValue();
                setHealth.invoke(h.entity, Math.max(0.01f, max * h.hp / HELI_HP));
            }
        } catch (Throwable ignored) {
        }
    }

    private static Method evHurtEntity;
    private static Method evAttacker;
    private static Method evAmount;

    /**
     * Balles TaCZ sur l'helico : sans ca, la reduction de degats des vehicules le rend quasi
     * invincible. On annule le tir TaCZ et on retire les degats de base a nos propres PV.
     */
    @SuppressWarnings("unchecked")
    private static void registerTaczHook() {
        try {
            Class<? extends Event> c = (Class<? extends Event>) Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
            evHurtEntity = c.getMethod("getHurtEntity");
            evAttacker = c.getMethod("getAttacker");
            try {
                evAmount = c.getMethod("getBaseAmount");
            } catch (NoSuchMethodException ex) {
                evAmount = null;
            }
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, false, (Class<Event>) c, Killstreaks::onTaczHurt);
            try {
                // Tir TaCZ : coupe l'invisibilite tactique.
                Class<? extends Event> shoot = (Class<? extends Event>) Class.forName("com.tacz.guns.api.event.common.GunShootEvent");
                Method shooter = shoot.getMethod("getShooter");
                MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class<Event>) shoot, ev -> {
                    try {
                        if (shooter.invoke(ev) instanceof ServerPlayer sp) {
                            breakInvisibility(sp);
                        }
                    } catch (Throwable ignored) {
                        // evenement cote client ou API differente
                    }
                });
            } catch (Throwable t) {
                FallenLegion.LOGGER.debug("[Killstreaks] GunShootEvent absent : {}", t.toString());
            }
        } catch (Throwable t) {
            FallenLegion.LOGGER.warn("[Killstreaks] TaCZ absent, l'helico n'aura que la vie Superb Warfare : {}", t.toString());
        }
    }

    private static void onTaczHurt(Event ev) {
        try {
            Entity hurt = (Entity) evHurtEntity.invoke(ev);
            if (hurt == null || hurt.level().isClientSide() || !isHeli(hurt)) {
                return;
            }
            Heli h = find(hurt);
            ev.setCanceled(true);
            if (h == null) {
                return;
            }
            Entity attacker = (Entity) evAttacker.invoke(ev);
            if (attacker != null && !isEnemy(h.session, h.owner, attacker.getUUID())) {
                return;
            }
            float amount = evAmount != null ? ((Number) evAmount.invoke(ev)).floatValue() : 5f;
            h.hp -= Math.max(0.5f, amount);
            if (attacker instanceof ServerPlayer sp) {
                sp.playNotifySound(SoundEvents.NETHERITE_BLOCK_HIT, SoundSource.PLAYERS, 0.7f, 1.6f);
                sp.displayClientMessage(Component.literal("HÉLICO " + Math.max(0, Math.round(h.hp)) + " / " + (int) HELI_HP)
                        .withStyle(s -> s.withColor(0xFF6A3D).withBold(true)), true);
            }
            if (h.hp <= 0) {
                downed(hurt.getServer(), h, attacker instanceof ServerPlayer sp ? sp : null);
                HELIS.remove(h);
                OWN_HELIS.remove(hurt.getUUID());
            } else {
                syncHealth(h);
            }
        } catch (Throwable t) {
            FallenLegion.LOGGER.debug("[Killstreaks] tir TaCZ ignore : {}", t.toString());
        }
    }

    /** Pour /fl : force une recompense (tests). */
    public static boolean give(ServerPlayer p, String what) {
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        if (s == null || StreakDefs.get(what) == null) {
            return false;
        }
        trigger(p, s, what);
        return true;
    }
}
