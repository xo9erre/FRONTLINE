package fr.fallenlegion.mixin;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import fr.fallenlegion.BrMaps;
import fr.fallenlegion.RankedManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Pas d'entree en cours de partie sur une carte BR (sinon le joueur arriverait apres le debut
 * sans avoir ete compte dans les survivants).
 */
@Mixin(value = GameManager.class, remap = false)
public abstract class GameManagerMixin {

    @Inject(method = "joinGame", at = @At("HEAD"), cancellable = true)
    private void frontline$joinGame(ServerPlayer player, String mapName, CallbackInfoReturnable<GameManager.JoinResult> cir) {
        if (mapName == null) {
            return;
        }
        GameManager self = (GameManager) (Object) this;
        if (self.isPlayerInGame(player.getUUID())) {
            return;
        }
        GameSession session = self.getSession(mapName);
        // Partie classee : on n'y entre que par /ranked (sinon on gagnerait des points sans etre en ranked).
        if (session != null && RankedManager.isRanked(session) && !RankedManager.isJoiningRanked()) {
            fr.fallenlegion.Chat.error(player, "Partie classée en cours sur " + mapName + " : rejoins-la avec /ranked.");
            cir.setReturnValue(GameManager.JoinResult.MATCH_ENDING);
            return;
        }
        if (!BrMaps.isEnabled(mapName) || BrMaps.isCoop(mapName)) {
            return;
        }
        if (session != null && session.getState() == MatchState.PLAYING) {
            fr.fallenlegion.Chat.error(player, "Battle Royale en cours sur " + mapName + " : attends la fin de la partie.");
            cir.setReturnValue(GameManager.JoinResult.MATCH_ENDING);
        }
    }

    /** Partie rejointe : un chef de groupe emmene ses membres (Groups). */
    @Inject(method = "joinGame", at = @At("RETURN"))
    private void frontline$joinGameReturn(ServerPlayer player, String mapName, CallbackInfoReturnable<GameManager.JoinResult> cir) {
        if (cir.getReturnValue() == GameManager.JoinResult.SUCCESS) {
            fr.fallenlegion.Groups.onJoined(player, mapName);
        }
    }
}
