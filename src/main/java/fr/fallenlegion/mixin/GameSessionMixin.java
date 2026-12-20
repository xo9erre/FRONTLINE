package fr.fallenlegion.mixin;

import com.codmatchmaking.game.GameSession;
import fr.fallenlegion.BrManager;
import fr.fallenlegion.Challenges;
import fr.fallenlegion.CoopManager;
import fr.fallenlegion.InfectedManager;
import fr.fallenlegion.VoteManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Points d'accroche dans GameSession. Chaque methode ne fait quelque chose que si la carte
 * de la session est marquee Battle Royale (/br map <carte> on) : les autres modes
 * (TDM, FFA, Gun Game, modes de codlrfix) ne sont pas touches.
 */
@Mixin(value = GameSession.class, remap = false)
public abstract class GameSessionMixin {

    private GameSession frontline$self() {
        return (GameSession) (Object) this;
    }

    /** Survie : le score du HUD (kills en FFA) devient la vague en cours. */
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "syncStateToPlayer", at = @At(value = "INVOKE",
            target = "Lcom/codmatchmaking/network/server/S2CGameStatePacket;<init>(IIIIIIIILjava/lang/String;)V"), index = 1)
    private int frontline$survieScore(int score) {
        return CoopManager.isActive(frontline$self()) ? CoopManager.wave(frontline$self()) : score;
    }

    /** Survie : limite -1 = repere pour le client (affiche "VAGUE n" au lieu des kills). */
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "syncStateToPlayer", at = @At(value = "INVOKE",
            target = "Lcom/codmatchmaking/network/server/S2CGameStatePacket;<init>(IIIIIIIILjava/lang/String;)V"), index = 3)
    private int frontline$survieLimit(int limit) {
        return CoopManager.isActive(frontline$self()) ? -1 : limit;
    }

    /** Membre de groupe qui suit son chef : meme equipe que lui (Groups.forcedTeam). */
    @Inject(method = "getBalancedTeam", at = @At("HEAD"), cancellable = true)
    private void frontline$groupTeam(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.codmatchmaking.game.Team> cir) {
        if (fr.fallenlegion.Groups.forcedTeam != null) {
            cir.setReturnValue(fr.fallenlegion.Groups.forcedTeam);
        }
    }

    @Inject(method = "startMatch", at = @At("HEAD"))
    private void frontline$startMatchHead(CallbackInfo ci) {
        BrManager.onStartMatchHead(frontline$self());
    }

    @Inject(method = "startMatch", at = @At("RETURN"))
    private void frontline$startMatchReturn(CallbackInfo ci) {
        BrManager.onStartMatchReturn(frontline$self());
        InfectedManager.onStartMatchReturn(frontline$self());
        CoopManager.onStartMatchReturn(frontline$self());
        fr.fallenlegion.Killstreaks.onMatchStart(frontline$self());
        fr.fallenlegion.Medals.onMatchStart(frontline$self());
        fr.fallenlegion.Bots.onStartMatch(frontline$self());
    }

    @Inject(method = "respawnWithLoadout", at = @At("RETURN"))
    private void frontline$respawnReturn(ServerPlayer player, MinecraftServer server, CallbackInfo ci) {
        InfectedManager.afterRespawn(frontline$self(), player);
        CoopManager.afterRespawn(frontline$self(), player);
        fr.fallenlegion.Killstreaks.afterRespawn(frontline$self(), player);
    }

    @Inject(method = "respawnWithLoadout", at = @At("HEAD"), cancellable = true)
    private void frontline$respawn(ServerPlayer player, MinecraftServer server, CallbackInfo ci) {
        if (BrManager.onRespawn(frontline$self(), player)) {
            ci.cancel();
        }
    }

    @Inject(method = "recordKill", at = @At("HEAD"), cancellable = true)
    private void frontline$recordKill(ServerPlayer killer, LivingEntity victim, CallbackInfo ci) {
        // Chien de la serie Chiens d'attaque tue a l'arme TaCZ : ni kill au tableau, ni XP de kill.
        if (victim != null && victim.getTags().contains(fr.fallenlegion.Killstreaks.DOG_TAG)) {
            fr.fallenlegion.Killstreaks.skipNextKillXp(killer);
            ci.cancel();
            return;
        }
        // En BR les kills sont comptes par BrManager (mort du joueur) : on coupe la logique FFA
        // (fin de partie a la limite de kills, soin du tueur, series de kills).
        // Infecte : kills comptes par InfectedManager (pas de limite de kills FFA ni de soin).
        if (BrManager.isBrSession(frontline$self()) || InfectedManager.isActive(frontline$self())
                || CoopManager.isActive(frontline$self())) {
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void frontline$tick(MinecraftServer server, CallbackInfo ci) {
        BrManager.onSessionTick(frontline$self(), server);
        InfectedManager.onTick(frontline$self());
        CoopManager.onTick(frontline$self());
        fr.fallenlegion.Bots.onTick(frontline$self());
    }

    @Inject(method = "endMatch", at = @At("HEAD"), cancellable = true)
    private void frontline$endMatch(CallbackInfo ci) {
        // Defis "parties jouees / victoires" (une seule fois : endMatch peut etre rappele hors PLAYING).
        Challenges.onMatchEnd(frontline$self());
        InfectedManager.onEndMatchHead(frontline$self());
        CoopManager.onEndMatchHead(frontline$self());
        fr.fallenlegion.Killstreaks.onMatchEnd(frontline$self());
        fr.fallenlegion.Bots.onEndMatch(frontline$self());
        if (BrManager.onEndMatch(frontline$self())) {
            ci.cancel();
        }
    }

    /** Vote du mode puis de la carte, et enchainement automatique des parties classees. */
    @Inject(method = "startVoting", at = @At("HEAD"), cancellable = true)
    private void frontline$startVoting(CallbackInfo ci) {
        if (VoteManager.onStartVoting(frontline$self())) {
            ci.cancel();
        }
    }

    @Inject(method = "concludeVote", at = @At("HEAD"), cancellable = true)
    private void frontline$concludeVote(CallbackInfo ci) {
        if (VoteManager.onConcludeVote(frontline$self())) {
            ci.cancel();
        }
    }
}
