package fr.fallenlegion.core.mixin;

import java.util.UUID;

import fr.fallenlegion.core.dom.DomManager;
import fr.fallenlegion.core.elim.RoundManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Branche le mode "manches a elimination" sur la session de match de COD Matchmaking. */
@Mixin(targets = "com.codmatchmaking.game.GameSession")
public abstract class GameSessionMixin {

    @Inject(method = "startMatch", at = @At(value = "HEAD", remap = false), remap = false)
    private void codlrfix$startMatch(CallbackInfo ci) {
        RoundManager.onStartMatch((Object) this);
        DomManager.onStartMatch((Object) this);
    }

    @Inject(method = "recordKill", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private void codlrfix$recordKill(ServerPlayer killer, LivingEntity victim, CallbackInfo ci) {
        if (RoundManager.onKill((Object) this, killer) || DomManager.onKill((Object) this, killer)) {
            ci.cancel();
        }
    }

    @Inject(method = "recordDeath", at = @At(value = "RETURN", remap = false), remap = false)
    private void codlrfix$recordDeath(UUID victim, CallbackInfo ci) {
        RoundManager.onDeath((Object) this, victim);
    }

    @Inject(method = "respawnWithLoadout", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private void codlrfix$respawn(ServerPlayer player, MinecraftServer server, CallbackInfo ci) {
        if (RoundManager.onRespawn((Object) this, player)) {
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At(value = "RETURN", remap = false), remap = false)
    private void codlrfix$tick(MinecraftServer server, CallbackInfo ci) {
        RoundManager.onTick((Object) this, server);
        DomManager.onTick((Object) this, server);
    }

    @Inject(method = "endMatch", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private void codlrfix$endMatch(CallbackInfo ci) {
        if (RoundManager.onEndMatch((Object) this)) {
            ci.cancel();
            return;
        }
        DomManager.onEndMatch((Object) this);
    }
}
