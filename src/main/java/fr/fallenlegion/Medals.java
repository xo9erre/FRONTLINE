package fr.fallenlegion;

import com.codmatchmaking.game.GameSession;
import fr.fallenlegion.core.xp.XpSources;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CMedal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Medailles : bonus d'XP pour certaines actions pendant une partie (double kill, a travers un mur,
 * une balle deux kills...). Affichees sous le viseur (MedalHud), XP ajoutee a la progression cmm.
 * Le bonus de tir a la tete est deja donne par COD Matchmaking (xpHeadshotBonus) : pas de doublon ici.
 * Reglages : config/fallenlegion/medals.json.
 */
public final class Medals {
    private Medals() {
    }

    public static class Medal {
        public boolean enabled = true;
        public String name;
        public int xp;
        /** Couleur RGB du texte sur le HUD. */
        public int color;

        public Medal() {
        }

        Medal(String name, int xp, int color) {
            this.name = name;
            this.xp = xp;
            this.color = color;
        }
    }

    public static class Config {
        public boolean enabled = true;
        /** Delai max entre deux kills pour enchainer double / triple / multi kill. */
        public double multiKillSeconds = 4.0;
        /** Distance (blocs) a partir de laquelle un kill compte comme longue distance. */
        public double longShotDistance = 40;
        /** Kills sans mourir que la victime doit avoir pour le Briseur de serie. */
        public int streakEndMin = 3;
        /** Pas de medailles en Battle Royale / Infecte. */
        public boolean inBattleRoyale = true;
        public boolean inInfected = false;
        public Map<String, Medal> medals = defaults();
    }

    static Map<String, Medal> defaults() {
        Map<String, Medal> m = new LinkedHashMap<>();
        m.put("double", new Medal("DOUBLE KILL", 50, 0xFFD24A));
        m.put("triple", new Medal("TRIPLE KILL", 100, 0xFFA21F));
        m.put("multi", new Medal("MULTI KILL", 150, 0xFF5A1F));
        m.put("wallbang", new Medal("À TRAVERS LE MUR", 75, 0x6EC6FF));
        m.put("collateral", new Medal("COLLATÉRAL", 100, 0xC86BFF));
        m.put("longshot", new Medal("LONGUE DISTANCE", 50, 0x7CFF8A));
        m.put("revenge", new Medal("VENGEANCE", 40, 0xFF4B4B));
        m.put("firstblood", new Medal("PREMIER SANG", 50, 0xE02020));
        m.put("streakend", new Medal("BRISEUR DE SÉRIE", 60, 0xFF7A3D));
        m.put("knife", new Medal("AU COUTEAU", 40, 0xDDDDDD));
        return m;
    }

    private static Config config = new Config();

    public static void load() {
        Config c = Json.load("medals.json", Config.class, Config::new);
        if (c.medals == null) {
            c.medals = new LinkedHashMap<>();
        }
        // Medailles ajoutees dans une version plus recente : on complete sans toucher aux reglages existants.
        for (Map.Entry<String, Medal> e : defaults().entrySet()) {
            c.medals.putIfAbsent(e.getKey(), e.getValue());
        }
        c.multiKillSeconds = Math.max(0.5, c.multiKillSeconds);
        config = c;
        Json.save("medals.json", c);
    }

    // ------------------------------------------------------------------ etat

    /** Par tueur : tick du dernier kill, longueur de l'enchainement, balle du dernier kill. */
    private static final class Chain {
        long lastTick = -10_000;
        int count;
        int lastBulletId = Integer.MIN_VALUE;
    }

    private static final Map<UUID, Chain> CHAINS = new HashMap<>();
    /** Kills depuis la derniere mort (pour le Briseur de serie). */
    private static final Map<UUID, Integer> LIFE_KILLS = new HashMap<>();
    /** Dernier joueur qui t'a tue (pour la Vengeance). */
    private static final Map<UUID, UUID> LAST_KILLER = new HashMap<>();
    private static final Set<GameSession> FIRST_BLOOD = Collections.newSetFromMap(new WeakHashMap<>());

    public static void onMatchStart(GameSession s) {
        FIRST_BLOOD.remove(s);
        for (UUID id : s.getPlayerUUIDs()) {
            CHAINS.remove(id);
            LIFE_KILLS.remove(id);
            LAST_KILLER.remove(id);
        }
    }

    // ------------------------------------------------------------------ kills

