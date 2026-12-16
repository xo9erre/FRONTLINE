package fr.fallenlegion;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * Nouveaux noms des commandes de l'ancien codlrfix, sous /fl (les anciens noms /tdm... restent
 * valables) : /fl weapon = /tdmweapon, /fl skin = /tdmskin, /fl case = /tdmcase, /fl xp = /tdmxp,
 * /fl dom = /tdmdom, /fl lr = /tdmlr, /fl status = /flstatus.
 */
final class Aliases {
    private Aliases() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> fl = Commands.literal("fl").requires(s -> s.hasPermission(2));
        alias(d, fl, "weapon", "tdmweapon");
        alias(d, fl, "skin", "tdmskin");
        alias(d, fl, "case", "tdmcase");
        alias(d, fl, "xp", "tdmxp");
        alias(d, fl, "dom", "tdmdom");
        alias(d, fl, "lr", "tdmlr");
        alias(d, fl, "status", "flstatus");
        d.register(fl);
    }

    private static void alias(CommandDispatcher<CommandSourceStack> d, LiteralArgumentBuilder<CommandSourceStack> fl,
                              String name, String target) {
        CommandNode<CommandSourceStack> node = d.getRoot().getChild(target);
        if (node == null) {
            FallenLegion.LOGGER.warn("[FallenLegion] alias /fl {} : /{} introuvable", name, target);
            return;
        }
        LiteralArgumentBuilder<CommandSourceStack> b = Commands.literal(name).requires(node.getRequirement());
        if (node.getCommand() != null) {
            b.executes(node.getCommand());
        }
        fl.then(b.redirect(node));
    }
}
