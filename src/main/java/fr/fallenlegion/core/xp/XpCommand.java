package fr.fallenlegion.core.xp;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /tdmxp add <joueur> <montant> : donne de l'XP COD Matchmaking (op niveau 2, console, command block).
 * Utilisable comme recompense de quete (FTB Quests, etc.) ou depuis n'importe quel plugin/script.
 */
public final class XpCommand {

    private XpCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tdmxp")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000000))
                                                .executes(XpCommand::add)))));
    }

    private static int add(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        ServerPlayer target = XpSources.findPlayer(name);
        if (target == null) {
            ctx.getSource().sendSuccess(() -> Component.literal("Joueur introuvable (il doit etre connecte) : " + name)
                    .withStyle(ChatFormatting.RED), false);
            return 0;
        }
        int level = XpSources.award(target, amount, null, true);
        if (level < 0) {
            ctx.getSource().sendSuccess(() -> Component.literal("Echec : impossible d'ajouter l'XP (voir latest.log).")
                    .withStyle(ChatFormatting.RED), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("+" + amount + " XP donnes a " + name + " (niveau " + level + ")")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
