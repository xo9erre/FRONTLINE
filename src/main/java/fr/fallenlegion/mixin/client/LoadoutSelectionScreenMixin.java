package fr.fallenlegion.mixin.client;

import com.codmatchmaking.client.gui.LoadoutSelectionScreen;
import fr.fallenlegion.client.CalendarScreen;
import fr.fallenlegion.client.EventScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Menu de jeu codmatchmaking (lobby et en partie) : bouton EVENEMENT en haut a droite pendant l'event.
 * L'ecran dessine ses boutons lui-meme (pas de widgets) : on dessine et on gere le clic a la main.
 * Noms SRG : m_88315_ = render, m_6375_ = mouseClicked. require = 0 : sans effet si cmm change.
 */
@Mixin(value = LoadoutSelectionScreen.class, remap = false)
public abstract class LoadoutSelectionScreenMixin {
    private static final int FL_W = 110;
    private static final int FL_H = 20;

    private static int[] fallenlegion$box() {
        Screen s = Minecraft.getInstance().screen;
        int w = s == null ? 0 : s.width;
        return new int[]{w - FL_W - 8, 8};
    }

    @Inject(method = "m_88315_", at = @At("TAIL"), require = 0)
    private void fallenlegion$renderEvent(GuiGraphics g, int mouseX, int mouseY, float partial, CallbackInfo ci) {
        if (!CalendarScreen.eventActive()) {
            return;
        }
        int[] b = fallenlegion$box();
        boolean hot = mouseX >= b[0] && mouseX < b[0] + FL_W && mouseY >= b[1] && mouseY < b[1] + FL_H;
        boolean gift = CalendarScreen.available();
        int accent = gift ? 0xFF55D66B : 0xFFFFC94A;
        g.fill(b[0], b[1], b[0] + FL_W, b[1] + FL_H, hot ? 0xFF3A2A10 : 0xE0141414);
        g.fill(b[0], b[1], b[0] + FL_W, b[1] + 1, accent);
        g.fill(b[0], b[1] + FL_H - 1, b[0] + FL_W, b[1] + FL_H, accent);
        g.fill(b[0], b[1], b[0] + 1, b[1] + FL_H, accent);
        g.fill(b[0] + FL_W - 1, b[1], b[0] + FL_W, b[1] + FL_H, accent);
        var font = Minecraft.getInstance().font;
        String label = gift ? "❄ ÉVÉNEMENT (1)" : "❄ ÉVÉNEMENT";
        g.drawString(font, label, b[0] + (FL_W - font.width(label)) / 2, b[1] + 6, accent, false);
    }

    @Inject(method = "m_6375_", at = @At("HEAD"), cancellable = true, require = 0)
    private void fallenlegion$clickEvent(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button != 0 || !CalendarScreen.eventActive()) {
            return;
        }
        int[] b = fallenlegion$box();
        if (mouseX >= b[0] && mouseX < b[0] + FL_W && mouseY >= b[1] && mouseY < b[1] + FL_H) {
            Minecraft mc = Minecraft.getInstance();
            mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            mc.setScreen(new EventScreen(mc.screen));
            cir.setReturnValue(true);
        }
    }
}
