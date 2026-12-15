package fr.frontlinemain.mixin;

import com.codmatchmaking.loadout.CustomLoadout;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.frontlinemain.Camos;
import fr.frontlinemain.Rewards;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A chaque apparition : si la classe contient des recompenses dont le rang n'est plus tenu,
 * l'appel est annule et refait avec une copie filtree (codlrfix, qui complete les emplacements
 * d'objets en fin de methode, ne s'execute alors que pour l'appel filtre).
 * En fin d'appel, les armes prennent la couleur de leur camo.
 */
@Mixin(value = TaczLoadoutBuilder.class, remap = false)
public abstract class LoadoutBuilderMixin {

    @Inject(method = "applyToPlayer", at = @At("HEAD"), cancellable = true)
    private static void frontline$apply(ServerPlayer player, CustomLoadout loadout, CallbackInfo ci) {
        if (Rewards.bypassApply || player == null || loadout == null) {
            return;
        }
        CustomLoadout filtered = Rewards.filterAndWarn(player, loadout);
        if (filtered != loadout) {
            ci.cancel();
            Rewards.bypassApply = true;
            try {
                TaczLoadoutBuilder.applyToPlayer(player, filtered);
            } finally {
                Rewards.bypassApply = false;
            }
        }
    }

    @Inject(method = "applyToPlayer", at = @At("RETURN"))
    private static void frontline$camos(ServerPlayer player, CustomLoadout loadout, CallbackInfo ci) {
        if (player != null) {
            Camos.decorate(player);
        }
    }
}
