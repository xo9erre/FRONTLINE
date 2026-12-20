package fr.fallenlegion;

import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/**
 * Joueurs : /ranked (rejoindre), /ranked top, /ranked me
 * Admin (OP 2) :
 *   /fl modes <carte>                      modes possibles et pourquoi pas les autres
 *   /fl modes <carte> disable|enable <mode>
 *   /fl modes <carte> set <mode>           change le mode maintenant (carte libre)
 *   /fl ranked reset                       remet le classement a zero
 */
public final class FlCommand {
    private static final SuggestionProvider<CommandSourceStack> MAPS =
            (ctx, b) -> SharedSuggestionProvider.suggest(MapRegistry.getInstance().getMapNames(), b);
    private static final SuggestionProvider<CommandSourceStack> MODES =
            (ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(FlMode.values()).map(m -> m.name().toLowerCase(Locale.ROOT)), b);

    private static final SuggestionProvider<CommandSourceStack> RANKS =
            (ctx, b) -> SharedSuggestionProvider.suggest(BrConfig.get().rankNames.stream().map(n -> n.toLowerCase(Locale.ROOT)), b);
    private static final SuggestionProvider<CommandSourceStack> DIVISIONS =
            (ctx, b) -> SharedSuggestionProvider.suggest(java.util.stream.IntStream.rangeClosed(1, BrConfig.get().divisions())
                    .mapToObj(BrConfig::roman), b);
    private static final SuggestionProvider<CommandSourceStack> CATEGORIES =
            (ctx, b) -> SharedSuggestionProvider.suggest(new String[]{"primary", "secondary", "grenade", "armor", "items"}, b);
    private static final SuggestionProvider<CommandSourceStack> REWARD_IDS =
            (ctx, b) -> SharedSuggestionProvider.suggest(Rewards.list().stream().map(r -> r[1]), b);

