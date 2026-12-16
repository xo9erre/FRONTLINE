package fr.fallenlegion.core.mixin;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.unlock.UnlockManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** /tdm weapon scan enregistre aussi les couteaux et grenades LR Tactical. */
@Mixin(targets = "com.codmatchmaking.weapon.WeaponRegistry")
public abstract class WeaponRegistryMixin {

    @Inject(method = "scanTaczWeapons", at = @At(value = "RETURN", remap = false), cancellable = true, remap = false)
    private void codlrfix$scan(CallbackInfoReturnable<Integer> cir) {
        int extra = LrBridge.registerAll((Object) this);
        if (extra > 0) {
            Integer base = cir.getReturnValue();
            cir.setReturnValue((base == null ? 0 : base) + extra);
        }
    }

    /** Cote serveur : une arme debloquee a part est acceptee a l'enregistrement du loadout. */
    @Inject(method = "isWeaponUnlocked", at = @At(value = "RETURN", remap = false), cancellable = true, remap = false)
    private void codlrfix$unlocked(String id, int playerLevel, CallbackInfoReturnable<Boolean> cir) {
        java.util.UUID player = UnlockManager.CURRENT.get();
        if (UnlockManager.isRewardOnly(id)) {
            // arme recompense : le niveau ne compte pas, seule la possession (/tdmweapon give) autorise
            cir.setReturnValue(UnlockManager.has(player, id));
            return;
        }
        Boolean current = cir.getReturnValue();
        if ((current == null || !current) && UnlockManager.has(player, id)) {
            cir.setReturnValue(true);
        }
    }

    /** Envoie a chaque joueur un registre ou ses armes debloquees a part n'ont plus de niveau requis. */
    @Inject(method = "syncToPlayer", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private void codlrfix$sync(ServerPlayer player, CallbackInfo ci) {
        if (UnlockManager.syncPersonalized((Object) this, player)) {
            ci.cancel();
        }
    }
}
