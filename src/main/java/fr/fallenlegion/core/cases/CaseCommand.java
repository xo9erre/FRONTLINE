package fr.fallenlegion.core.cases;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
 * Joueurs : /case (mes caisses), /case open <caisse>, /case info <caisse>
 * Admin (op 2) : /tdmcase give|take <joueur> <caisse> [nombre], /tdmcase list <joueur>, /tdmcase reload
 */
public final class CaseCommand {

    private static final SuggestionProvider<CommandSourceStack> CASE_IDS = (ctx, builder) -> {
        CaseConfig.ensureLoaded();
        for (String id : CaseConfig.CASES.keySet()) {
            builder.suggest(id);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<CommandSourceStack> PLAYERS = (ctx, builder) -> {
        for (String n : XpSources.onlineNames()) {
            builder.suggest(n);
        }
        return builder.buildFuture();
    };

    private CaseCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("case")
                .executes(CaseCommand::mine)
                .then(Commands.literal("open")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(CASE_IDS).executes(CaseCommand::open)))
                .then(Commands.literal("info")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(CASE_IDS).executes(CaseCommand::info))));

        d.register(Commands.literal("tdmcase")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("give")
                        .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(CASE_IDS)
                                        .executes(ctx -> change(ctx, 1, true))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                                .executes(ctx -> change(ctx, IntegerArgumentType.getInteger(ctx, "amount"), true))))))
                .then(Commands.literal("take")
                        .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(CASE_IDS)
                                        .executes(ctx -> change(ctx, 1, false))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                                .executes(ctx -> change(ctx, IntegerArgumentType.getInteger(ctx, "amount"), false))))))
                .then(Commands.literal("list")
                        .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS).executes(CaseCommand::listOf)))
                .then(Commands.literal("reload").executes(CaseCommand::reload)));
    }

    private static void reply(CommandContext<CommandSourceStack> ctx, String text, ChatFormatting color, boolean broadcast) {
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), broadcast);
    }

    private static ServerPlayer self(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) {
            reply(ctx, "Cette commande est reservee aux joueurs.", ChatFormatting.RED, false);
        }
        return p;
    }

    private static int mine(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = self(ctx);
        if (p == null) {
            return 0;
        }
        CaseConfig.ensureLoaded();
        Map<String, Integer> owned = CaseData.all(p.getUUID());
        if (owned.isEmpty()) {
            reply(ctx, "Tu n'as aucune caisse pour le moment.", ChatFormatting.YELLOW, false);
            return 0;
        }
        reply(ctx, "Tes caisses :", ChatFormatting.GOLD, false);
        for (Map.Entry<String, Integer> e : owned.entrySet()) {
            CaseConfig.Case c = CaseConfig.CASES.get(e.getKey());
            reply(ctx, "  " + e.getValue() + " x " + (c == null ? e.getKey() + " (supprimee)" : c.name)
                    + "   ->  /case open " + e.getKey(), ChatFormatting.WHITE, false);
        }
        return owned.size();
    }

    private static int open(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = self(ctx);
        if (p == null) {
            return 0;
        }
        String err = CaseManager.open(p, StringArgumentType.getString(ctx, "id"));
        if (err != null) {
            reply(ctx, err, ChatFormatting.RED, false);
            return 0;
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CaseConfig.ensureLoaded();
        CaseConfig.Case c = CaseConfig.CASES.get(StringArgumentType.getString(ctx, "id").toLowerCase());
        if (c == null) {
            reply(ctx, "Caisse inconnue.", ChatFormatting.RED, false);
            return 0;
        }
        reply(ctx, c.name + " - contenu et chances :", ChatFormatting.GOLD, false);
        for (Map.Entry<CaseConfig.Loot, Double> e : CaseManager.odds(c).entrySet()) {
            CaseConfig.Tier t = CaseConfig.TIERS.get(e.getKey().tier);
            reply(ctx, String.format("  %5.2f %%  [%s] %s", e.getValue(), t.label(), e.getKey().displayLabel()),
                    CaseManager.nearest(t.rgb()), false);
        }
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> ctx, int amount, boolean give) {
        CaseConfig.ensureLoaded();
        String name = StringArgumentType.getString(ctx, "player");
        String id = StringArgumentType.getString(ctx, "id").toLowerCase();
        ServerPlayer target = XpSources.findPlayer(name);
        if (target == null) {
            reply(ctx, "Joueur introuvable (il doit etre connecte) : " + name, ChatFormatting.RED, false);
            return 0;
        }
        CaseConfig.Case c = CaseConfig.CASES.get(id);
        if (c == null) {
            reply(ctx, "Caisse inconnue : " + id + " (voir config/fallenlegion-cases.json).", ChatFormatting.RED, false);
            return 0;
        }
        UUID uuid = target.getUUID();
        CaseData.add(uuid, id, give ? amount : -amount);
        if (give) {
            target.sendSystemMessage(Component.literal("Tu as recu " + amount + " x " + c.name + " ! Ouvre-la avec /case open " + id)
                    .withStyle(ChatFormatting.GOLD));
        }
        reply(ctx, (give ? "+" : "-") + amount + " x " + c.name + " pour " + name + " (total : " + CaseData.get(uuid, id) + ").",
                ChatFormatting.GREEN, true);
        return 1;
    }

    private static int listOf(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer target = XpSources.findPlayer(name);
        if (target == null) {
            reply(ctx, "Joueur introuvable (il doit etre connecte) : " + name, ChatFormatting.RED, false);
            return 0;
        }
        Map<String, Integer> owned = CaseData.all(target.getUUID());
        reply(ctx, owned.isEmpty() ? name + " n'a aucune caisse." : name + " : " + owned, ChatFormatting.WHITE, false);
        return owned.size();
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        List<String> warnings = CaseConfig.reload();
        reply(ctx, "Caisses rechargees : " + CaseConfig.CASES.size() + " caisse(s), " + CaseConfig.TIERS.size() + " paliers.", ChatFormatting.GREEN, true);
        for (String w : warnings) {
            reply(ctx, "Attention : " + w, ChatFormatting.YELLOW, false);
        }
        return 1;
    }
}
