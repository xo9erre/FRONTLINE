package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Comptage des kills et morts par arme (dans les parties codmatchmaking uniquement, tous modes)
 * et des points ranked.
 *
 * Arme d'un kill : l'objet en main du tueur (armes TaCZ, couteaux LR...). Si le coup vient d'un
 * projectile qui n'est pas une balle TaCZ (grenade, couteau lance), c'est le projectile qui compte.
 * Arme d'une mort : l'objet que la victime avait en main.
 */
public final class StatsEvents {
    private StatsEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        GameSession session = GameManager.getInstance().getSessionForPlayer(victim.getUUID());
        if (session == null || session.getState() != MatchState.PLAYING) {
            return;
        }
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k && !k.getUUID().equals(victim.getUUID()) ? k : null;

        if (killer != null) {
            Entity direct = event.getSource().getDirectEntity();
            StatsStore.PlayerStats ks = StatsStore.get(killer.getUUID(), killer.getName().getString());
            if (direct != null && direct != killer && !isTaczBullet(direct)) {
                ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(direct.getType());
                String key = "entity:" + type;
                StatsStore.WeaponStat w = ks.weapons.computeIfAbsent(key, k -> new StatsStore.WeaponStat());
                w.kills++;
                if (w.name == null) {
                    w.name = Component.Serializer.toJson(direct.getType().getDescription());
                }
            } else {
                String key = record(ks, killer.getMainHandItem(), true);
                if (key != null) {
                    Camos.onKill(killer, ks, key, ks.weapons.get(key).kills);
                }
            }
            Challenges.onKill(killer, victim, session, event.getSource(), direct);
        }
        Medals.onPlayerDeath(victim, killer, session, event.getSource(), event.getSource().getDirectEntity());
        Killstreaks.onPlayerDeath(victim, killer, session, event.getSource().getDirectEntity());
        Quests.event(victim, Quests.Trigger.DEATHS, 1);
        StatsStore.PlayerStats vs = StatsStore.get(victim.getUUID(), victim.getName().getString());
        record(vs, victim.getMainHandItem(), false);

        if (RankedManager.isRanked(session)) {
            RankedManager.onKill(killer, victim);
        }
        StatsStore.markDirty();
    }

    private static boolean isTaczBullet(Entity e) {
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && "tacz".equals(id.getNamespace());
    }

    private static String record(StatsStore.PlayerStats ps, ItemStack held, boolean kill) {
        if (held.isEmpty() || BrKit.isTagged(held)) {
            return null;
        }
        String key = weaponKey(held);
        StatsStore.WeaponStat w = ps.weapons.computeIfAbsent(key, k -> new StatsStore.WeaponStat());
        if (kill) {
            w.kills++;
        } else {
            w.deaths++;
        }
        if (w.icon == null) {
            ItemStack icon = held.copy();
            icon.setCount(1);
            w.icon = icon.save(new CompoundTag()).toString();
            w.name = Component.Serializer.toJson(WeaponNames.of(held));
        }
        return key;
    }

    /** Cle stable d'une arme : id TaCZ / LR si present, sinon id de l'objet. */
    public static String weaponKey(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            for (String k : new String[]{"GunId", "MeleeWeaponId", "ThrowableId", "ConsumableId", "AttachmentId"}) {
                if (tag.contains(k, 8)) {
                    return k + ":" + tag.getString(k);
                }
            }
        }
        return "item:" + ForgeRegistries.ITEMS.getKey(stack.getItem());
    }

    /** Garde le skin du joueur pour l'afficher dans le classement meme quand il est hors ligne. */
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        StatsStore.PlayerStats ps = StatsStore.get(p.getUUID(), p.getName().getString());
        for (com.mojang.authlib.properties.Property prop : p.getGameProfile().getProperties().get("textures")) {
            ps.skinValue = prop.getValue();
            ps.skinSignature = prop.getSignature();
            StatsStore.markDirty();
            break;
        }
        // Rang tenu + position : le client en a besoin pour les recompenses ranked des loadouts.
        Rewards.syncRank(p);
        Cosmetics.sync(p);
        Killstreaks.resync(p);
        CaseBridge.sync(p, false);
        Referrals.onLogin(p);
        Quests.refresh(p);
        if (Noel.active() && fr.fallenlegion.net.FlNetwork.hasMod(p)) {
            Noel.sendMenu(p, false, -1);
            Noel.sendEvent(p, false);
        }
        Noel.deliver(p);
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Crates.onLogout(p);
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        StatsStore.load(event.getServer());
        Challenges.loadProgress(event.getServer());
        Seasons.load(event.getServer());
        Crates.loadData(event.getServer());
        CoopManager.cleanupCrates(event.getServer());
        StreakDefs.loadData(event.getServer());
        Referrals.loadData(event.getServer());
        Noel.loadData(event.getServer());
        Armors.onServerStarted(event.getServer());
        Quests.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        StatsStore.save();
        SurvieLobby.save();
        Challenges.saveIfDirty();
        Crates.saveIfDirty();
        Noel.saveIfDirty();
        Quests.saveIfDirty();
        SeasonPass.save();
        Clans.save();
        Armors.onServerStopped();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (event.phase != TickEvent.Phase.END || server == null) {
            return;
        }
        CaseBridge.tick(server);
        if (server.getTickCount() % 20 == 0) {
            Crates.tick(server);
            Noel.tick(server);
        }
        if (server.getTickCount() % 600 == 0) {
            Referrals.tick(server);
        }
        if (server.getTickCount() % 1200 == 0) {
            StatsStore.saveIfDirty();
            Challenges.saveIfDirty();
            Crates.saveIfDirty();
            Noel.saveIfDirty();
            Quests.saveIfDirty();
        }
    }
}
