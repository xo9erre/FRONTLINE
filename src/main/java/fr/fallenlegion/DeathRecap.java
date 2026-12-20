package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CDeathRecap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** A la mort d'un joueur en partie : lui envoie qui l'a tue, avec quelle arme, de combien loin, et la vie restante du tueur. */
public final class DeathRecap {
    private DeathRecap() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent e) {
        if (e.isCanceled() || !(e.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        if (!GameManager.getInstance().isPlayerInGame(victim.getUUID())) {
            return;
        }
        DamageSource src = e.getSource();
        Entity k = src.getEntity();
        if (k instanceof LivingEntity killer && killer != victim) {
            String name = killer instanceof ServerPlayer sp ? sp.getGameProfile().getName() : killer.getName().getString();
            String weapon;
            if (src.is(DamageTypeTags.IS_EXPLOSION)) {
                weapon = "Explosion";
            } else if (src.getDirectEntity() != null && src.getDirectEntity() != killer
                    && !src.getDirectEntity().getType().toString().contains("bullet")) {
                weapon = src.getDirectEntity().getName().getString();
            } else {
                ItemStack hand = killer.getMainHandItem();
                weapon = hand.isEmpty() ? "Mains nues" : "@" + Component.Serializer.toJson(WeaponNames.of(hand));
            }
            int dist = Math.round(victim.distanceTo(killer));
            FlNetwork.sendTo(victim, new S2CDeathRecap(name, weapon, dist, killer.getHealth() + killer.getAbsorptionAmount(),
                    killer.getMaxHealth(), ""));
        } else {
            String cause = src.is(DamageTypeTags.IS_FALL) ? "Chute" : src.is(DamageTypeTags.IS_FIRE) ? "Brûlé"
                    : src.is(DamageTypeTags.IS_EXPLOSION) ? "Explosion" : victim.getCombatTracker().getDeathMessage().getString();
            FlNetwork.sendTo(victim, new S2CDeathRecap("", "", 0, 0, 0, cause));
        }
    }
}
