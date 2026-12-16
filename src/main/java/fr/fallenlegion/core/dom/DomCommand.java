package fr.fallenlegion.core.dom;

import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /tdmdom add <map> <nom> [rayon]   : cree un point de capture a ta position
 * /tdmdom remove <map> <nom>        : supprime un point
 * /tdmdom radius <map> <nom> <r>    : change le rayon
 * /tdmdom list <map>, /tdmdom clear <map>
 * (op niveau 2)
 */
public final class DomCommand {

    private DomCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tdmdom")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("map", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.word())
                                                .executes(ctx -> add(ctx, DomConfig.defaultRadius))
                                                .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 100.0))
                                                        .executes(ctx -> add(ctx, DoubleArgumentType.getDouble(ctx, "radius")))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("map", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.word())
                                                .executes(DomCommand::remove))))
                        .then(Commands.literal("radius")
                                .then(Commands.argument("map", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.word())
                                                .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 100.0))
                                                        .executes(DomCommand::radius)))))
                        .then(Commands.literal("list")
                                .then(Commands.argument("map", StringArgumentType.word())
                                        .executes(DomCommand::list)))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("map", StringArgumentType.word())
                                        .executes(DomCommand::clear))));
    }

    private static void reply(CommandContext<CommandSourceStack> ctx, String text, ChatFormatting color, boolean broadcast) {
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), broadcast);
    }

    private static int add(CommandContext<CommandSourceStack> ctx, double radius) {
        String map = StringArgumentType.getString(ctx, "map");
        String name = StringArgumentType.getString(ctx, "name");
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) {
            reply(ctx, "Cette commande doit etre lancee par un joueur : tiens-toi au centre du point.", ChatFormatting.RED, false);
            return 0;
        }
        String dim = p.level().dimension().location().toString();
        DomStore.put(map, new DomPoint(name, dim, p.getX(), p.getY(), p.getZ(), radius));
        reply(ctx, "Point " + name + " cree sur " + map + " (rayon " + radius + "). Cette map est maintenant en mode domination.",
                ChatFormatting.GREEN, true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        String map = StringArgumentType.getString(ctx, "map");
        String name = StringArgumentType.getString(ctx, "name");
        if (DomStore.remove(map, name)) {
            reply(ctx, "Point " + name + " supprime de " + map + ".", ChatFormatting.GREEN, true);
            return 1;
        }
        reply(ctx, "Point introuvable : " + name, ChatFormatting.RED, false);
        return 0;
    }

    private static int radius(CommandContext<CommandSourceStack> ctx) {
        String map = StringArgumentType.getString(ctx, "map");
        String name = StringArgumentType.getString(ctx, "name");
        double r = DoubleArgumentType.getDouble(ctx, "radius");
        if (DomStore.setRadius(map, name, r)) {
            reply(ctx, "Rayon du point " + name + " : " + r, ChatFormatting.GREEN, true);
            return 1;
        }
        reply(ctx, "Point introuvable : " + name, ChatFormatting.RED, false);
        return 0;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        String map = StringArgumentType.getString(ctx, "map");
        List<DomPoint> points = DomStore.get(map);
        if (points.isEmpty()) {
            reply(ctx, "Aucun point sur " + map + " (pas en mode domination).", ChatFormatting.YELLOW, false);
            return 0;
        }
        for (DomPoint d : points) {
            reply(ctx, d.name + " : " + Math.round(d.x) + " " + Math.round(d.y) + " " + Math.round(d.z) + " (" + d.dimension
                    + "), rayon " + d.radius, ChatFormatting.WHITE, false);
        }
        return points.size();
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        String map = StringArgumentType.getString(ctx, "map");
        if (DomStore.clear(map)) {
            reply(ctx, "Tous les points de " + map + " sont supprimes : la map repasse en mode normal.", ChatFormatting.GREEN, true);
            return 1;
        }
        reply(ctx, "Aucun point sur " + map + ".", ChatFormatting.YELLOW, false);
        return 0;
    }
}
