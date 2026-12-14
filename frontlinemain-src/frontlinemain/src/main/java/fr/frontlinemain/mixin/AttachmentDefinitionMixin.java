package fr.frontlinemain.mixin;

import com.codmatchmaking.weapon.AttachmentDefinition;
import fr.frontlinemain.Rewards;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Recompense ranked : debloquee selon le rang tenu, pas selon le niveau. */
@Mixin(value = AttachmentDefinition.class, remap = false)
public abstract class AttachmentDefinitionMixin {

    @Inject(method = "isUnlocked", at = @At("HEAD"), cancellable = true)
    private void frontline$isUnlocked(int playerLevel, CallbackInfoReturnable<Boolean> cir) {
        int level = ((AttachmentDefinition) (Object) this).getUnlockLevel();
        if (Rewards.isReward(level)) {
            cir.setReturnValue(Rewards.unlockedHere(level));
        }
    }
}
