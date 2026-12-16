package fr.fallenlegion.core.mixin;

import java.util.Map;

import fr.fallenlegion.core.LrBridge;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cote serveur : donne reellement les couteaux/grenades LR Tactical au spawn. */
@Mixin(targets = "com.codmatchmaking.loadout.TaczLoadoutBuilder")
public abstract class LoadoutBuilderMixin {

    /** Slot primaire/secondaire : si l'id est un objet LR Tactical, on ne le traite pas comme une arme TACZ. */
    @Inject(method = "buildGunStack", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private static void codlrfix$gun(String weaponId, Map<String, String> attachments,
                                     CallbackInfoReturnable<ItemStack> cir) {
        ItemStack lr = LrBridge.buildStack(weaponId);
        if (!lr.isEmpty()) {
            cir.setReturnValue(lr);
        }
    }

    /** Slot grenade : si l'id est un couteau/une grenade LR Tactical, on fabrique l'objet LR (avant la logique d'origine). */
    @Inject(method = "buildGrenadeStack", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private static void codlrfix$grenade(String grenadeId, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack lr = LrBridge.buildStack(grenadeId);
        if (!lr.isEmpty()) {
            cir.setReturnValue(lr);
        }
    }
}