    private FlCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("ranked")
            .executes(FlCommand::rankedJoin)
            .then(Commands.literal("top").executes(FlCommand::rankedTop))
            .then(Commands.literal("me").executes(FlCommand::rankedMe))
            .then(Commands.literal("paliers").executes(FlCommand::rankedTiers))
            .then(Commands.literal("saison").executes(FlCommand::seasonInfo)));

        d.register(Commands.literal("defis").executes(FlCommand::challenges));
        d.register(Commands.literal("noel").executes(c -> {
            var p = c.getSource().getPlayerOrException();
            if (!Noel.active()) {
                return fail(c, "Pas d'event de Noël en cours.");
            }
            if (fr.fallenlegion.net.FlNetwork.hasMod(p)) {
                Noel.sendMenu(p, true, -1);
                return 1;
            }
            Noel.claim(p);
            line(c, "== CALENDRIER DE L'AVENT : " + Noel.opened(p.getUUID()) + "/" + Noel.total() + " (fin dans " + Noel.daysLeft() + ") ==",
                    ChatFormatting.RED);
            for (String l : Noel.lines(p.getUUID())) {
                line(c, l, l.startsWith("✔") ? ChatFormatting.GREEN : ChatFormatting.WHITE);
            }
            line(c, "Une case par jour (ouverte avec /noel) ; une case ratée est perdue. Les défis de Noël sont dans /defis.", ChatFormatting.GRAY);
            return 1;
        }));
        d.register(Commands.literal("caisses").executes(c -> {
            CaseBridge.sync(c.getSource().getPlayerOrException(), true);
            return 1;
        }));

        // Parrainage sans le menu (joueurs sans le mod) : /parrainage affiche le code, /parrainage <code> le saisit.
        d.register(Commands.literal("parrainage")
            .executes(c -> {
                var p = c.getSource().getPlayerOrException();
                Referrals.onLogin(p);
                c.getSource().sendSuccess(() -> Component.literal("Ton code de parrainage : " + Referrals.codeFor(p)
                        + " · un nouveau joueur le saisit avec /parrainage <code>"), false);
                return 1;
            })
            .then(Commands.argument("code", StringArgumentType.word()).executes(c -> {
                var p = c.getSource().getPlayerOrException();
                String err = Referrals.submit(p, StringArgumentType.getString(c, "code"));
                if (err != null) {
                    c.getSource().sendFailure(Component.literal(err));
                    return 0;
                }
                return 1;
            })));

        d.register(Commands.literal("fl").requires(s -> s.hasPermission(2))
            .then(Commands.literal("parrainage")
                .then(Commands.literal("info").then(Commands.argument("joueur", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(Referrals.knownNames(), b))
                    .executes(c -> {
                        for (String line : Referrals.info(StringArgumentType.getString(c, "joueur"))) {
                            c.getSource().sendSuccess(() -> Component.literal(line), false);
                        }
                        return 1;
                    })))
                .then(Commands.literal("retirer").then(Commands.argument("joueur", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(Referrals.knownNames(), b))
                    .executes(c -> {
                        String r = Referrals.unlink(StringArgumentType.getString(c, "joueur"));
                        c.getSource().sendSuccess(() -> Component.literal(r), true);
                        return 1;
                    }))))
            .then(Commands.literal("modes").then(Commands.argument("map", StringArgumentType.word()).suggests(MAPS)
                .executes(FlCommand::modesList)
                .then(Commands.literal("disable").then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES)
                    .executes(c -> modesToggle(c, false))))
                .then(Commands.literal("enable").then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES)
                    .executes(c -> modesToggle(c, true))))
                .then(Commands.literal("set").then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES)
                    .executes(FlCommand::modesSet)))))
            .then(Commands.literal("survie").then(Commands.literal("spawn").then(Commands.argument("map", StringArgumentType.word()).suggests(MAPS)
                .executes(c -> survieSpawn(c, "list"))
                .then(Commands.literal("add").executes(c -> survieSpawn(c, "add")))
                .then(Commands.literal("remove").executes(c -> survieSpawn(c, "remove")))
                .then(Commands.literal("clear").executes(c -> survieSpawn(c, "clear"))))))
            .then(Commands.literal("ranked").then(Commands.literal("reset").executes(FlCommand::rankedReset)))
            .then(Commands.literal("pnj")
                .then(Commands.literal("add").then(Commands.argument("role", StringArgumentType.string())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(NpcEntity.ROLES, b))
                    .executes(c -> npcAdd(c, null))
                    .then(Commands.argument("nom", StringArgumentType.greedyString()).executes(c -> npcAdd(c, StringArgumentType.getString(c, "nom"))))))
                .then(Commands.literal("skin").then(Commands.argument("joueur", StringArgumentType.word()).executes(c -> {
                    NpcEntity n = nearestNpc(c.getSource());
                    if (n == null) {
                        c.getSource().sendFailure(Component.literal("Aucun PNJ a moins de 5 blocs."));
                        return 0;
                    }
                    String who = StringArgumentType.getString(c, "joueur");
                    if (!n.setSkinFrom(who)) {
                        c.getSource().sendFailure(Component.literal(who + " n'est jamais venu sur le serveur : skin inconnu."));
                        return 0;
                    }
                    c.getSource().sendSuccess(() -> Component.literal("Skin de " + who + " applique."), false);
                    return 1;
                })))
                .then(Commands.literal("remove").executes(c -> {
                    NpcEntity n = nearestNpc(c.getSource());
                    if (n == null) {
                        c.getSource().sendFailure(Component.literal("Aucun PNJ a moins de 5 blocs."));
                        return 0;
                    }
                    n.discard();
                    c.getSource().sendSuccess(() -> Component.literal("PNJ retire."), false);
                    return 1;
                }))
                .then(Commands.literal("list").executes(c -> {
                    int n = 0;
                    for (net.minecraft.server.level.ServerLevel lvl : c.getSource().getServer().getAllLevels()) {
                        for (net.minecraft.world.entity.Entity e : lvl.getAllEntities()) {
                            if (e instanceof NpcEntity npc) {
                                n++;
                                String line = npc.role() + " a " + e.blockPosition().toShortString() + " (" + lvl.dimension().location() + ")";
                                c.getSource().sendSuccess(() -> Component.literal(line), false);
                            }
                        }
                    }
                    int total = n;
                    c.getSource().sendSuccess(() -> Component.literal(total + " PNJ charge(s)."), false);
                    return total;
                })))
            .then(Commands.literal("trim")
                .then(Commands.literal("give").then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                    .then(Commands.argument("trim", StringArgumentType.greedyString())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Trims.keys(), b))
                        .executes(c -> {
                            var p = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur");
                            String key = StringArgumentType.getString(c, "trim").trim();
                            if (Trims.entry(key) == null) {
                                c.getSource().sendFailure(Component.literal("Trim inconnu : " + key + " (pattern:<id> ou material:<id>, voir trims.json)"));
                                return 0;
                            }
                            boolean given = Trims.give(p, key, true);
                            c.getSource().sendSuccess(() -> Component.literal(given ? Trims.label(key) + " donné à " + p.getName().getString()
                                    : p.getName().getString() + " l'a déjà"), false);
                            return given ? 1 : 0;
                        }))))
                .then(Commands.literal("list").then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                    .executes(c -> {
                        var p = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur");
                        StringBuilder sb = new StringBuilder("Trims de " + p.getName().getString() + " :");
                        for (String k : Trims.keys()) {
                            if (Trims.unlocked(p.getUUID(), k)) {
                                sb.append(' ').append(k);
                            }
                        }
                        c.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
                        return 1;
                    }))))
            .then(Commands.literal("quete")
                .then(Commands.literal("statut").then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                    .executes(c -> {
                        var p = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur");
                        String st = Quests.status(p.getUUID());
                        c.getSource().sendSuccess(() -> Component.literal("Quêtes de " + p.getName().getString() + " :" + st), false);
                        return 1;
                    })))
                .then(Commands.argument("action", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("reveler", "terminer", "reset"), b))
                    .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                        .then(Commands.argument("quete", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(Quests.ids(), b))
                            .executes(c -> {
                                var p = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur");
                                Quests.Def qd = Quests.def(StringArgumentType.getString(c, "quete"));
                                if (qd == null) {
                                    c.getSource().sendFailure(Component.literal("Quête inconnue (voir quests.json)."));
                                    return 0;
                                }
                                String r = Quests.admin(p, StringArgumentType.getString(c, "action"), qd);
                                c.getSource().sendSuccess(() -> Component.literal(r), false);
                                return 1;
                            })))))
            .then(Commands.literal("anim")
                .then(Commands.literal("give").then(Commands.argument("anim", StringArgumentType.word()).suggests(ANIM_IDS)
                    .executes(c -> unlockCmd(c, "anim", Cosmetics.ANIMS, StringArgumentType.getString(c, "anim"),
                            c.getSource().getPlayerOrException(), true))
                    .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c -> unlockCmd(c, "anim", Cosmetics.ANIMS, StringArgumentType.getString(c, "anim"),
                                net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur"), true)))))
                .then(Commands.literal("retirer").then(Commands.argument("anim", StringArgumentType.word()).suggests(ANIM_IDS)
                    .executes(c -> unlockCmd(c, "anim", Cosmetics.ANIMS, StringArgumentType.getString(c, "anim"),
                            c.getSource().getPlayerOrException(), false))
                    .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c -> unlockCmd(c, "anim", Cosmetics.ANIMS, StringArgumentType.getString(c, "anim"),
                                net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur"), false))))))
            .then(Commands.literal("serie")
                .then(Commands.literal("debloquer").then(Commands.argument("serie", StringArgumentType.word()).suggests(STREAK_IDS)
                    .executes(c -> unlockCmd(c, "streak", streakIds(), StringArgumentType.getString(c, "serie"),
                            c.getSource().getPlayerOrException(), true))
                    .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c -> unlockCmd(c, "streak", streakIds(), StringArgumentType.getString(c, "serie"),
                                net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur"), true)))))
                .then(Commands.literal("retirer").then(Commands.argument("serie", StringArgumentType.word()).suggests(STREAK_IDS)
                    .executes(c -> unlockCmd(c, "streak", streakIds(), StringArgumentType.getString(c, "serie"),
                            c.getSource().getPlayerOrException(), false))
                    .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c -> unlockCmd(c, "streak", streakIds(), StringArgumentType.getString(c, "serie"),
                                net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur"), false)))))
                .then(Commands.argument("joueur", net.minecraft.commands.arguments.EntityArgument.player())
                .then(Commands.argument("recompense", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(StreakDefs.ALL.stream().map(StreakDefs.Def::id).toList(), b))
                    .executes(c -> {
                        var p = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "joueur");
                        if (!Killstreaks.give(p, StringArgumentType.getString(c, "recompense"))) {
                            c.getSource().sendFailure(Component.literal("Joueur hors partie ou serie inconnue."));
                            return 0;
                        }
                        return 1;
                    }))))
            .then(Commands.literal("saison")
                .then(Commands.literal("info").executes(FlCommand::seasonInfo))
                .then(Commands.literal("fin").then(Commands.literal("confirmer").executes(FlCommand::seasonEnd)))
                .then(Commands.literal("date")
                    .then(Commands.literal("aucune").executes(c -> seasonDate(c, null)))
                    .then(Commands.argument("date", StringArgumentType.word())
                        .executes(c -> seasonDate(c, StringArgumentType.getString(c, "date"))))))
            .then(Commands.literal("reward")
                .then(Commands.literal("list").executes(FlCommand::rewardList))
                .then(Commands.literal("hand")
                    .then(Commands.literal("top").then(Commands.argument("n", IntegerArgumentType.integer(1, 100))
                        .executes(c -> rewardTop(c, null))
                        .then(Commands.argument("categorie", StringArgumentType.word()).suggests(CATEGORIES)
                            .executes(c -> rewardTop(c, StringArgumentType.getString(c, "categorie"))))))
                    .then(Commands.argument("rang", StringArgumentType.word()).suggests(RANKS)
                        .then(Commands.argument("division", StringArgumentType.word()).suggests(DIVISIONS)
                            .executes(c -> rewardRank(c, null))
                            .then(Commands.argument("categorie", StringArgumentType.word()).suggests(CATEGORIES)
                                .executes(c -> rewardRank(c, StringArgumentType.getString(c, "categorie")))))))
                .then(Commands.literal("id")
                    .then(Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                        .then(Commands.argument("rang", StringArgumentType.word()).suggests(RANKS)
                            .then(Commands.argument("division", StringArgumentType.word()).suggests(DIVISIONS)
                                .executes(FlCommand::rewardRankId)))))
                .then(Commands.literal("remove")
                    .then(Commands.literal("hand").executes(FlCommand::rewardRemoveHand))
                    .then(Commands.literal("id").then(Commands.argument("id", StringArgumentType.greedyString()).suggests(REWARD_IDS)
                        .executes(c -> rewardRemove(c, StringArgumentType.getString(c, "id"))))))));
    }

    private static void line(CommandContext<CommandSourceStack> c, String text, ChatFormatting color) {
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }

    private static final SuggestionProvider<CommandSourceStack> ANIM_IDS = (c, b) -> SharedSuggestionProvider.suggest(
            java.util.stream.Stream.concat(Cosmetics.ANIMS.stream(), java.util.stream.Stream.of("tout")).toList(), b);
    private static final SuggestionProvider<CommandSourceStack> STREAK_IDS = (c, b) -> SharedSuggestionProvider.suggest(
            java.util.stream.Stream.concat(streakIds().stream(), java.util.stream.Stream.of("tout")).toList(), b);

    private static List<String> streakIds() {
        return StreakDefs.ALL.stream().filter(d -> !d.free()).map(StreakDefs.Def::id).toList();
    }

    /** /fl anim give|retirer et /fl serie debloquer|retirer : deblocage "type:id", ou "tout". */
    private static int unlockCmd(CommandContext<CommandSourceStack> c, String type, List<String> known, String id,
                                 net.minecraft.server.level.ServerPlayer p, boolean give) {
        String key = id.toLowerCase(Locale.ROOT);
        List<String> ids = key.equals("tout") ? known : List.of(key);
        if (!key.equals("tout") && !known.contains(key)) {
            return fail(c, "Inconnu : " + id + " (" + String.join(", ", known) + ", tout)");
        }
        int n = 0;
        for (String k : ids) {
            boolean done = give ? fr.fallenlegion.core.unlock.UnlockManager.grantForced(p, type + ":" + k)
                    : fr.fallenlegion.core.unlock.UnlockManager.revoke(p, type + ":" + k);
            if (done) {
                n++;
            }
        }
        if (type.equals("anim")) {
            Cosmetics.sync(p);
        } else {
            Killstreaks.resync(p);
        }
        int total = n;
        String what = type.equals("anim") ? "animation(s)" : "série(s)";
        c.getSource().sendSuccess(() -> Component.literal(total + " " + what + (give ? " donnée(s) à " : " retirée(s) à ")
                + p.getName().getString() + (total == 0 ? " (rien à changer)" : "")), true);
        return Math.max(1, total);
    }

    private static int fail(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Component.literal(text));
        return 0;
    }

    private static int rankedJoin(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        RankedManager.joinRanked(c.getSource().getPlayerOrException());
        return 1;
    }

    private static int rankedTop(CommandContext<CommandSourceStack> c) {
        List<Map.Entry<String, StatsStore.PlayerStats>> board = StatsStore.leaderboard();
        line(c, "== CLASSEMENT RANKED ==", ChatFormatting.GOLD);
        if (board.isEmpty()) {
            line(c, "Personne n'a encore joue en ranked.", ChatFormatting.GRAY);
        }
        for (int i = 0; i < Math.min(10, board.size()); i++) {
            StatsStore.PlayerStats p = board.get(i).getValue();
            line(c, "#" + (i + 1) + "  " + p.name + "  " + p.points + " RP  (" + Ranks.name(p) + ")",
                    i == 0 ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
        }
        return board.size();
    }

    private static int rankedMe(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        StatsStore.PlayerStats p = StatsStore.get(player.getUUID(), player.getName().getString());
        double kd = p.rankedDeaths > 0 ? (double) p.rankedKills / p.rankedDeaths : p.rankedKills;
        line(c, p.points + " RP (" + Ranks.name(p) + ")  |  " + p.rankedMatches + " parties  |  "
                + p.rankedKills + " kills / " + p.rankedDeaths + " morts  |  K/D " + String.format(Locale.ROOT, "%.2f", kd),
                ChatFormatting.GOLD);
        if (Seasons.enabled()) {
            line(c, Seasons.label() + (p.seasonBest != null ? "  |  meilleur rang : " + BrConfig.get().rankName(p.seasonBest) : ""),
                    ChatFormatting.YELLOW);
        }
        if (p.badges != null && !p.badges.isEmpty()) {
            line(c, "Badges : " + String.join(", ", p.badges), ChatFormatting.LIGHT_PURPLE);
        }
        return 1;
    }

    /** Table des paliers generee par la courbe de config.json. */
    private static int rankedTiers(CommandContext<CommandSourceStack> c) {
        BrConfig cfg = BrConfig.get();
        int[] t = cfg.rankThresholds();
        line(c, "== PALIERS RANKED (" + cfg.rankCurve + ", " + cfg.rankFirstStep + " -> " + cfg.rankLastStep + " RP) ==",
                ChatFormatting.GOLD);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length; i++) {
            sb.append(cfg.rankName(i)).append(" ").append(t[i]);
            if (cfg.rankDivision(i) == cfg.divisions() - 1 || i == t.length - 1) {
                line(c, sb.toString(), ChatFormatting.WHITE);
                sb.setLength(0);
            } else {
                sb.append("  |  ");
            }
        }
        return t.length;
    }

    // ------------------------------------------------------------------ defis et saisons

    private static int challenges(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        List<Challenges.Row> rows = Challenges.rows(player.getUUID());
        boolean weekly = false;
        line(c, "== DEFIS DU JOUR (renouvellement dans " + Challenges.timeLeft(false) + ") ==", ChatFormatting.GOLD);
        for (Challenges.Row r : rows) {
            if (r.weekly() && !weekly) {
                weekly = true;
                line(c, "== DEFIS DE LA SEMAINE (renouvellement dans " + Challenges.timeLeft(true) + ") ==", ChatFormatting.GOLD);
            }
            boolean done = r.progress() >= r.target();
            line(c, (done ? "[OK] " : "[  ] ") + r.text() + "  " + r.progress() + "/" + r.target() + "  (+" + r.xp() + " XP)",
                    done ? ChatFormatting.GREEN : ChatFormatting.WHITE);
        }
        return rows.size();
    }

    private static int seasonInfo(CommandContext<CommandSourceStack> c) {
        if (!Seasons.enabled()) {
            return fail(c, "Pas de saisons (\"seasons\": false dans config.json).");
        }
        line(c, Seasons.label() + ". En fin de saison : badge du meilleur rang atteint, puis tout le monde repart Bronze I.",
                ChatFormatting.GOLD);
        return 1;
    }

    private static int seasonDate(CommandContext<CommandSourceStack> c, String date) {
        try {
            Seasons.setPlannedEnd(date == null ? null : java.time.LocalDate.parse(date));
        } catch (java.time.format.DateTimeParseException e) {
            return fail(c, "Date invalide, format AAAA-MM-JJ (ex. 2027-02-01).");
        }
        line(c, (date == null ? "Date de fin retiree. " : "Fin annoncee : " + date + ". ")
                + "Le reset reste manuel : /fl saison fin confirmer.", ChatFormatting.GREEN);
        return 1;
    }

    private static int seasonEnd(CommandContext<CommandSourceStack> c) {
        Seasons.end(c.getSource().getServer());
        line(c, "Saison terminee de force.", ChatFormatting.GREEN);
        return 1;
    }

    // ------------------------------------------------------------------ recompenses ranked

    private static int rewardRank(CommandContext<CommandSourceStack> c, String category) throws CommandSyntaxException {
        int palier = Rewards.parsePalier(StringArgumentType.getString(c, "rang"), StringArgumentType.getString(c, "division"));
        if (palier < 0) {
            return fail(c, "Rang inconnu. Exemple : /fl reward hand or III  (rangs : "
                    + String.join(", ", BrConfig.get().rankNames) + ", divisions I a " + BrConfig.roman(BrConfig.get().divisions()) + ")");
        }
        return rewardHand(c, Rewards.RANK_BASE + palier, category);
    }

    /** /fl reward id <id> <rang> <division> : comme "hand", sans tenir l'objet (doit etre au catalogue). */
    private static int rewardRankId(CommandContext<CommandSourceStack> c) {
        String id = net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "id").toString();
        int palier = Rewards.parsePalier(StringArgumentType.getString(c, "rang"), StringArgumentType.getString(c, "division"));
        if (palier < 0) {
            return fail(c, "Rang inconnu (rangs : " + String.join(", ", BrConfig.get().rankNames)
                    + ", divisions I a " + BrConfig.roman(BrConfig.get().divisions()) + ")");
        }
        com.codmatchmaking.weapon.WeaponDefinition def = com.codmatchmaking.weapon.WeaponRegistry.getInstance().getWeapon(id);
        if (def == null) {
            return fail(c, id + " n'est pas dans le catalogue (redemarre le serveur apres avoir ajoute un skin).");
        }
        // Une arme "recompense seulement" (caisses) resterait bloquee pour tous : on la sort de cette liste.
        boolean wasCrateOnly = fr.fallenlegion.core.unlock.UnlockManager.isRewardOnly(id)
                && fr.fallenlegion.core.unlock.UnlockManager.removeReward(id);
        int level = Rewards.RANK_BASE + palier;
        Rewards.register(c.getSource().getServer(), new Rewards.HandItem(id, false, def.getCategory(), def.getDisplayName()), level, null);
        line(c, "Recompense " + Rewards.label(level) + " : " + def.getDisplayName() + "  [" + id + "]"
                + (wasCrateOnly ? " (retiree des recompenses de caisse)" : ""), ChatFormatting.GREEN);
        return 1;
    }

    private static int rewardTop(CommandContext<CommandSourceStack> c, String category) throws CommandSyntaxException {
        return rewardHand(c, Rewards.TOP_BASE + IntegerArgumentType.getInteger(c, "n"), category);
    }

    private static int rewardHand(CommandContext<CommandSourceStack> c, int level, String category) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        Rewards.HandItem item = Rewards.identify(player.getMainHandItem());
        if (item == null) {
            return fail(c, "Tiens en main (main droite) l'arme, la grenade, le couteau, l'objet ou l'accessoire a recompenser.");
        }
        com.codmatchmaking.weapon.WeaponCategory cat = null;
        if (category != null) {
            if (item.attachment()) {
                return fail(c, "Un accessoire n'a pas de categorie : retire le dernier argument.");
            }
            cat = com.codmatchmaking.weapon.WeaponCategory.fromString(category);
            if (cat == null) {
                return fail(c, "Categorie inconnue : primary, secondary, grenade, armor ou items.");
            }
        }
        String id = Rewards.register(c.getSource().getServer(), item, level, cat);
        if (id == null) {
            return fail(c, "Accessoire " + item.id() + " introuvable dans le catalogue codmatchmaking (essaie /tdm weapon scan).");
        }
        com.codmatchmaking.weapon.WeaponDefinition def = com.codmatchmaking.weapon.WeaponRegistry.getInstance().getWeapon(id);
        String kind = item.attachment() ? "accessoire" : def != null ? def.getCategory().name().toLowerCase(Locale.ROOT) : "?";
        line(c, "Recompense " + Rewards.label(level) + " : " + item.name() + "  [" + id + ", " + kind + "]", ChatFormatting.GREEN);
        if (!item.attachment() && def != null && def.getCategory() == com.codmatchmaking.weapon.WeaponCategory.ITEMS
                && item.id().contains(":") && player.getMainHandItem().hasTag()) {
            line(c, "Attention : en categorie items, codmatchmaking recree l'objet sans ses donnees NBT.", ChatFormatting.YELLOW);
        }
        return 1;
    }

    private static int rewardRemoveHand(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Rewards.HandItem item = Rewards.identify(c.getSource().getPlayerOrException().getMainHandItem());
        if (item == null) {
            return fail(c, "Rien en main.");
        }
        return rewardRemove(c, item.id());
    }

    private static int rewardRemove(CommandContext<CommandSourceStack> c, String id) {
        if (!Rewards.unregister(c.getSource().getServer(), id.trim())) {
            return fail(c, id + " n'est pas une recompense ranked.");
        }
        line(c, id + " n'est plus une recompense (niveau d'origine restaure).", ChatFormatting.GREEN);
        return 1;
    }

    private static int rewardList(CommandContext<CommandSourceStack> c) {
        List<String[]> rows = Rewards.list();
        line(c, "== RECOMPENSES RANKED (" + rows.size() + ") ==", ChatFormatting.GOLD);
        for (String[] r : rows) {
            line(c, r[0] + "  " + r[2] + "  [" + r[1] + ", " + r[3].toLowerCase(Locale.ROOT) + "]", ChatFormatting.WHITE);
        }
        return rows.size();
    }

    private static MapDefinition map(CommandContext<CommandSourceStack> c) {
        return MapRegistry.getInstance().getMap(StringArgumentType.getString(c, "map"));
    }

    private static int modesList(CommandContext<CommandSourceStack> c) {
        MapDefinition def = map(c);
        if (def == null) {
            return fail(c, "Carte inconnue.");
        }
        line(c, "== " + def.getName() + " (mode actuel : " + MapModes.current(def).displayName + ") ==", ChatFormatting.GOLD);
        int ok = 0;
        for (FlMode m : FlMode.values()) {
            String why = MapModes.whyNot(def, m);
            if (why == null) {
                ok++;
                line(c, " OK  " + m.displayName, ChatFormatting.GREEN);
            } else {
                line(c, " --  " + m.displayName + " : " + why, ChatFormatting.GRAY);
            }
        }
        return ok;
    }

    private static int modesToggle(CommandContext<CommandSourceStack> c, boolean enable) {
        MapDefinition def = map(c);
        FlMode mode = FlMode.parse(StringArgumentType.getString(c, "mode"));
        if (def == null || mode == null) {
            return fail(c, "Carte ou mode inconnu.");
        }
        BrMaps.MapData d = BrMaps.getOrCreate(def.getName());
        d.disabledModes.removeIf(m -> m.equalsIgnoreCase(mode.name()));
        if (!enable) {
            d.disabledModes.add(mode.name());
        }
        BrMaps.save();
        String why = MapModes.whyNot(def, mode);
        line(c, mode.displayName + " sur " + def.getName() + " : " + (why == null ? "propose au vote/ranked" : "non propose (" + why + ")"),
                why == null ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        return 1;
    }

    private static int modesSet(CommandContext<CommandSourceStack> c) {
        MapDefinition def = map(c);
        FlMode mode = FlMode.parse(StringArgumentType.getString(c, "mode"));
        if (def == null || mode == null) {
            return fail(c, "Carte ou mode inconnu.");
        }
        if (!MapModes.isFree(def, null)) {
            return fail(c, "Carte occupee par une partie.");
        }
        String why = MapModes.whyNot(def, mode);
        if (why != null) {
            return fail(c, "Impossible : " + why);
        }
        boolean done = MapModes.apply(c.getSource().getServer(), def.getName(), mode);
        line(c, done ? def.getName() + " passe en " + mode.displayName : "Echec, mode actuel : " + MapModes.current(def).displayName,
                done ? ChatFormatting.GREEN : ChatFormatting.RED);
        return done ? 1 : 0;
    }

    private static int rankedReset(CommandContext<CommandSourceStack> c) {
        StatsStore.resetRanked();
        StatsStore.save();
        Rewards.syncRankAll(c.getSource().getServer());
        line(c, "Classement ranked remis a zero (stats d'armes conservees).", ChatFormatting.GREEN);
        return 1;
    }

    private static int npcAdd(CommandContext<CommandSourceStack> c, String name) {
        String role = StringArgumentType.getString(c, "role").toLowerCase(Locale.ROOT);
        if (!NpcEntity.ROLES.contains(role) && !role.startsWith("cmd:")) {
            c.getSource().sendFailure(Component.literal("Role inconnu : " + role + " (" + String.join(", ", NpcEntity.ROLES) + ", ou \"cmd:<commande>\")"));
            return 0;
        }
        CommandSourceStack src = c.getSource();
        NpcEntity n = Npcs.NPC.get().create(src.getLevel());
        if (n == null) {
            return 0;
        }
        net.minecraft.world.phys.Vec3 pos = src.getPosition();
        float yaw = src.getRotation().y;
        n.moveTo(pos.x, pos.y, pos.z, yaw, 0F);
        n.setYHeadRot(yaw);
        n.setYBodyRot(yaw);
        if (src.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) {
            n.setSkinFrom(p.getGameProfile().getName());
        }
        src.getLevel().addFreshEntity(n);
        n.setRole(role, name);
        src.sendSuccess(() -> Component.literal("PNJ " + role + " pose. Skin : /fl pnj skin <joueur>"), false);
        return 1;
    }

    private static NpcEntity nearestNpc(CommandSourceStack src) {
        net.minecraft.world.phys.Vec3 pos = src.getPosition();
        NpcEntity best = null;
        double bd = 25;
        for (NpcEntity n : src.getLevel().getEntitiesOfClass(NpcEntity.class, new net.minecraft.world.phys.AABB(pos, pos).inflate(5))) {
            double d = n.distanceToSqr(pos);
            if (d < bd) {
                bd = d;
                best = n;
            }
        }
        return best;
    }

    /** /fl survie spawn <carte> [add|remove|clear] : points d'apparition des monstres reserves a la Survie. */
    private static int survieSpawn(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String action) {
        String map = StringArgumentType.getString(c, "map");
        if (com.codmatchmaking.map.MapRegistry.getInstance().getMap(map) == null) {
            c.getSource().sendFailure(Component.literal("Carte inconnue : " + map));
            return 0;
        }
        BrMaps.MapData d = BrMaps.getOrCreate(map);
        if (d.coopSpawns == null) {
            d.coopSpawns = new java.util.ArrayList<>();
        }
        switch (action) {
            case "add", "remove" -> {
                net.minecraft.server.level.ServerPlayer p;
                try {
                    p = c.getSource().getPlayerOrException();
                } catch (Exception e) {
                    c.getSource().sendFailure(Component.literal("A faire en jeu, a l'endroit du spawn."));
                    return 0;
                }
                net.minecraft.core.BlockPos b = p.blockPosition();
                String dim = p.level().dimension().location().toString();
                if (action.equals("add")) {
                    d.coopSpawns.add(new BrMaps.ChestPos(dim, b.getX(), b.getY(), b.getZ()));
                    BrMaps.save();
                    int n = d.coopSpawns.size();
                    c.getSource().sendSuccess(() -> Component.literal("Spawn de monstres Survie ajoute sur " + map + " (" + n + " au total)."), true);
                } else {
                    BrMaps.ChestPos best = null;
                    double bd = 8 * 8;
                    for (BrMaps.ChestPos cp : d.coopSpawns) {
                        double dist = b.distSqr(new net.minecraft.core.BlockPos(cp.x, cp.y, cp.z));
                        if (cp.dim.equals(dim) && dist <= bd) {
                            bd = dist;
                            best = cp;
                        }
                    }
                    if (best == null) {
                        c.getSource().sendFailure(Component.literal("Aucun spawn Survie a moins de 8 blocs."));
                        return 0;
                    }
                    d.coopSpawns.remove(best);
                    BrMaps.save();
                    c.getSource().sendSuccess(() -> Component.literal("Spawn Survie retire (" + d.coopSpawns.size() + " restants)."), true);
                }
            }
            case "clear" -> {
                d.coopSpawns.clear();
                BrMaps.save();
                c.getSource().sendSuccess(() -> Component.literal("Spawns Survie de " + map + " effaces : les monstres reprennent les spawns de la carte."), true);
            }
            default -> {
                StringBuilder sb = new StringBuilder(map + " : " + d.coopSpawns.size() + " spawn(s) de monstres Survie");
                for (BrMaps.ChestPos cp : d.coopSpawns) {
                    sb.append("\n  ").append(cp);
                }
                if (d.coopSpawns.isEmpty()) {
                    sb.append(" (les monstres utilisent les spawns solo de la carte)");
                }
                c.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
            }
        }
        return 1;
    }
}
