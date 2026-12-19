package fr.fallenlegion.core.mixin;

import fr.fallenlegion.core.xp.XpSources;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Branche les sources d'XP externes sur les evenements deja ecoutes par COD Matchmaking. */
@Mixin(targets = "com.codmatchmaking.event.ServerEventHandler")
public abstract class ServerEventHandlerMixin {

    @Inject(method = "onServerTick", at = @At(value = "RETURN", remap = false), remap = false)
    private static void codlrfix$tick(TickEvent.ServerTickEvent event, CallbackInfo ci) {
        XpSources.onServerTick(event);
    }

    @Inject(method = "onPlayerDeath", at = @At(value = "HEAD", remap = false), remap = false, cancellable = true)
    private static void codlrfix$death(LivingDeathEvent event, CallbackInfo ci) {
        // Monstre du mode Survie : codmatchmaking compterait un kill de joueur (XP de kill 100 a 150,
        // kill au tableau). La Survie gere ses kills elle-meme : on saute tout le traitement d'origine.
        if (!(event.getEntity() instanceof net.minecraft.world.entity.player.Player)
                && event.getEntity().getTags().contains("fl_coop")) {
            ci.cancel();
            return;
        }
        XpSources.onDeath(event);
    }

    @Inject(method = "onPlayerLogin", at = @At(value = "RETURN", remap = false), remap = false)
    private static void codlrfix$login(PlayerEvent.PlayerLoggedInEvent event, CallbackInfo ci) {
        XpSources.onLogin(event);
    }
}
