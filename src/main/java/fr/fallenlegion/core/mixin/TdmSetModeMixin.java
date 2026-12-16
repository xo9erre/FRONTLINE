package fr.fallenlegion.core.mixin;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.fallenlegion.core.ModeCommands;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ajoute "elimination" et "domination" a /tdm setmode <map> <mode>. */
@Mixin(targets = "com.codmatchmaking.command.TDMCommand")
public abstract class TdmSetModeMixin {

    @Inject(method = "setMode", at = @At(value = "HEAD", remap = false), cancellable = true, remap = false)
    private static void codlrfix$setMode(CommandContext<CommandSourceStack> ctx, CallbackInfoReturnable<Integer> cir) {
        Integer result = ModeCommands.handleSetMode(ctx);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }

    /** Suggestions de la completion automatique du mode (lambda$static$2 = MODE_SUGGESTIONS). */
    @Inject(method = "lambda$static$2", at = @At(value = "HEAD", remap = false), remap = false)
    private static void codlrfix$modeSuggestions(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder,
                                                 CallbackInfoReturnable<CompletableFuture<Suggestions>> cir) {
        builder.suggest("elimination");
        builder.suggest("domination");
    }
}
