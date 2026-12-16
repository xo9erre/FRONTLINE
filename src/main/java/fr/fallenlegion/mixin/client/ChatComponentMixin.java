package fr.fallenlegion.mixin.client;

import fr.fallenlegion.client.ChatLayout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat a droite au milieu (voir {@link ChatLayout}). Noms SRG : pas de refmap dans ce projet.
 * m_280165_ = render, m_240491_ = screenToChatX, m_240485_ = screenToChatY.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {

    @Inject(method = "m_280165_", at = @At("HEAD"), remap = false)
    private void fallenlegion$moveIn(GuiGraphics g, int tick, int mouseX, int mouseY, CallbackInfo ci) {
        g.pose().pushPose();
        if (ChatLayout.ENABLED) {
            g.pose().translate(ChatLayout.dx(), ChatLayout.dy(), 0);
        }
    }

    @Inject(method = "m_280165_", at = @At("RETURN"), remap = false)
    private void fallenlegion$moveOut(GuiGraphics g, int tick, int mouseX, int mouseY, CallbackInfo ci) {
        g.pose().popPose();
    }

    @ModifyVariable(method = "m_240491_", at = @At("HEAD"), argsOnly = true, remap = false)
    private double fallenlegion$mouseX(double x) {
        return ChatLayout.ENABLED ? x - ChatLayout.dx() : x;
    }

    @ModifyVariable(method = "m_240485_", at = @At("HEAD"), argsOnly = true, remap = false)
    private double fallenlegion$mouseY(double y) {
        return ChatLayout.ENABLED ? y - ChatLayout.dy() : y;
    }
}
