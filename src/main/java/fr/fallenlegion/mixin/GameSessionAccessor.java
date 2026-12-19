package fr.fallenlegion.mixin;

import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Acces aux champs et methodes privees de GameSession (codmatchmaking 1.1.7).
 * remap = false : ce sont des noms du mod, pas de Minecraft.
 */
@Mixin(value = GameSession.class, remap = false)
public interface GameSessionAccessor {
    @Accessor("state")
    void frontline$setState(MatchState state);

    @Accessor("endDelayTicks")
    void frontline$setEndDelayTicks(int ticks);

    @Accessor("remainingTicks")
    void frontline$setRemainingTicks(int ticks);

    @Accessor("redScore")
    void frontline$setRedScore(int score);

    @Accessor("blueScore")
    void frontline$setBlueScore(int score);

    @Accessor("playerKills")
    Map<UUID, Integer> frontline$getPlayerKills();

    @Invoker("syncStateToAll")
    void frontline$syncStateToAll();

    @Invoker("syncScoreboardToAll")
    void frontline$syncScoreboardToAll();

    @Invoker("broadcastMessage")
    void frontline$broadcastMessage(Component message);

    @Invoker("endMatch")
    void frontline$endMatch();

    @Accessor("votableMapNames")
    List<String> frontline$getVotable();

    @Accessor("votableMapNames")
    void frontline$setVotable(List<String> names);

    @Accessor("playerVotes")
    Map<UUID, String> frontline$getPlayerVotes();

    @Accessor("votingTicks")
    void frontline$setVotingTicks(int ticks);

    @Accessor("shouldRemove")
    void frontline$setShouldRemove(boolean remove);

    @Invoker("syncVoteStateToAll")
    void frontline$syncVoteStateToAll();

    @Invoker("getVoteWinner")
    String frontline$getVoteWinner();

    @Invoker("resetMatch")
    void frontline$resetMatch();
}
