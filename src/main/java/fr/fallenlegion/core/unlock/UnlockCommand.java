package fr.fallenlegion.core.unlock;

import java.util.List;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import fr.fallenlegion.core.xp.XpSources;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /tdmweapon give|remove <joueur> <arme> et /tdmweapon list <joueur> (op niveau 2, console, command block).
 * Pratique pour les recompenses de quetes, caisses, boutiques, scripts...
 */
public final class UnlockCommand {

    private static final SuggestionProvider<CommandSourceStack> PLAYERS = (ctx, builder) -> {
        for (String n : XpSources.onlineNames()) {
            builder.suggest(n);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<CommandSourceStack> WEAPONS = (ctx, builder) -> {
        for (String id : UnlockManager.allWeaponIds()) {
            builder.suggest(id);
        }
        return builder.buildFuture();
    };

    private UnlockCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tdmweapon")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("give")
                                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                        .then(Commands.argument("weapon", StringArgumentType.greedyString()).suggests(WEAPONS)
                                                .executes(ctx -> change(ctx, true)))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                        .then(Commands.argument("weapon", StringArgumentType.greedyString()).suggests(WEAPONS)
                                                .executes(ctx -> change(ctx, false)))))
                        .then(Commands.literal("list")
                                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                        .executes(UnlockCommand::list)))
                        .then(Commands.literal("reward")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("weapon", StringArgumentType.greedyString()).suggests(WEAPONS)
                                                .executes(ctx -> reward(ctx, true))))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("weapon", StringArgumentType.greedyString()).suggests(WEAPONS)
                                                .executes(ctx -> reward(ctx, false))))
                                .then(Commands.literal("list")
                                        .executes(UnlockCommand::rewardList))));
    }

    private static void reply(CommandContext<CommandSourceStack> ctx, String text, ChatFormatting color, boolean broadcast) {
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), broadcast);
    }

    private static int change(CommandContext<CommandSourceStack> ctx, boolean give) {
        String name = StringArgumentType.getString(ctx, "player");
        String weapon = StringArgumentType.getString(ctx, "weapon").trim();
        ServerPlayer target = XpSources.findPlayer(name);
        if (target == null) {
            reply(ctx, "Joueur introuvable (il doit etre connecte) : " + name, ChatFormatting.RED, false);
            return 0;
        }
        if (UnlockManager.weaponDef(weapon) == null) {
            reply(ctx, "Arme inconnue du registre COD Matchmaking : " + weapon + " (fais /tdm weapon scan, puis utilise la completion).",
                    ChatFormatting.RED, false);
            return 0;
        }
        if (give) {
            UnlockManager.grant(target, weapon, true);
            reply(ctx, UnlockManager.displayName(weapon) + " debloquee pour " + name + ".", ChatFormatting.GREEN, true);
            return 1;
        }
        if (UnlockManager.revoke(target, weapon)) {
            reply(ctx, UnlockManager.displayName(weapon) + " retiree a " + name + ".", ChatFormatting.GREEN, true);
            return 1;
        }
        reply(ctx, name + " n'avait pas cette arme en deblocage externe.", ChatFormatting.YELLOW, false);
        return 0;
    }

    private static int reward(CommandContext<CommandSourceStack> ctx, boolean add) {
        String weapon = StringArgumentType.getString(ctx, "weapon").trim();
        if (add) {
            if (!UnlockManager.addReward(weapon)) {
                reply(ctx, "Arme inconnue du registre COD Matchmaking : " + weapon
                        + " (ajoute-la d'abord avec /tdm weapon add hand <categorie> 0).", ChatFormatting.RED, false);
                return 0;
            }
            reply(ctx, UnlockManager.displayName(weapon) + " est maintenant une arme RECOMPENSE : "
                    + "personne ne l'a tant que tu ne la donnes pas avec /tdmweapon give.", ChatFormatting.GREEN, true);
            return 1;
        }
        if (UnlockManager.removeReward(weapon)) {
            reply(ctx, UnlockManager.displayName(weapon) + " n'est plus une arme recompense (retour au systeme de niveaux).",
                    ChatFormatting.GREEN, true);
            return 1;
        }
        reply(ctx, weapon + " n'etait pas une arme recompense.", ChatFormatting.YELLOW, false);
        return 0;
    }

    private static int rewardList(CommandContext<CommandSourceStack> ctx) {
        List<String> ids = UnlockManager.listRewards();
        reply(ctx, ids.isEmpty() ? "Aucune arme recompense." : "Armes recompense : " + String.join(", ", ids),
                ids.isEmpty() ? ChatFormatting.YELLOW : ChatFormatting.GREEN, false);
        return ids.size();
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer target = XpSources.findPlayer(name);
        if (target == null) {
            reply(ctx, "Joueur introuvable (il doit etre connecte) : " + name, ChatFormatting.RED, false);
            return 0;
        }
        UUID id = target.getUUID();
        List<String> ids = UnlockManager.list(id);
        if (ids.isEmpty()) {
            reply(ctx, name + " n'a aucune arme debloquee a part.", ChatFormatting.YELLOW, false);
        } else {
            reply(ctx, name + " : " + String.join(", ", ids), ChatFormatting.GREEN, false);
        }
        return ids.size();
    }
}
