package fr.fallenlegion.mixin.client;

import fr.fallenlegion.client.GlowState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Contour rouge pour les ennemis reperes par le radar. */
@Mixin(Entity.class)
public abstract class GlowColorMixin {
    @Inject(method = "m_19876_" /* getTeamColor */, at = @At("HEAD"), cancellable = true, remap = false)
    private void fallenlegion$radarColor(CallbackInfoReturnable<Integer> cir) {
        if (GlowState.glowing(((Entity) (Object) this).getId())) {
            cir.setReturnValue(GlowState.COLOR);
        }
    }
}
