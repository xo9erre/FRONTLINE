package fr.fallenlegion.core.mixin;

import fr.fallenlegion.core.LrBridge;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cote client : les menus affichent enfin l'icone/texture des couteaux et grenades LR Tactical. */
@Mixin(targets = "com.codmatchmaking.client.TaczItemCache")
public abstract class TaczItemCacheMixin {

    @Inject(method = "buildWeaponStack", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private static void codlrfix$weaponStack(String weaponId, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack lr = LrBridge.buildStack(weaponId);
        if (!lr.isEmpty()) {
            cir.setReturnValue(lr);
        }
    }
}
