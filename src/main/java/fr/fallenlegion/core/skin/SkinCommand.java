package fr.fallenlegion.core.skin;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import fr.fallenlegion.core.LrBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * /tdmskin create <couteau> <couleur | lame=... manche=...> [nom=..] [coupe=NN] [inverse]
 * /tdmskin model <couteau> <nom>   : copie du modele a retoucher dans Blockbench
 * /tdmskin apply <nom>             : reprend les fichiers modifies (Blockbench)
 * /tdmskin parts <couteau> [coupe=NN] [inverse] : apercu du decoupage lame / manche
 * /tdmskin presets | list | remove <id>
 * (op niveau 2)
 */
public final class SkinCommand {

    /** Premier mot : ids de couteaux. Ensuite : options. */
    private static final SuggestionProvider<CommandSourceStack> CREATE_ARGS = (ctx, builder) -> suggestCreate(builder);

    private static final SuggestionProvider<CommandSourceStack> KNIFE_ARGS = (ctx, builder) -> {
        if (builder.getRemaining().indexOf(' ') < 0) {
            for (String id : LrBridge.meleeIds()) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<CommandSourceStack> SKIN_IDS = (ctx, builder) -> {
        for (String id : SkinForge.listSkins()) {
            builder.suggest(id);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<CommandSourceStack> SKIN_NAMES = (ctx, builder) -> {
        for (String id : SkinForge.listSkins()) {
            builder.suggest(id.substring(id.indexOf(':') + 1));
        }
        return builder.buildFuture();
    };

    private SkinCommand() {}

    private static CompletableFuture<Suggestions> suggestCreate(SuggestionsBuilder builder) {
        String rem = builder.getRemaining();
        int sp = rem.indexOf(' ');
        if (sp < 0) {
            for (String id : LrBridge.meleeIds()) {
                builder.suggest(id);
            }
            return builder.buildFuture();
        }
        int last = rem.lastIndexOf(' ');
        SuggestionsBuilder word = builder.createOffset(builder.getStart() + last + 1);
        String typed = rem.substring(last + 1);
        int eq = typed.indexOf('=');
        if (eq >= 0) {
            String prefix = typed.substring(0, eq + 1);
            SuggestionsBuilder value = builder.createOffset(builder.getStart() + last + 1 + eq + 1);
            if (prefix.equals("lame=") || prefix.equals("manche=")) {
                for (String p : SkinForge.presetNames()) {
                    value.suggest(p);
                }
            }
            return value.buildFuture();
        }
        for (String p : SkinForge.presetNames()) {
            word.suggest(p);
        }
        word.suggest("lame=");
        word.suggest("manche=");
        word.suggest("nom=");
        word.suggest("coupe=");
        word.suggest("inverse");
        return word.buildFuture();
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tdmskin")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("create")
                                .then(Commands.argument("args", StringArgumentType.greedyString()).suggests(CREATE_ARGS)
                                        .executes(SkinCommand::create)))
                        .then(Commands.literal("model")
                                .then(Commands.argument("args", StringArgumentType.greedyString()).suggests(KNIFE_ARGS)
                                        .executes(SkinCommand::model)))
                        .then(Commands.literal("apply")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(SKIN_NAMES)
                                        .executes(SkinCommand::apply)))
                        .then(Commands.literal("parts")
                                .then(Commands.argument("args", StringArgumentType.greedyString()).suggests(KNIFE_ARGS)
                                        .executes(SkinCommand::parts)))
                        .then(Commands.literal("presets").executes(SkinCommand::presets))
                        .then(Commands.literal("list").executes(SkinCommand::list))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.greedyString()).suggests(SKIN_IDS)
                                        .executes(SkinCommand::remove))));
    }

    private static void reply(CommandContext<CommandSourceStack> ctx, String text, ChatFormatting color, boolean broadcast) {
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), broadcast);
    }

    private static void created(CommandContext<CommandSourceStack> ctx, SkinForge.Result r) {
        reply(ctx, "Skin cree : " + r.id() + " (" + r.label() + ")", ChatFormatting.GREEN, true);
        reply(ctx, "C'est un NOUVEL objet avec son propre id : il sera ajoute tout seul a COD Matchmaking (slots ITEM) apres le redemarrage.",
                ChatFormatting.GRAY, false);
        reply(ctx, "Fichier : " + r.zipPath() + "  -> FERME COMPLETEMENT le jeu (ou redemarre le serveur) et relance : TACZ/LR ne lisent "
                + "le dossier tacz/ qu'au demarrage. Sur serveur, mets aussi ce zip dans le dossier tacz/ de chaque joueur.", ChatFormatting.YELLOW, false);
    }

    private static int create(CommandContext<CommandSourceStack> ctx) {
        String[] parts = StringArgumentType.getString(ctx, "args").trim().split("\\s+");
        if (parts.length < 2) {
            reply(ctx, "Utilisation : /tdmskin create <couteau> <couleur>   ou   <couteau> lame=or manche=noir", ChatFormatting.RED, false);
            return 0;
        }
        try {
            created(ctx, SkinForge.create(parts[0], Arrays.copyOfRange(parts, 1, parts.length)));
            return 1;
        } catch (SkinForge.SkinException e) {
            reply(ctx, e.getMessage(), ChatFormatting.RED, false);
            return 0;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] /tdmskin create : {}", String.valueOf(t));
            reply(ctx, "Erreur inattendue : " + t + " (voir latest.log)", ChatFormatting.RED, false);
            return 0;
        }
    }

    private static int model(CommandContext<CommandSourceStack> ctx) {
        String[] parts = StringArgumentType.getString(ctx, "args").trim().split("\\s+");
        if (parts.length < 2) {
            reply(ctx, "Utilisation : /tdmskin model <couteau> <nom>   ex. /tdmskin model lrtactical:karambit karambit_long", ChatFormatting.RED, false);
            return 0;
        }
        try {
            SkinForge.Result r = SkinForge.createModel(parts[0], parts[1]);
            reply(ctx, "Variante de modele creee : " + r.id() + " (ajoutee a COD Matchmaking apres un redemarrage complet)", ChatFormatting.GREEN, true);
            reply(ctx, "Fichiers a retoucher dans Blockbench : skin_atelier/" + parts[1].toLowerCase() + "/ (lis LISEZMOI.txt).", ChatFormatting.YELLOW, false);
            reply(ctx, "Quand c'est fini : remplace les fichiers, tape /tdmskin apply " + parts[1].toLowerCase() + ", puis redemarre.", ChatFormatting.YELLOW, false);
            return 1;
        } catch (SkinForge.SkinException e) {
            reply(ctx, e.getMessage(), ChatFormatting.RED, false);
            return 0;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] /tdmskin model : {}", String.valueOf(t));
            reply(ctx, "Erreur inattendue : " + t + " (voir latest.log)", ChatFormatting.RED, false);
            return 0;
        }
    }

    private static int apply(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        try {
            List<String> warnings = SkinForge.applyModel(name);
            reply(ctx, "Modele '" + name + "' mis a jour dans le pack (redemarre le serveur, redistribue le zip).", ChatFormatting.GREEN, true);
            for (String w : warnings) {
                reply(ctx, "Attention : " + w, ChatFormatting.YELLOW, false);
            }
            return 1;
        } catch (SkinForge.SkinException e) {
            reply(ctx, e.getMessage(), ChatFormatting.RED, false);
            return 0;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] /tdmskin apply : {}", String.valueOf(t));
            reply(ctx, "Erreur inattendue : " + t + " (voir latest.log)", ChatFormatting.RED, false);
            return 0;
        }
    }

    private static int parts(CommandContext<CommandSourceStack> ctx) {
        String[] parts = StringArgumentType.getString(ctx, "args").trim().split("\\s+");
        try {
            String res = SkinForge.preview(parts[0], Arrays.copyOfRange(parts, 1, parts.length));
            String[] r = res.split("\\|");
            reply(ctx, "Apercu ecrit : " + r[0] + "  (lame en rouge, manche en bleu).", ChatFormatting.GREEN, false);
            reply(ctx, "La lame occupe " + r[1] + " % de la longueur depuis la pointe. Ajuste avec coupe=NN (10 a 90) ou inverse.", ChatFormatting.GRAY, false);
            return 1;
        } catch (SkinForge.SkinException e) {
            reply(ctx, e.getMessage(), ChatFormatting.RED, false);
            return 0;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] /tdmskin parts : {}", String.valueOf(t));
            reply(ctx, "Erreur inattendue : " + t + " (voir latest.log)", ChatFormatting.RED, false);
            return 0;
        }
    }

    private static int presets(CommandContext<CommandSourceStack> ctx) {
        reply(ctx, "Couleurs : " + String.join(", ", SkinForge.colorNames()), ChatFormatting.WHITE, false);
        reply(ctx, "Motifs : " + String.join(", ", SkinForge.patternNames()), ChatFormatting.YELLOW, false);
        reply(ctx, "Une couleur pour tout le couteau : /tdmskin create lrtactical:karambit or", ChatFormatting.GRAY, false);
        reply(ctx, "Par partie : lame=or manche=noir   (une seule partie : l'autre reste d'origine). Les motifs marchent aussi par partie : lame=chantier manche=carbone", ChatFormatting.GRAY, false);
        reply(ctx, "prestige = lame doree + manche blanc avec une etoile doree.", ChatFormatting.GRAY, false);
        reply(ctx, "Options : h<0-359> = teinte libre (h200) ; <couleur>+<hexa> = avec contour (rouge+ffffff) ; contour+<hexa> = contour seul ; "
                + "nom=... ; coupe=NN (% de lame) ; inverse.", ChatFormatting.GRAY, false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        List<String> ids = SkinForge.listSkins();
        reply(ctx, ids.isEmpty() ? "Aucun skin cree." : "Skins : " + String.join(", ", ids),
                ids.isEmpty() ? ChatFormatting.YELLOW : ChatFormatting.GREEN, false);
        return ids.size();
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        String id = StringArgumentType.getString(ctx, "id").trim();
        try {
            if (SkinForge.remove(id)) {
                reply(ctx, "Skin supprime du pack : " + id + " (redemarre le serveur ; remplace le zip chez les joueurs).", ChatFormatting.GREEN, true);
                return 1;
            }
            reply(ctx, "Skin introuvable : " + id, ChatFormatting.YELLOW, false);
        } catch (SkinForge.SkinException e) {
            reply(ctx, e.getMessage(), ChatFormatting.RED, false);
        }
        return 0;
    }
}
