package fr.fallenlegion.mixin;

import com.codmatchmaking.progression.ProgressionManager;
import fr.fallenlegion.CoopManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * XP de kill reduite pour les monstres de la Survie (pourcentage de BrConfig.coopKillXpPercent).
 * codmatchmaking donne l'XP de kill pour toute entite tuee en partie (arme TaCZ ou non) : quand le kill
 * vient d'un monstre de Survie, CoopManager l'a note juste avant et on reduit le montant ajoute et affiche.
 */
@Mixin(value = ProgressionManager.class, remap = false)
public abstract class ProgressionManagerMixin {

    @Inject(method = "awardKillXp", at = @At("HEAD"), cancellable = true)
    private void frontline$petHead(ServerPlayer player, boolean headshot, CallbackInfoReturnable<ProgressionManager.AwardResult> cir) {
        if (fr.fallenlegion.Killstreaks.consumeSkipKillXp(player)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "awardKillXp", at = @At("HEAD"))
    private void frontline$coopHead(ServerPlayer player, boolean headshot, CallbackInfoReturnable<ProgressionManager.AwardResult> cir) {
        CoopManager.beginKillXp(player);
        fr.fallenlegion.Bots.beginKillXp(player);
    }

    @Inject(method = "awardKillXp", at = @At("RETURN"))
    private void frontline$coopReturn(ServerPlayer player, boolean headshot, CallbackInfoReturnable<ProgressionManager.AwardResult> cir) {
        CoopManager.endKillXp();
        fr.fallenlegion.Bots.endKillXp();
    }

    @ModifyArg(method = "awardKillXp", at = @At(value = "INVOKE",
            target = "Lcom/codmatchmaking/progression/PlayerProgression;addXp(I)Z"), index = 0)
    private int frontline$coopXp(int xp) {
        return fr.fallenlegion.Bots.scaleKillXp(CoopManager.scaleKillXp(xp));
    }

    @ModifyArg(method = "awardKillXp", at = @At(value = "INVOKE",
            target = "Lcom/codmatchmaking/network/server/S2CXpGainPacket;<init>(IZZI)V"), index = 0, require = 0)
    private int frontline$coopXpShown(int xp) {
        return fr.fallenlegion.Bots.scaleKillXp(CoopManager.scaleKillXp(xp));
    }
}
