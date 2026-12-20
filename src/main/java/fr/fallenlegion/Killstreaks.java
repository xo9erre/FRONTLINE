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
    private static final ResourceLocation HELI_TYPE = new ResourceLocation("superbwarfare", "mi_28");
    /** Siege du tireur (canon 30 mm) du Mi-28 ; le siege 0 (pilote, roquettes et missiles) reste vide. */
    private static final int GUNNER_SEAT = 1;
    /** Tag NBT du moniteur qui fait monter dans l'helico (valeur : UUID de l'helico). */
    private static final String HELI_MONITOR = "FlHeli";
    /** Missiles guides (arme 1 du tireur) par helico ; l'arme 2 (missiles a verrouillage) reste bloquee. */
    private static final int HELI_MISSILES = 4;
    private static final float HELI_HP = 80f;
    private static final int HELI_TICKS = 20 * 180;
    private static final int RADAR_TICKS = 20 * 15;
    private static final double RADAR_RANGE = 60;
    /** Intervalle entre deux impulsions du radar (ticks). */
    private static final int RADAR_PULSE = 40;
    private static final double ORBIT_RADIUS = 14;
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

    public static final String DOG_TAG = "fl_ks_dog";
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
        /** Ou renvoyer le joueur quand il descend (position au moment ou il est monte). */
        Vec3 ground;
        int missiles = HELI_MISSILES;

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
                && !BrManager.isBrSession(s) && !InfectedManager.isActive(s) && !CoopManager.isActive(s);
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
        Quests.event(p, Quests.Trigger.STREAKS, 1);
        switch (id) {
            case "sprint" -> sprint(p);
            case "gilet" -> vest(p);
            case "radar" -> radar(p, s);
            case "frappe" -> designator(p, s, "frappe");
            case "helico" -> heli(p, s);
            case "soins" -> placeItem(p, s, "soins");
            case "radar_equipe" -> teamRadar(p, s);
            case "iem" -> emp(p, s);
            case "adrenaline" -> adrenaline(p, s);
            case "loups" -> placeItem(p, s, "chenil");
            case "drone" -> drone(p, s);
            case "bombardier" -> designator(p, s, "bombardier");
            case "invisible" -> invisible(p);
            case "fantome" -> ghost(p);
            case "ravito" -> placeItem(p, s, "ravito");
            case "balise" -> placeItem(p, s, "balise");
            case "cadeau" -> giftTrap(p, s);
            case "blizzard" -> blizzard(p, s);
            case "pere_noel" -> designator(p, s, "pere_noel");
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
        for (Placed pl : PLACED) {
            if (pl.session == s) {
                pl.ticks = pl.life;
            }
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (UUID id : s.getPlayerUUIDs()) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) {
                    stripItems(p);
                }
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

    private static final float DOG_HP = 30f;
    private static final double DOG_DAMAGE = 5;

    private static void setAttr(net.minecraft.world.entity.LivingEntity e, net.minecraft.world.entity.ai.attributes.Attribute a, double v) {
        var inst = e.getAttribute(a);
        if (inst != null) {
            inst.setBaseValue(v);
        }
    }

    /** Chien d'attaque (30 PV, armure, 5 degats, rapide) qui traque les ennemis 40 s ; ses kills reviennent au joueur. */
    private static void spawnDog(ServerPlayer p, GameSession s, Vec3 at, int i) {
        ServerLevel level = p.serverLevel();
        net.minecraft.world.entity.animal.Wolf w = EntityType.WOLF.create(level);
        if (w == null) {
            return;
        }
        double a = i * Math.PI * 2 / DOG_COUNT;
        w.moveTo(at.x + Math.cos(a) * 1.2, at.y, at.z + Math.sin(a) * 1.2, (float) Math.toDegrees(a), 0f);
        w.tame(p);
        w.addTag(DOG_TAG);
        w.setPersistenceRequired();
        w.setCustomName(Component.literal("Chien de " + p.getName().getString()));
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, DOG_HP);
        w.setHealth(DOG_HP);
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE, DOG_DAMAGE);
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, 0.42);
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR, 6);
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE, 0.6);
        setAttr(w, net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE, 48);
        if (level.addFreshEntity(w)) {
            PETS.add(new Pet(w, p.getUUID(), s, DOG_TICKS));
            level.sendParticles(ParticleTypes.POOF, at.x, at.y + 0.5, at.z, 8, 0.3, 0.3, 0.3, 0.02);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.WOLF_GROWL, SoundSource.HOSTILE, 1f, 1f);
        }
    }

    /**
     * Drone kamikaze Superb Warfare : le drone apparait deja lie au joueur, le moniteur lie et la roquette
     * RPG (a accrocher au drone, clic droit dessus) arrivent juste apres, sans message par etape.
     */
    /** Bonus Drone kamikaze de la Survie. */
    public static void coopDrone(ServerPlayer p, GameSession s) {
        drone(p, s);
    }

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
        String droneId = d.getStringUUID();
        UUID owner = p.getUUID();
        // Moniteur puis roquette presque aussitot (2 ticks : le drone doit d'abord exister cote client).
        later(p.server, 2, () -> {
            ServerPlayer o = p.server.getPlayerList().getPlayer(owner);
            if (o != null && !d.isRemoved()) {
                net.minecraft.world.item.ItemStack m = new net.minecraft.world.item.ItemStack(monitor);
                m.getOrCreateTag().putBoolean("Linked", true);
                m.getOrCreateTag().putString("LinkedDrone", droneId);
                o.getInventory().add(m);
                o.getInventory().add(new net.minecraft.world.item.ItemStack(rocket));
            }
        });
    }

    /** 10 explosions en ligne, centrees sur le point marque, dans l'axe ou le joueur regardait. */
    private static void bomber(ServerPlayer p, GameSession s, Vec3 target, Vec3 look) {
        ServerLevel level = p.serverLevel();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        if (dir.lengthSqr() < 1e-4) {
            dir = new Vec3(0, 0, 1);
        }
        dir = dir.normalize();
        List<Vec3> pts = new ArrayList<>();
        for (int i = 0; i < BOMBER_SHELLS; i++) {
            double off = (i - (BOMBER_SHELLS - 1) / 2.0) * 4;
            double x = target.x + dir.x * off;
            double z = target.z + dir.z * off;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
            pts.add(new Vec3(x, y, z));
        }
        STRIKES.add(new Strike(p, s, target, pts, BOMBER_SHELLS));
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
    private static void restock(ServerPlayer p) {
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

    /** Joueur dont le prochain awardKillXp est a ignorer (il vient de tuer un chien), et tick de l'enregistrement. */
    private static UUID skipXpFor;
    private static long skipXpAt;

    public static void skipNextKillXp(ServerPlayer p) {
        skipXpFor = p.getUUID();
        skipXpAt = p.serverLevel().getGameTime();
    }

    public static boolean consumeSkipKillXp(ServerPlayer p) {
        boolean skip = p.getUUID().equals(skipXpFor) && p.serverLevel().getGameTime() == skipXpAt;
        if (skip) {
            skipXpFor = null;
        }
        return skip;
    }

    /** Un chien tue ne lache pas d'orbes d'XP. */
    @SubscribeEvent
    public static void onPetXp(net.minecraftforge.event.entity.living.LivingExperienceDropEvent e) {
        if (e.getEntity().getTags().contains(DOG_TAG)) {
            e.setCanceled(true);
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
        // Enregistre AVANT l'ajout au monde : onJoin annule toute entite TRAP_TAG inconnue (anti-orphelins).
        Strike st = new Strike(p, s, stand.position(), List.of(), 1);
        st.festive = true;
        Trap trap = new Trap(stand, st);
        TRAPS.add(trap);
        if (!level.addFreshEntity(stand)) {
            TRAPS.remove(trap);
        } else {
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

    /** Livraison du Pere Noel : grelots puis 8 cadeaux explosifs autour du point marque. */
    private static void santa(ServerPlayer p, GameSession s, Vec3 target) {
        Strike st = new Strike(p, s, target, List.of(), SANTA_SHELLS);
        st.festive = true;
        STRIKES.add(st);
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

    // ------------------------------------------------------------------ designateur

    /** Tag NBT du designateur (valeur : frappe, bombardier, pere_noel). */
    private static final String STRIKE_ITEM = "FlStrike";
    /** Tag NBT d'un objet a poser (valeur : ravito, soins, chenil, balise). */
    private static final String PLACE_ITEM = "FlPlace";
    /** Tick serveur au-dela duquel l'objet de serie disparait. */
    private static final String EXPIRE = "FlExpire";
    private static final int DESIGNATOR_TICKS = 20 * 30;
    /** Joueurs qui portent un objet de serie a duree limitee. */
    private static final Set<UUID> TIMED = new HashSet<>();

    private static String strikeName(String kind) {
        return switch (kind) {
            case "bombardier" -> "BOMBARDIER";
            case "pere_noel" -> "LIVRAISON DU PÈRE NOËL";
            default -> "FRAPPE D'ARTILLERIE";
        };
    }

    /**
     * Frappe, bombardier, Pere Noel : le joueur recoit un indicateur d'artillerie Superb Warfare.
     * Clic droit maintenu = visee a la lunette, relacher = la cible est marquee et la frappe part.
     * L'objet disparait apres usage ou au bout de 30 s.
     */
    private static void designator(ServerPlayer p, GameSession s, String kind) {
        net.minecraft.world.item.Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "artillery_indicator"));
        if (it == null || it == net.minecraft.world.item.Items.AIR) {
            launch(p, s, kind, aimPoint(p), p.getLookAngle());
            return;
        }
        net.minecraft.world.item.ItemStack st = new net.minecraft.world.item.ItemStack(it);
        st.getOrCreateTag().putString(STRIKE_ITEM, kind);
        st.getOrCreateTag().putLong(EXPIRE, (long) p.server.getTickCount() + DESIGNATOR_TICKS);
        st.setHoverName(Component.literal("Désignateur · " + strikeName(kind)).withStyle(x -> x.withItalic(false).withColor(0xFF6A3D)));
        if (!p.getInventory().add(st)) {
            launch(p, s, kind, aimPoint(p), p.getLookAngle());
            return;
        }
        TIMED.add(p.getUUID());
        Chat.send(p, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, strikeName(kind)))
                .append(Chat.muted("  (série) · désignateur : maintiens clic droit pour viser, relâche pour marquer · 30 s")));
        p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.8f, 1.4f);
    }

    private static void launch(ServerPlayer p, GameSession s, String kind, Vec3 target, Vec3 look) {
        switch (kind) {
            case "bombardier" -> bomber(p, s, target, look);
            case "pere_noel" -> santa(p, s, target);
            default -> STRIKES.add(new Strike(p, s, target, List.of(), STRIKE_SHELLS));
        }
        announce(p, s, strikeName(kind), true);
    }

    /** Relache du clic droit avec le designateur : cible marquee. */
    @SubscribeEvent
    public static void onDesignatorRelease(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Stop e) {
        if (useDesignator(e.getEntity(), e.getItem())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDesignatorFinish(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Finish e) {
        if (useDesignator(e.getEntity(), e.getItem())) {
            e.setResultStack(net.minecraft.world.item.ItemStack.EMPTY);
        }
    }

    private static boolean useDesignator(Entity who, net.minecraft.world.item.ItemStack st) {
        if (!(who instanceof ServerPlayer p) || !st.hasTag() || !st.getTag().contains(STRIKE_ITEM)) {
            return false;
        }
        String kind = st.getTag().getString(STRIKE_ITEM);
        st.setCount(0);
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        if (!enabled(s)) {
            return true;
        }
        Vec3 target = aimPoint(p);
        p.serverLevel().sendParticles(ParticleTypes.FLAME, target.x, target.y + 0.2, target.z, 12, 0.3, 0.1, 0.3, 0.01);
        p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.MASTER, 1f, 1.8f);
        launch(p, s, kind, target, p.getLookAngle());
        return true;
    }

    private static final net.minecraft.core.particles.DustParticleOptions ZONE =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.25f, 1f, 0.35f), 1.6f);
    /** Rayon touche par la frappe et le Pere Noel : obus jusqu'a 6 blocs du centre + souffle. */
    private static final double STRIKE_ZONE = 8;

    /**
     * Pendant la visee au designateur : la zone qui sera touchee est dessinee en vert au sol,
     * visible du seul tireur (cercle pour la frappe / le Pere Noel, couloir pour le bombardier).
     */
    private static void tickPreview(MinecraftServer server) {
        if (server.getTickCount() % 3 != 0 || TIMED.isEmpty()) {
            return;
        }
        for (UUID id : TIMED) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || !p.isUsingItem()) {
                continue;
            }
            net.minecraft.world.item.ItemStack st = p.getUseItem();
            if (!st.hasTag() || !st.getTag().contains(STRIKE_ITEM)) {
                continue;
            }
            ServerLevel level = p.serverLevel();
            Vec3 target = aimPoint(p);
            List<Vec3> pts = new ArrayList<>();
            if ("bombardier".equals(st.getTag().getString(STRIKE_ITEM))) {
                Vec3 dir = new Vec3(p.getLookAngle().x, 0, p.getLookAngle().z);
                dir = dir.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : dir.normalize();
                Vec3 side = new Vec3(-dir.z, 0, dir.x);
                double half = (BOMBER_SHELLS - 1) / 2.0 * 4 + 3;
                for (double t = -half; t <= half; t += 1.5) {
                    pts.add(target.add(dir.scale(t)).add(side.scale(3)));
                    pts.add(target.add(dir.scale(t)).add(side.scale(-3)));
                }
                for (double w = -3; w <= 3; w += 1.5) {
                    pts.add(target.add(dir.scale(half)).add(side.scale(w)));
                    pts.add(target.add(dir.scale(-half)).add(side.scale(w)));
                }
            } else {
                int n = 40;
                for (int i = 0; i < n; i++) {
                    double a = i * Math.PI * 2 / n;
                    pts.add(target.add(Math.cos(a) * STRIKE_ZONE, 0, Math.sin(a) * STRIKE_ZONE));
                }
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI * 2 / 12;
                    pts.add(target.add(Math.cos(a) * 1.2, 0, Math.sin(a) * 1.2));
                }
            }
            for (Vec3 pt : pts) {
                // Pose chaque point sur le relief.
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(pt.x), Mth.floor(pt.z));
                double py = Math.abs(y - target.y) < 12 ? y + 0.15 : target.y + 0.15;
                level.sendParticles(p, ZONE, true, pt.x, py, pt.z, 1, 0, 0, 0, 0);
            }
        }
    }

    /** Retire les objets de serie expires (designateur 30 s). */
    private static void tickTimed(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0 || TIMED.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        Iterator<UUID> it = TIMED.iterator();
        while (it.hasNext()) {
            ServerPlayer p = server.getPlayerList().getPlayer(it.next());
            if (p == null) {
                it.remove();
                continue;
            }
            boolean left = false;
            boolean expired = false;
            var inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                net.minecraft.world.item.ItemStack st = inv.getItem(i);
                if (!st.hasTag() || !st.getTag().contains(EXPIRE)) {
                    continue;
                }
                if (st.getTag().getLong(EXPIRE) <= now) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                    expired = true;
                } else {
                    left = true;
                }
            }
            if (expired) {
                Chat.send(p, Chat.Tag.SERIE, "Désignateur expiré : frappe perdue.");
            }
            if (!left) {
                it.remove();
            }
        }
    }

    /** Objets de serie (designateur, objets a poser, moniteur d'helico) retires en fin de partie. */
    private static void stripItems(ServerPlayer p) {
        p.getInventory().clearOrCountMatchingItems(st -> st.hasTag()
                && (st.getTag().contains(STRIKE_ITEM) || st.getTag().contains(PLACE_ITEM) || st.getTag().contains(HELI_MONITOR)),
                -1, p.inventoryMenu.getCraftSlots());
    }

    // ------------------------------------------------------------------ series a poser

    private static final String PLACE_TAG = "fl_ks_place";
    private static final int RAVITO_TICKS = 20 * 60;
    private static final int SOINS_TICKS = 20 * 20;
    private static final double SOINS_RADIUS = 5;
    private static final int BEACON_TICKS = 20 * 120;
    private static final int BEACON_HITS = 3;
    private static final List<Placed> PLACED = new ArrayList<>();
    /** Balise de reapparition active de chaque joueur (une seule). */
    private static final Map<UUID, Placed> BEACONS = new HashMap<>();

    private static final class Placed {
        final String kind;
        final UUID owner;
        final String ownerName;
        final GameSession session;
        final ServerLevel level;
        final net.minecraft.core.BlockPos pos;
        final int life;
        final Set<UUID> used = new HashSet<>();
        Entity display;
        Entity hitbox;
        boolean light;
        int ticks;
        int hits;

        Placed(String kind, ServerPlayer owner, GameSession session, net.minecraft.core.BlockPos pos, int life) {
            this.kind = kind;
            this.owner = owner.getUUID();
            this.ownerName = owner.getName().getString();
            this.session = session;
            this.level = owner.serverLevel();
            this.pos = pos;
            this.life = life;
        }

        Vec3 center() {
            return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        }
    }

    private static String placeName(String kind) {
        return switch (kind) {
            case "soins" -> "SOINS D'ÉQUIPE";
            case "chenil" -> "CHIENS D'ATTAQUE";
            case "balise" -> "BALISE DE RÉAPPARITION";
            default -> "RAVITAILLEMENT";
        };
    }

    private static net.minecraft.world.item.Item placeIcon(String kind) {
        return switch (kind) {
            case "soins" -> net.minecraft.world.item.Items.LIME_STAINED_GLASS;
            case "chenil" -> net.minecraft.world.item.Items.COMPOSTER;
            case "balise" -> net.minecraft.world.item.Items.BEACON;
            default -> net.minecraft.world.item.Items.BARREL;
        };
    }

    private static net.minecraft.world.level.block.state.BlockState placeBlock(String kind) {
        return switch (kind) {
            case "soins" -> net.minecraft.world.level.block.Blocks.LIME_STAINED_GLASS.defaultBlockState();
            case "chenil" -> net.minecraft.world.level.block.Blocks.COMPOSTER.defaultBlockState();
            case "balise" -> net.minecraft.world.level.block.Blocks.BEACON.defaultBlockState();
            default -> net.minecraft.world.level.block.Blocks.BARREL.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.BarrelBlock.FACING, net.minecraft.core.Direction.UP);
        };
    }

    /** Donne l'objet a poser ; inventaire plein = pose immediate aux pieds. */
    private static void placeItem(ServerPlayer p, GameSession s, String kind) {
        net.minecraft.world.item.ItemStack st = new net.minecraft.world.item.ItemStack(placeIcon(kind));
        st.getOrCreateTag().putString(PLACE_ITEM, kind);
        st.setHoverName(Component.literal("Poser · " + placeName(kind)).withStyle(x -> x.withItalic(false).withColor(0x7CFC9A)));
        if (!p.getInventory().add(st)) {
            place(p, s, kind, p.blockPosition());
            return;
        }
        Chat.send(p, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, placeName(kind)))
                .append(Chat.muted("  (série) · clic droit sur le sol pour poser")));
        p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.8f, 1.4f);
    }

    /** Clic droit sur un bloc avec un objet a poser. */
    @SubscribeEvent
    public static void onPlaceClick(PlayerInteractEvent.RightClickBlock e) {
        net.minecraft.world.item.ItemStack st = e.getItemStack();
        if (!st.hasTag() || !st.getTag().contains(PLACE_ITEM)) {
            return;
        }
        e.setCanceled(true);
        e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        if (!(e.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        if (!enabled(s)) {
            return;
        }
        net.minecraft.core.BlockPos at = e.getPos().above();
        if (e.getFace() != net.minecraft.core.Direction.UP || !p.level().getBlockState(at).canBeReplaced()
                || !p.level().getBlockState(at.above()).canBeReplaced()) {
            p.displayClientMessage(Component.literal("Vise le dessus d'un bloc dégagé.").withStyle(x -> x.withColor(0xFF6A3D)), true);
            return;
        }
        String kind = st.getTag().getString(PLACE_ITEM);
        if ("balise".equals(kind) && BEACONS.containsKey(p.getUUID())) {
            p.displayClientMessage(Component.literal("Tu as déjà une balise active.").withStyle(x -> x.withColor(0xFF6A3D)), true);
            return;
        }
        if (place(p, s, kind, at)) {
            st.shrink(1);
        }
    }

    /** Clic droit dans le vide avec un objet a poser : rien (pas de lancer d'objet). */
    @SubscribeEvent
    public static void onPlaceAir(PlayerInteractEvent.RightClickItem e) {
        net.minecraft.world.item.ItemStack st = e.getItemStack();
        if (st.hasTag() && st.getTag().contains(PLACE_ITEM)) {
            e.setCanceled(true);
        }
    }

    private static boolean place(ServerPlayer p, GameSession s, String kind, net.minecraft.core.BlockPos at) {
        ServerLevel level = p.serverLevel();
        int life = switch (kind) {
            case "soins" -> SOINS_TICKS;
            case "chenil" -> DOG_TICKS;
            case "balise" -> BEACON_TICKS;
            default -> RAVITO_TICKS;
        };
        Placed pl = new Placed(kind, p, s, at, life);
        Vec3 c = pl.center();
        // Visuel : bloc d'affichage (sans collision), centre sur la case, a 80 %.
        Entity disp = EntityType.BLOCK_DISPLAY.create(level);
        Entity box = EntityType.INTERACTION.create(level);
        if (disp == null || box == null) {
            return false;
        }
        disp.moveTo(c.x, c.y, c.z, 0f, 0f);
        net.minecraft.nbt.CompoundTag t = disp.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        t.put("block_state", net.minecraft.nbt.NbtUtils.writeBlockState(placeBlock(kind)));
        net.minecraft.nbt.CompoundTag tr = new net.minecraft.nbt.CompoundTag();
        tr.put("left_rotation", floats(0, 0, 0, 1));
        tr.put("right_rotation", floats(0, 0, 0, 1));
        tr.put("translation", floats(-0.4f, 0, -0.4f));
        tr.put("scale", floats(0.8f, 0.8f, 0.8f));
        t.put("transformation", tr);
        disp.load(t);
        disp.addTag(PLACE_TAG);
        // Zone cliquable / frappable.
        box.moveTo(c.x, c.y, c.z, 0f, 0f);
        net.minecraft.nbt.CompoundTag bt = box.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        bt.putFloat("width", 0.9f);
        bt.putFloat("height", 0.9f);
        bt.putBoolean("response", true);
        box.load(bt);
        box.addTag(PLACE_TAG);
        pl.display = disp;
        pl.hitbox = box;
        PLACED.add(pl);
        if (!level.addFreshEntity(disp) || !level.addFreshEntity(box)) {
            PLACED.remove(pl);
            disp.discard();
            box.discard();
            return false;
        }
        if ("balise".equals(kind)) {
            BEACONS.put(p.getUUID(), pl);
            if (level.getBlockState(at).isAir()) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState(), 3);
                pl.light = true;
            }
        }
        level.playSound(null, c.x, c.y, c.z, SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 1f, 0.9f);
        announce(p, s, placeName(kind), "chenil".equals(kind));
        switch (kind) {
            case "ravito" -> Chat.send(p, Chat.Tag.SERIE, "Caisse posée : toi et tes alliés, clic droit dessus pour se ravitailler (60 s).");
            case "soins" -> Chat.send(p, Chat.Tag.SERIE, "Station de soins : régénère les alliés à 5 blocs pendant 20 s.");
            case "balise" -> Chat.send(p, Chat.Tag.SERIE, "Balise posée : à ta prochaine mort, tu réapparais dessus (2 min, 3 coups ennemis la détruisent).");
            default -> {
            }
        }
        if ("ravito".equals(kind) || "soins".equals(kind)) {
            for (ServerPlayer a : allies(s, p)) {
                if (a != p) {
                    Chat.send(a, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, placeName(kind)))
                            .append(Chat.muted("  posé par " + p.getName().getString())));
                }
            }
        }
        return true;
    }

    private static net.minecraft.nbt.ListTag floats(float... v) {
        net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
        for (float f : v) {
            l.add(net.minecraft.nbt.FloatTag.valueOf(f));
        }
        return l;
    }

    private static void removePlaced(Placed pl) {
        if (pl.display != null && !pl.display.isRemoved()) {
            pl.display.discard();
        }
        if (pl.hitbox != null && !pl.hitbox.isRemoved()) {
            pl.hitbox.discard();
        }
        if (pl.light && pl.level.getBlockState(pl.pos).is(net.minecraft.world.level.block.Blocks.LIGHT)) {
            pl.level.setBlock(pl.pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
        Vec3 c = pl.center();
        pl.level.sendParticles(ParticleTypes.POOF, c.x, c.y + 0.5, c.z, 10, 0.3, 0.3, 0.3, 0.02);
        if (BEACONS.get(pl.owner) == pl) {
            BEACONS.remove(pl.owner);
        }
    }

    private static void tickPlaced(MinecraftServer server) {
        Iterator<Placed> it = PLACED.iterator();
        while (it.hasNext()) {
            Placed pl = it.next();
            pl.ticks++;
            if (pl.ticks >= pl.life || pl.session.getState() != MatchState.PLAYING
                    || pl.display.isRemoved() || pl.hitbox.isRemoved()) {
                if ("balise".equals(pl.kind) && pl.ticks >= pl.life) {
                    ServerPlayer o = server.getPlayerList().getPlayer(pl.owner);
                    if (o != null) {
                        Chat.send(o, Chat.Tag.SERIE, "Ta balise de réapparition s'est éteinte.");
                    }
                }
                removePlaced(pl);
                it.remove();
                continue;
            }
            Vec3 c = pl.center();
            ServerPlayer owner = server.getPlayerList().getPlayer(pl.owner);
            switch (pl.kind) {
                case "soins" -> {
                    if (pl.ticks % 10 == 0) {
                        pl.level.sendParticles(ParticleTypes.HAPPY_VILLAGER, c.x, c.y + 0.6, c.z, 6, SOINS_RADIUS * 0.5, 0.2, SOINS_RADIUS * 0.5, 0);
                        if (owner != null) {
                            for (ServerPlayer a : allies(pl.session, owner)) {
                                if (a.level() == pl.level && a.position().distanceToSqr(c) <= SOINS_RADIUS * SOINS_RADIUS
                                        && a.getHealth() < a.getMaxHealth()) {
                                    a.heal(1.0f);
                                    pl.level.sendParticles(ParticleTypes.HEART, a.getX(), a.getY() + 2.1, a.getZ(), 1, 0.2, 0.1, 0.2, 0);
                                }
                            }
                        }
                    }
                }
                case "chenil" -> {
                    // Les chiens sortent du chenil l'un apres l'autre.
                    if (owner != null && pl.ticks % 10 == 5 && pl.ticks < 10 * DOG_COUNT) {
                        spawnDog(owner, pl.session, c, pl.ticks / 10);
                    }
                }
                case "balise" -> {
                    if (pl.ticks % 5 == 0) {
                        pl.level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.2, c.z, 2, 0.05, 1.0, 0.05, 0.01);
                    }
                }
                default -> {
                    if (pl.ticks % 40 == 0) {
                        pl.level.sendParticles(ParticleTypes.COMPOSTER, c.x, c.y + 1, c.z, 5, 0.3, 0.2, 0.3, 0);
                    }
                }
            }
        }
    }

    private static Placed placedOf(Entity e) {
        if (e == null || !e.getTags().contains(PLACE_TAG)) {
            return null;
        }
        for (Placed pl : PLACED) {
            if (pl.hitbox == e || pl.display == e) {
                return pl;
            }
        }
        return null;
    }

    /** Clic droit sur une serie posee : ravitaillement (proprietaire et allies, une fois chacun). */
    @SubscribeEvent
    public static void onPlacedInteract(PlayerInteractEvent.EntityInteract e) {
        if (!e.getTarget().getTags().contains(PLACE_TAG)) {
            return;
        }
        e.setCanceled(true);
        e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        Placed pl = placedOf(e.getTarget());
        if (pl == null || !(e.getEntity() instanceof ServerPlayer p) || e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) {
            return;
        }
        boolean friend = p.getUUID().equals(pl.owner) || !isEnemy(pl.session, pl.owner, p.getUUID());
        if ("ravito".equals(pl.kind) && friend) {
            if (!pl.used.add(p.getUUID())) {
                p.displayClientMessage(Component.literal("Déjà ravitaillé sur cette caisse.").withStyle(x -> x.withColor(0xAAAAAA)), true);
                return;
            }
            restock(p);
            p.playNotifySound(SoundEvents.ARMOR_EQUIP_GENERIC, SoundSource.PLAYERS, 1f, 1.1f);
            p.displayClientMessage(Component.literal("Ravitaillé : grenade et objets de ta classe.").withStyle(x -> x.withColor(0x7CFC9A)), true);
        } else if ("balise".equals(pl.kind) && p.getUUID().equals(pl.owner)) {
            int left = (pl.life - pl.ticks) / 20;
            p.displayClientMessage(Component.literal("Ta balise : réapparition ici à ta prochaine mort (" + left + " s).")
                    .withStyle(x -> x.withColor(0x7CFC9A)), true);
        }
    }

    /** Coup sur une serie posee : seule la balise se detruit (3 coups ennemis). */
    @SubscribeEvent
    public static void onPlacedAttack(net.minecraftforge.event.entity.player.AttackEntityEvent e) {
        if (!e.getTarget().getTags().contains(PLACE_TAG)) {
            return;
        }
        e.setCanceled(true);
        if (e.getEntity() instanceof ServerPlayer p) {
            hitPlaced(placedOf(e.getTarget()), p);
        }
    }

    private static void hitPlaced(Placed pl, Entity attacker) {
        if (pl == null || !"balise".equals(pl.kind) || attacker == null || !isEnemy(pl.session, pl.owner, attacker.getUUID())) {
            return;
        }
        Vec3 c = pl.center();
        pl.hits++;
        pl.level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_HIT, SoundSource.PLAYERS, 1f, 0.8f);
        if (attacker instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.literal("BALISE " + Math.max(0, BEACON_HITS - pl.hits) + " / " + BEACON_HITS)
                    .withStyle(x -> x.withColor(0xFF6A3D).withBold(true)), true);
        }
        if (pl.hits < BEACON_HITS) {
            return;
        }
        pl.level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.2f, 0.7f);
        removePlaced(pl);
        PLACED.remove(pl);
        ServerPlayer o = pl.level.getServer().getPlayerList().getPlayer(pl.owner);
        if (o != null) {
            Chat.send(o, Chat.Tag.SERIE, Component.empty().append(Chat.text("Ta balise a été détruite par "))
                    .append(Chat.hl(Chat.Tag.SERIE, attacker.getName().getString())));
        }
    }

    /** Apres une reapparition cmm : le proprietaire d'une balise reapparait dessus, une seule fois. */
    public static void afterRespawn(GameSession s, ServerPlayer p) {
        Placed pl = BEACONS.get(p.getUUID());
        if (pl == null || pl.session != s || s.getState() != MatchState.PLAYING || !PLACED.contains(pl)) {
            return;
        }
        Vec3 c = pl.center();
        removePlaced(pl);
        PLACED.remove(pl);
        p.teleportTo(pl.level, c.x, c.y, c.z, p.getYRot(), p.getXRot());
        p.fallDistance = 0;
        pl.level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1, c.z, 30, 0.3, 1, 0.3, 0.05);
        Chat.send(p, Chat.Tag.SERIE, "Réapparition sur ta balise.");
    }

    /** Obus du canon de l'helico : les allies du tireur et lui-meme sont epargnes. */
    @SubscribeEvent
    public static void onGunnerHit(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        if (!(e.getSource().getEntity() instanceof ServerPlayer sp) || !isHeli(sp.getVehicle())
                || !(e.getEntity() instanceof ServerPlayer v)) {
            return;
        }
        Heli h = find(sp.getVehicle());
        if (v == sp || (h != null && !isEnemy(h.session, sp.getUUID(), v.getUUID()))) {
            e.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ frappe d'artillerie

    /** Bloc regarde (150 blocs max), ou 40 blocs devant soi a defaut. */
    private static Vec3 aimPoint(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(150));
        HitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : eye.add(p.getLookAngle().scale(40));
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
        if (IN_STRIKE.get() != null || isHeli(direct) || isHeli(killer.getVehicle())) {
            return true;
        }
        if (direct != null && (direct.getTags().contains(DOG_TAG) || direct.getTags().contains(DRONE_TAG))) {
            return true;
        }
        // Drone kamikaze pilote depuis le moniteur.
        ResourceLocation held = ForgeRegistries.ITEMS.getKey(killer.getMainHandItem().getItem());
        return held != null && "superbwarfare".equals(held.getNamespace()) && "monitor".equals(held.getPath());
    }

    /**
     * Mi-28 qui tourne seul au-dessus de la carte (3 min) sans tirer. Le joueur recoit un moniteur :
     * clic droit = il monte au poste du tireur (canon 30 mm seul), touche de descente = retour au sol.
     */
    private static void heli(ServerPlayer p, GameSession s) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(HELI_TYPE);
        net.minecraft.world.item.Item monitor = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "monitor"));
        long inMatch = HELIS.stream().filter(h -> h.session == s).count();
        if (type == null || !HELI_TYPE.equals(ForgeRegistries.ENTITY_TYPES.getKey(type)) || inMatch >= MAX_HELIS_PER_MATCH
                || monitor == null || monitor == net.minecraft.world.item.Items.AIR) {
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
        refillAmmo(e);
        HELIS.add(h);
        announce(p, s, "HÉLICO DE COMBAT", true);
        net.minecraft.world.item.ItemStack m = new net.minecraft.world.item.ItemStack(monitor);
        m.getOrCreateTag().putString(HELI_MONITOR, e.getStringUUID());
        m.setHoverName(Component.literal("Moniteur · Hélico de combat").withStyle(st -> st.withItalic(false).withColor(0xFFB347)));
        if (p.getInventory().add(m)) {
            Chat.send(p, Chat.Tag.SERIE, "Clic droit avec le moniteur : tu montes au canon de l'hélico. Touche de descente : retour au sol.");
        } else {
            board(p, h);
        }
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
        tickPlaced(server);
        tickTimed(server);
        tickPreview(server);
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
            release(server, h);
            e.discard();
            if (owner != null && h.ticks >= HELI_TICKS) {
                Chat.send(owner, Chat.Tag.SERIE, "Ton hélico quitte la zone.");
            }
            return false;
        }

        // Vol : orbite lente autour du centre, nez dans le sens de la marche. Aucun tir automatique.
        h.angle += 0.010;
        double bob = Math.sin(h.ticks * 0.05) * 0.6;
        double x = h.center.x + Math.cos(h.angle) * ORBIT_RADIUS;
        double z = h.center.z + Math.sin(h.angle) * ORBIT_RADIUS;
        float yaw = (float) (h.angle * (180 / Math.PI));
        spinRotors(e);
        e.setPos(x, h.center.y + bob, z);
        e.setDeltaMovement(Vec3.ZERO);
        e.setYRot(yaw);
        e.setYHeadRot(yaw);
        e.fallDistance = 0;

        if (owner == null || owner.getVehicle() != e) {
            return true;
        }
        // Le tireur reste au poste du canon : pas de siege pilote, pas de missiles.
        if (sbwSeat(e, owner) != GUNNER_SEAT) {
            sbwCall(e, "changeSeat", new Class<?>[]{Entity.class, int.class}, owner, GUNNER_SEAT);
        }
        // Arme 0 = canon, 1 = missiles guides (tant qu'il en reste), 2 = missiles a verrouillage (interdits).
        Object w = sbwCall(e, "getWeaponIndex", new Class<?>[]{int.class}, GUNNER_SEAT);
        if (w instanceof Integer wi && (wi > 1 || (wi == 1 && h.missiles <= 0))) {
            sbwCall(e, "setWeaponIndex", new Class<?>[]{int.class, int.class}, GUNNER_SEAT, 0);
            if (wi == 1 || h.ticks % 40 == 0) {
                owner.displayClientMessage(Component.literal(h.missiles <= 0 ? "Missiles épuisés : canon seulement." : "Arme non disponible.")
                        .withStyle(st -> st.withColor(0xFF6A3D)), true);
            }
        }
        if (owner.containerMenu != owner.inventoryMenu) {
            // Inventaire du vehicule (caisse de munitions creative) : ferme.
            owner.closeContainer();
        }
        if (h.ticks % 20 == 0) {
            refillAmmo(e);
            net.minecraft.world.item.Item box = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "creative_ammo_box"));
            if (box != null && box != net.minecraft.world.item.Items.AIR) {
                owner.getInventory().clearOrCountMatchingItems(st -> st.is(box), -1, owner.inventoryMenu.getCraftSlots());
            }
        }
        return true;
    }

    /** Monte le joueur au poste du tireur (il est d'abord amene a cote de l'helico). */
    private static void board(ServerPlayer p, Heli h) {
        Entity e = h.entity;
        if (e.isRemoved() || !p.isAlive() || p.isSpectator() || p.getVehicle() == e) {
            return;
        }
        if (p.isPassenger()) {
            p.stopRiding();
        }
        h.ground = p.position();
        p.teleportTo((ServerLevel) e.level(), e.getX(), e.getY() + 1, e.getZ(), p.getYRot(), p.getXRot());
        UUID id = p.getUUID();
        later(p.server, 2, () -> {
            ServerPlayer o = p.server.getPlayerList().getPlayer(id);
            if (o == null || e.isRemoved() || !o.isAlive() || !HELIS.contains(h)) {
                return;
            }
            java.util.function.Function<Entity, Integer> seat = x -> x == o ? GUNNER_SEAT : null;
            sbwCall(e, "setEntityIndexOverride", new Class<?>[]{java.util.function.Function.class}, seat);
            BOARDING.set(true);
            try {
                o.startRiding(e, true);
            } finally {
                BOARDING.remove();
                sbwCall(e, "setEntityIndexOverride", new Class<?>[]{java.util.function.Function.class}, (Object) null);
            }
            if (o.getVehicle() == e && sbwSeat(e, o) != GUNNER_SEAT) {
                sbwCall(e, "changeSeat", new Class<?>[]{Entity.class, int.class}, o, GUNNER_SEAT);
            }
            o.fallDistance = 0;
        });
    }

    /** Fait descendre le joueur de l'helico et le repose la ou il etait monte. */
    private static void land(ServerPlayer p, Heli h) {
        if (p.getVehicle() == h.entity) {
            p.stopRiding();
        }
        Vec3 g = h.ground;
        if (g != null && p.isAlive()) {
            p.teleportTo((ServerLevel) h.entity.level(), g.x, g.y, g.z, p.getYRot(), p.getXRot());
            p.fallDistance = 0;
        }
    }

    private static final ThreadLocal<Boolean> BOARDING = new ThreadLocal<>();

    /** Caisse de munitions creative dans le coffre du vehicule : canon a munitions illimitees. */
    private static void refillAmmo(Entity e) {
        net.minecraft.world.item.Item box = ForgeRegistries.ITEMS.getValue(new ResourceLocation("superbwarfare", "creative_ammo_box"));
        if (box == null || box == net.minecraft.world.item.Items.AIR) {
            return;
        }
        Object cur = sbwCall(e, "getItem", new Class<?>[]{int.class}, 0);
        if (!(cur instanceof net.minecraft.world.item.ItemStack st) || !st.is(box)) {
            sbwCall(e, "setItem", new Class<?>[]{int.class, net.minecraft.world.item.ItemStack.class}, 0, new net.minecraft.world.item.ItemStack(box));
        }
    }

    private static int sbwSeat(Entity e, Entity passenger) {
        Object r = sbwCall(e, "getSeatIndex", new Class<?>[]{Entity.class}, passenger);
        return r instanceof Integer i ? i : -1;
    }

    private static final Map<String, Method> SBW_METHODS = new HashMap<>();

    /** Appel reflexif d'une methode publique de VehicleEntity (Superb Warfare n'est pas une dependance de compilation). */
    private static Object sbwCall(Entity e, String name, Class<?>[] types, Object... args) {
        String key = e.getClass().getName() + "#" + name + types.length;
        try {
            Method m = SBW_METHODS.get(key);
            if (m == null) {
                m = e.getClass().getMethod(name, types);
                SBW_METHODS.put(key, m);
            }
            return m.invoke(e, args);
        } catch (Throwable t) {
            FallenLegion.LOGGER.debug("[Killstreaks] SBW {} : {}", name, t.toString());
            return null;
        }
    }

    /** Fin de l'helico : le tireur est redescendu au sol et le moniteur repris. */
    private static void release(MinecraftServer server, Heli h) {
        ServerPlayer o = server.getPlayerList().getPlayer(h.owner);
        if (o == null) {
            return;
        }
        if (o.getVehicle() == h.entity) {
            land(o, h);
        }
        String id = h.entity.getStringUUID();
        o.getInventory().clearOrCountMatchingItems(st -> st.hasTag() && id.equals(st.getTag().getString(HELI_MONITOR)), -1,
                o.inventoryMenu.getCraftSlots());
    }

    private static void downed(MinecraftServer server, Heli h, ServerPlayer by) {
        Entity e = h.entity;
        ServerLevel level = (ServerLevel) e.level();
        release(server, h);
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

    /**
     * Personne ne monte dans l'helico de serie, sauf son proprietaire via le moniteur. S'il en descend
     * (touche de descente Superb Warfare), il est repose au sol la ou il etait monte.
     */
    @SubscribeEvent
    public static void onMount(EntityMountEvent e) {
        if (!isHeli(e.getEntityBeingMounted()) || e.getLevel().isClientSide()) {
            return;
        }
        if (e.isMounting()) {
            if (!Boolean.TRUE.equals(BOARDING.get())) {
                e.setCanceled(true);
            }
            return;
        }
        Heli h = find(e.getEntityBeingMounted());
        if (h != null && e.getEntityMounting() instanceof ServerPlayer p && p.getUUID().equals(h.owner)) {
            later(p.server, 1, () -> {
                if (p.isAlive() && p.getVehicle() != h.entity) {
                    land(p, h);
                }
            });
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

    /** Moniteur de l'helico : clic droit = monter au canon. */
    @SubscribeEvent
    public static void onUseMonitor(PlayerInteractEvent.RightClickItem e) {
        net.minecraft.world.item.ItemStack st = e.getItemStack();
        if (!st.hasTag() || !st.getTag().contains(HELI_MONITOR)) {
            return;
        }
        e.setCanceled(true);
        e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        if (!(e.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        String id = st.getTag().getString(HELI_MONITOR);
        for (Heli h : HELIS) {
            if (h.entity.getStringUUID().equals(id) && h.owner.equals(p.getUUID()) && !h.entity.isRemoved()) {
                if (GameManager.getInstance().getSessionForPlayer(p.getUUID()) != h.session) {
                    break;
                }
                board(p, h);
                return;
            }
        }
        st.setCount(0);
        Chat.send(p, Chat.Tag.SERIE, "Ton hélico n'est plus là.");
    }

    /**
     * Projectile Superb Warfare (hors obus du canon) tire depuis un helico de serie : un missile de
     * moins. Au-dela du stock, il n'apparait pas.
     */
    private static boolean countMissile(Entity proj) {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(proj.getType());
        if (key == null || !"superbwarfare".equals(key.getNamespace()) || key.getPath().contains("cannon_shell")
                || isHeli(proj) || proj.getTags().contains(DRONE_TAG)
                || !(proj instanceof net.minecraft.world.entity.projectile.Projectile || key.getPath().contains("missile") || key.getPath().contains("rocket"))) {
            return false;
        }
        for (Heli h : HELIS) {
            if (h.entity.isRemoved() || h.entity.level() != proj.level() || proj.distanceToSqr(h.entity) > 12 * 12) {
                continue;
            }
            Entity gunner = null;
            for (Entity pass : h.entity.getPassengers()) {
                if (pass.getUUID().equals(h.owner)) {
                    gunner = pass;
                }
            }
            if (gunner == null) {
                continue;
            }
            if (proj instanceof net.minecraft.world.entity.projectile.Projectile pr && pr.getOwner() != null && pr.getOwner() != gunner) {
                continue;
            }
            if (h.missiles <= 0) {
                return true;
            }
            h.missiles--;
            if (gunner instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.literal("Missiles : " + h.missiles + " / " + HELI_MISSILES)
                        .withStyle(x -> x.withColor(0xFFB347).withBold(true)), true);
            }
            return false;
        }
        return false;
    }

    /** Un helico de serie recharge depuis la sauvegarde (arret serveur en pleine partie) est supprime. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && !HELIS.isEmpty() && countMissile(e.getEntity())) {
            e.setCanceled(true);
            return;
        }
        if (!e.getLevel().isClientSide() && isHeli(e.getEntity()) && !OWN_HELIS.contains(e.getEntity().getUUID())) {
            e.setCanceled(true);
        }
        if (!e.getLevel().isClientSide() && e.getEntity().getTags().contains(PLACE_TAG)
                && PLACED.stream().noneMatch(pl -> pl.display == e.getEntity() || pl.hitbox == e.getEntity())) {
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
            if (hurt != null && !hurt.level().isClientSide() && hurt.getTags().contains(PLACE_TAG)) {
                ev.setCanceled(true);
                hitPlaced(placedOf(hurt), (Entity) evAttacker.invoke(ev));
                return;
            }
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
