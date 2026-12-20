package fr.fallenlegion.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Invisibilite (serie "Invisibilite tactique", potion) : un ennemi invisible n'est plus dessine du tout,
 * ni corps, ni armure, ni arme TaCZ, ni couches ajoutees par d'autres mods. Les coequipiers qui voient
 * les invisibles allies le voient toujours en transparence. Un invisible marque (contour) garde son contour.
 */
@OnlyIn(Dist.CLIENT)
public final class InvisibleRender {
    private InvisibleRender() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRender(RenderLivingEvent.Pre<?, ?> e) {
        Minecraft mc = Minecraft.getInstance();
        LivingEntity entity = e.getEntity();
        // Le fantome du parcours et un ennemi marque (contour lumineux) restent dessines.
        if (entity instanceof fr.fallenlegion.BotEntity b && b.isGhost() || entity.isCurrentlyGlowing()) {
            return;
        }
        if (mc.player != null && entity != mc.player && entity.isInvisibleTo(mc.player)) {
            e.setCanceled(true);
        }
    }
}
