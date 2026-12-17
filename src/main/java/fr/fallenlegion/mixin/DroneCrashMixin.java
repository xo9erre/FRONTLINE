package fr.fallenlegion.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drone Superb Warfare : le contact avec n'importe quelle entite en mouvement le fait exploser,
 * y compris son propre pilote (drone kamikaze de serie qui saute des qu'on le frole). Le drone
 * ignore desormais son pilote ; les autres entites declenchent toujours l'impact.
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.vehicle.DroneEntity")
public abstract class DroneCrashMixin {
    @Inject(method = "hitEntityCrash(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void fallenlegion$ignorePilot(Player controller, Entity target, CallbackInfo ci) {
        if (target != null && controller != null && target.getUUID().equals(controller.getUUID())) {
            ci.cancel();
        }
    }
}
