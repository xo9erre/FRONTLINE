package fr.frontlinemain.mixin.client;

import com.codmatchmaking.client.gui.WeaponCatalogScreen;
import fr.frontlinemain.Rewards;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** "Lv.10011" -> "Or III" dans le catalogue (m_280056_ = drawString en SRG). */
@Mixin(value = WeaponCatalogScreen.class, remap = false)
public abstract class WeaponCatalogScreenMixin {

    @ModifyArg(method = "renderItemCell", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;m_280056_(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I"),
            index = 1)
    private String frontline$rankLabel(String text) {
        return Rewards.displayText(text);
    }
}