    /** Appele par StatsEvents pour chaque mort de joueur dans une partie en cours (killer peut etre null). */
    public static void onPlayerDeath(ServerPlayer victim, ServerPlayer killer, GameSession session, DamageSource source, Entity direct) {
        int victimLife = LIFE_KILLS.getOrDefault(victim.getUUID(), 0);
        LIFE_KILLS.put(victim.getUUID(), 0);
        CHAINS.remove(victim.getUUID());
        if (killer == null) {
            return;
        }
        UUID kid = killer.getUUID();
        LIFE_KILLS.merge(kid, 1, Integer::sum);
        UUID previousKillerOfKiller = LAST_KILLER.get(kid);
        LAST_KILLER.put(victim.getUUID(), kid);
        if (!active(session)) {
            return;
        }

        List<String> got = new ArrayList<>();
        long now = killer.server.getTickCount();
        boolean bullet = isTaczBullet(direct);
        int bulletId = bullet ? direct.getId() : Integer.MIN_VALUE;

        Chain c = CHAINS.computeIfAbsent(kid, k -> new Chain());
        boolean sameShot = (bullet && bulletId == c.lastBulletId) || (bullet && now == c.lastTick);
        c.count = now - c.lastTick <= Math.round(config.multiKillSeconds * 20) ? c.count + 1 : 1;
        c.lastTick = now;
        c.lastBulletId = bulletId;

        if (!FIRST_BLOOD.contains(session)) {
            FIRST_BLOOD.add(session);
            got.add("firstblood");
        }
        if (c.count == 2) {
            got.add("double");
        } else if (c.count == 3) {
            got.add("triple");
        } else if (c.count >= 4) {
            got.add("multi");
        }
        if (sameShot) {
            got.add("collateral");
        }
        if (bullet && throughWall(killer, victim)) {
            got.add("wallbang");
        }
        if (killer.distanceTo(victim) >= config.longShotDistance && !source.is(DamageTypeTags.IS_EXPLOSION)) {
            got.add("longshot");
        }
        if (victim.getUUID().equals(previousKillerOfKiller)) {
            got.add("revenge");
            LAST_KILLER.remove(kid);
        }
        if (victimLife >= config.streakEndMin) {
            got.add("streakend");
        }
        if (isKnife(killer, direct)) {
            got.add("knife");
        }
        give(killer, got);
    }

    private static boolean active(GameSession s) {
        if (!config.enabled || s == null) {
            return false;
        }
        if (BrManager.isBrSession(s)) {
            return config.inBattleRoyale;
        }
        if (InfectedManager.isActive(s)) {
            return config.inInfected;
        }
        return true;
    }

    private static void give(ServerPlayer p, List<String> ids) {
        int total = 0;
        for (String id : ids) {
            Medal m = config.medals.get(id);
            if (m == null || !m.enabled) {
                continue;
            }
            FlNetwork.sendTo(p, new S2CMedal(m.name == null ? id.toUpperCase() : m.name, Math.max(0, m.xp), m.color));
            total += Math.max(0, m.xp);
        }
        if (total > 0) {
            // Pas de popup cmm ici (il affiche deja celui du kill) : le detail est sur le HUD des medailles.
            XpSources.award(p, total, null, false);
        }
    }

    // ------------------------------------------------------------------ detection

    private static boolean isTaczBullet(Entity e) {
        if (e == null) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && "tacz".equals(id.getNamespace());
    }

    /** Un bloc coupe la ligne de vue entre l'oeil du tireur et la victime (tete ET torse). */
    private static boolean throughWall(ServerPlayer killer, ServerPlayer victim) {
        Vec3 eye = killer.getEyePosition();
        Vec3 head = victim.getEyePosition();
        Vec3 chest = victim.position().add(0, victim.getBbHeight() * 0.5, 0);
        return blocked(killer, eye, head) && blocked(killer, eye, chest);
    }

    private static boolean blocked(ServerPlayer killer, Vec3 from, Vec3 to) {
        HitResult hit = killer.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, killer));
        return hit.getType() == HitResult.Type.BLOCK;
    }

    private static boolean isKnife(ServerPlayer killer, Entity direct) {
        if (direct != null && direct != killer) {
            return false;
        }
        ItemStack held = killer.getMainHandItem();
        String key = StatsEvents.weaponKey(held);
        return key.startsWith("MeleeWeaponId:") || held.getItem() instanceof SwordItem || held.getItem() instanceof AxeItem;
    }
}
