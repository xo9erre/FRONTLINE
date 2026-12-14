package fr.frontlinemain.mixin;

import com.codmatchmaking.loadout.CustomLoadout;
import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import fr.frontlinemain.Rewards;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A chaque apparition : les recompenses dont le rang n'est plus tenu sont retirees de la classe. */
@Mixin(value = TaczLoadoutBuilder.class, remap = false)
public abstract class LoadoutBuilderMixin {

    @Inject(method = "applyToPlayer", at = @At("HEAD"), cancellable = true)
    private static void frontline$apply(ServerPlayer player, CustomLoadout loadout, CallbackInfo ci) {
        if (Rewards.bypassApply || player == null || loadout == null) {
            return;
        }
        if (Rewards.applyFiltered(player, loadout)) {
            ci.cancel();
        }
    }
}
