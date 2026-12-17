package fr.fallenlegion.core.mixin;

import com.codmatchmaking.loadout.CustomLoadout;
import fr.fallenlegion.core.LrBridge;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Les 5 slots "items" du loadout perso passaient par le registre d'objets Minecraft,
 * qui ne connait pas les couteaux LR Tactical. Apres le loadout normal, on remplace
 * ces slots par les vrais objets LR Tactical (couteau en item + grenade en slot grenade).
 */
@Mixin(targets = "com.codmatchmaking.loadout.TaczLoadoutBuilder")
public abstract class ApplyLoadoutMixin {

    @Inject(method = "applyToPlayer", at = @At(value = "RETURN", remap = false), remap = false)
    private static void codlrfix$items(ServerPlayer player, CustomLoadout loadout, CallbackInfo ci) {
        LrBridge.giveItemSlots(player, loadout);
        fr.fallenlegion.Trims.apply(player, loadout);
    }
}
