package fr.fallenlegion.core.mixin;

import com.codmatchmaking.client.ClientGameDataCache;
import fr.fallenlegion.core.ClientModeHolder;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Menu play : affiche ELIM / DOM a la place de TDM pour les maps de ces modes. */
@Mixin(targets = "com.codmatchmaking.client.gui.MapBrowserScreen")
public abstract class MapBrowserMixin {

    /** On memorise le mode de la ligne en cours de dessin. */
    @Inject(method = "renderMapRow", at = @At(value = "HEAD", remap = false), remap = false)
    private void codlrfix$row(GuiGraphics g, int a, int b, ClientGameDataCache.MapListEntry entry, int c, int d, CallbackInfo ci) {
        ClientModeHolder.current = entry.gameMode;
    }

    /** 2e texte dessine de la ligne = le mode (les autres : nom, joueurs, etat, chrono). */
    @Redirect(method = "renderMapRow",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;m_280056_(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I",
                    ordinal = 1, remap = false),
            remap = false)
    private int codlrfix$modeLabel(GuiGraphics g, Font font, String text, int x, int y, int color, boolean shadow) {
        String label = text;
        int col = color;
        if (ClientModeHolder.current == 5) {
            label = "ELIM";
            col = 0xFFFFAA00;
        } else if (ClientModeHolder.current == 6) {
            label = "DOM";
            col = 0xFF55FFFF;
        }
        return g.drawString(font, label, x, y, col, shadow);
    }
}
