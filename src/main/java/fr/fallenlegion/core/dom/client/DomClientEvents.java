package fr.fallenlegion.core.dom.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Enregistre l'interface de domination cote client. */
@Mod.EventBusSubscriber(modid = "fallenlegion", bus = Mod.EventBusSubscriber.Bus.MOD, value = {Dist.CLIENT})
public class DomClientEvents {

    @SubscribeEvent
    public static void onRegisterOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("fl_domination", new DomHud());
        event.registerAboveAll("fl_cases", new fr.fallenlegion.core.cases.client.CaseHud());
    }
}
