package fr.frontlinemain.mixin.client;

import com.codmatchmaking.client.gui.AttachmentSelectScreen;
import fr.frontlinemain.Rewards;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * "Lvl 10011" -> "Or III" sur les cartes d'accessoires. codmatchmaking est distribue en noms SRG :
 * la cible est donc ecrite en SRG (m_88315_ = render, m_280137_ = drawCenteredString).
 * require = 0 : si la cible change, on garde l'affichage d'origine au lieu de planter.
 */
@Mixin(value = AttachmentSelectScreen.class, remap = false)
public abstract class AttachmentSelectScreenMixin {

    @ModifyArg(method = "m_88315_", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;m_280137_(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"),
            index = 1)
    private String frontline$rankLabel(String text) {
        return Rewards.displayText(text);
    }
}
