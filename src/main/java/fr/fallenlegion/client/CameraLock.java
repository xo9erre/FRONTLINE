package fr.fallenlegion.client;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * En multijoueur : pas d'affichage des hitbox (F3+B) ni de vue a la troisieme personne (F5),
 * qui permettent de voir derriere les murs et les angles. La vue externe reste permise en vehicule
 * et en spectateur.
 */
@OnlyIn(Dist.CLIENT)
public final class CameraLock {
    private CameraLock() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.hasSingleplayerServer()) {
            return;
        }
        if (mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            mc.getEntityRenderDispatcher().setRenderHitBoxes(false);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON && !mc.player.isPassenger() && !mc.player.isSpectator()) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }
}
