package fr.fallenlegion.mixin.client;

import fr.fallenlegion.client.GlowState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Radar de serie : contour visible par ce client seul. */
@Mixin(Minecraft.class)
public abstract class GlowMixin {
    @Inject(method = "m_91314_" /* shouldEntityAppearGlowing */, at = @At("HEAD"), cancellable = true, remap = false)
    private void fallenlegion$radarGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (GlowState.glowing(entity.getId())) {
            cir.setReturnValue(true);
        }
    }
}
