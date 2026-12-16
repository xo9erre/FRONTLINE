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
 * codmatchmaking en cours (toutes armes : TaCZ, couteaux, grenades), remises a zero a la mort,
 * au debut de chaque partie et en changeant de partie. Les kills de l'helico ne comptent pas
 * dans la serie de son proprietaire. Desactivees en Battle Royale et en Infecte.
 *
 * 3 kills : SPRINT  (Vitesse II 30 s)
 * 5 kills : RADAR   (ennemis a moins de 60 blocs en surbrillance, visibles par soi seul, 15 s)
 * 8 kills : HELICO  (AH-6 de Superb Warfare au centre de la carte pendant 3 min, IA de tir moyenne,
 *                    80 PV propres pour pouvoir l'abattre au fusil TaCZ)
 */
public final class Killstreaks {
    private Killstreaks() {
    }

    public static final int SPRINT = 3;
    public static final int RADAR = 5;
    public static final int HELI = 8;

    private static final String HELI_TAG = "fl_ks_heli";
    private static final ResourceLocation HELI_TYPE = new ResourceLocation("superbwarfare", "ah_6");
    private static final float HELI_HP = 80f;
    private static final int HELI_TICKS = 20 * 180;
    private static final int RADAR_TICKS = 20 * 15;
    private static final double RADAR_RANGE = 60;
    private static final double HELI_RANGE = 70;
    private static final double ORBIT_RADIUS = 14;
    private static final float SHOT_DAMAGE = 3.0f;
    private static final int MAX_HELIS_PER_MATCH = 2;

    private static final Map<UUID, Integer> STREAK = new HashMap<>();
    private static final Map<UUID, GameSession> STREAK_SESSION = new HashMap<>();
    private static final Map<UUID, Radar> RADARS = new HashMap<>();
    private static final List<Heli> HELIS = new ArrayList<>();
    /** Entites helico creees par ce systeme (les autres portant le tag sont des restes d'un arret serveur). */
    private static final Set<UUID> OWN_HELIS = new HashSet<>();

    private static final class Radar {
        final GameSession session;
        int left = RADAR_TICKS;

        Radar(GameSession session) {
            this.session = session;
        }
    }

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
        set(victim, 0, -1);
        RADARS.remove(victim.getUUID());
        if (killer == null || !enabled(session) || isHeli(direct)) {
            return;
        }
        if (STREAK_SESSION.get(killer.getUUID()) != session) {
            STREAK.put(killer.getUUID(), 0);
        }
        STREAK_SESSION.put(killer.getUUID(), session);
        int n = STREAK.getOrDefault(killer.getUUID(), 0) + 1;
        int earned = n == SPRINT ? 0 : n == RADAR ? 1 : n == HELI ? 2 : -1;
        set(killer, n, earned);
        switch (earned) {
            case 0 -> sprint(killer);
            case 1 -> radar(killer, session);
            case 2 -> heli(killer, session);
            default -> {
            }
        }
    }

    private static void set(ServerPlayer p, int n, int earned) {
        Integer old = STREAK.put(p.getUUID(), n);
        if (old == null || old != n || earned >= 0) {
            FlNetwork.sendTo(p, new S2CStreak(n, earned));
        }
    }

    /** Debut de partie : toutes les series de la session repartent de zero. */
    public static void onMatchStart(GameSession s) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        for (UUID id : s.getPlayerUUIDs()) {
            STREAK_SESSION.put(id, s);
            RADARS.remove(id);
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(id);
            if (p != null) {
                set(p, 0, -1);
            } else {
                STREAK.put(id, 0);
            }
        }
    }

    /** Fin de partie : l'helico repart, le radar s'eteint. */
    public static void onMatchEnd(GameSession s) {
        RADARS.values().removeIf(r -> r.session == s);
        for (Heli h : HELIS) {
            if (h.session == s) {
                h.ticks = HELI_TICKS;
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        STREAK.remove(e.getEntity().getUUID());
        STREAK_SESSION.remove(e.getEntity().getUUID());
        RADARS.remove(e.getEntity().getUUID());
    }

    // ------------------------------------------------------------------ recompenses

    private static void announce(ServerPlayer p, GameSession s, String what, boolean enemiesWarned) {
        Chat.send(p, Chat.Tag.SERIE, Component.empty().append(Chat.hl(Chat.Tag.SERIE, what))
                .append(Chat.muted("  (" + STREAK.getOrDefault(p.getUUID(), 0) + " kills)")));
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
        RADARS.put(p.getUUID(), new Radar(s));
        announce(p, s, "RADAR", true);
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
        List<ServerPlayer> out = new ArrayList<>();
        MinecraftServer server = level.getServer();
        for (UUID id : s.getPlayerUUIDs()) {
            ServerPlayer o = server.getPlayerList().getPlayer(id);
            if (o == null || o.level() != level || !o.isAlive() || o.isSpectator() || !isEnemy(s, owner, id)) {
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
            if (r.left % 10 == 0) {
                List<ServerPlayer> list = enemies(r.session, p.getUUID(), p.serverLevel(), p.position(), RADAR_RANGE);
                int[] ids = new int[list.size()];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = list.get(i).getId();
                }
                FlNetwork.sendTo(p, new S2CGlow(ids, 25));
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
    }

    // ------------------------------------------------------------------ PV propres

    private static Method getHealth;
    private static Method setHealth;
    private static Method getMaxHealth;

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
        if (s == null) {
            return false;
        }
        switch (what) {
            case "sprint" -> sprint(p);
            case "radar" -> radar(p, s);
            case "helico" -> heli(p, s);
            default -> {
                return false;
            }
        }
        return true;
    }
}
