package fr.frontlinemain.mixin.client;

import com.codmatchmaking.client.ClientGameDataCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Menu PLAY : affiche "BR" ou "INFECTE" dans la colonne du mode (codes 7 et 8 envoyes par
 * MapInfoMixin). Meme appel que celui que codlrfix redirige pour ELIM / DOM : priorite basse pour
 * passer avant lui (ses codes 5 et 6 ne sont pas touches). require = 0 : au pire, "TDM" s'affiche.
 */
@Mixin(targets = "com.codmatchmaking.client.gui.MapBrowserScreen", remap = false, priority = 500)
public abstract class MapBrowserScreenMixin {
    private static final String DRAW = "Lnet/minecraft/client/gui/GuiGraphics;m_280056_(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I";
    private static int frontline$mode;

    @Inject(method = "renderMapRow", at = @At("HEAD"), require = 0)
    private void frontline$row(GuiGraphics g, int x, int y, ClientGameDataCache.MapListEntry entry, int mouseX, int mouseY,
                               CallbackInfo ci) {
        frontline$mode = entry == null ? -1 : entry.gameMode;
    }

    @ModifyArg(method = "renderMapRow", at = @At(value = "INVOKE", target = DRAW, ordinal = 1), index = 1, require = 0)
    private String frontline$label(String text) {
        return switch (frontline$mode) {
            case 7 -> "BR";
            case 8 -> "INFECTE";
            default -> text;
        };
    }

    @ModifyArg(method = "renderMapRow", at = @At(value = "INVOKE", target = DRAW, ordinal = 1), index = 4, require = 0)
    private int frontline$color(int color) {
        return switch (frontline$mode) {
            case 7 -> 0xFFFFC83D;
            case 8 -> 0xFF55E05A;
            default -> color;
        };
    }
}
