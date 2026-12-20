package fr.fallenlegion.mixin.client;

import com.codmatchmaking.client.ClientGameDataCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * HUD de score de codmatchmaking en Survie : le serveur envoie la vague comme score et -1 comme limite
 * (GameSessionMixin). On affiche "VAGUE n" au lieu de "YOUR KILLS", et "SURVIE" au lieu de "FREE FOR ALL".
 */
@Mixin(targets = "com.codmatchmaking.client.gui.ScoreboardHudOverlay", remap = false)
public abstract class ScoreboardHudMixin {
    private static final String CENTER = "Lnet/minecraft/client/gui/GuiGraphics;m_280137_(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V";

    private static boolean frontline$survie() {
        return ClientGameDataCache.getInstance().getKillLimit() < 0;
    }

    @ModifyArg(method = "renderFFAHud", at = @At(value = "INVOKE", target = CENTER, ordinal = 0), index = 1, require = 0)
    private String frontline$waveText(String text) {
        return frontline$survie() ? "VAGUE " + ClientGameDataCache.getInstance().getRedScore() : text;
    }

    @ModifyConstant(method = "render", constant = @Constant(stringValue = "FREE FOR ALL"), require = 0)
    private String frontline$modeLabel(String text) {
        return frontline$survie() ? "SURVIE" : text;
    }
}
