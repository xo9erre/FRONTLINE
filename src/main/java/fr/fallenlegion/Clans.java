package fr.fallenlegion;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Clans : tag de 2 a 4 caracteres (affiche dans le Tab), 8 membres, creation gratuite, invitation par le chef.
 * Classement des clans sur les victoires (puis les kills) de leurs membres depuis leur arrivee.
 * Commandes : /clan creer|inviter|rejoindre|quitter|exclure|chef|dissoudre|info|top|chat, /cc <message>.
 * Donnees : config/fallenlegion/clans-data.json.
 */
public final class Clans {
    private Clans() {
    }

    public static final int MAX_MEMBERS = 8;
    private static final long INVITE_MS = 5 * 60_000L;
    private static final int COLOR = 0x8FD14F;

    public static class Clan {
        public String tag;
        public String name;
        public String leader;
        public List<String> members = new ArrayList<>();
        public int wins;
        public int kills;
        public long created;
    }

    public static class Data {
        /** TAG (majuscules) -> clan. */
        public Map<String, Clan> clans = new LinkedHashMap<>();
        /** uuid -> nom connu (pour les membres hors ligne). */
        public Map<String, String> names = new HashMap<>();
    }

    private static Data data;
    private static boolean dirty;
    /** invite (uuid) -> {tag, expiration}. */
    private static final Map<UUID, Map.Entry<String, Long>> INVITES = new HashMap<>();

    private static synchronized Data data() {
        if (data == null) {
            data = Json.load("clans-data.json", Data.class, Data::new);
            if (data.clans == null) {
                data.clans = new LinkedHashMap<>();
            }
            if (data.names == null) {
                data.names = new HashMap<>();
            }
        }
        return data;
    }

    public static synchronized Clan of(UUID id) {
        String k = id.toString();
        for (Clan c : data().clans.values()) {
            if (c.members.contains(k)) {
                return c;
            }
        }
        return null;
    }

    /** Tag du clan du joueur, ou null. */
    public static String tag(UUID id) {
        Clan c = of(id);
        return c == null ? null : c.tag;
    }

    // ------------------------------------------------------------------ stats

    /** Appele par Challenges.progress. */
    public static void onProgress(ServerPlayer p, Challenges.Type type, int amount) {
        if (type != Challenges.Type.WINS && type != Challenges.Type.KILLS) {
            return;
        }
        synchronized (Clans.class) {
            Clan c = of(p.getUUID());
            if (c == null) {
                return;
            }
            if (type == Challenges.Type.WINS) {
                c.wins += amount;
            } else {
                c.kills += amount;
            }
            dirty = true;
        }
    }

    // ------------------------------------------------------------------ commandes

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("clan")
                .executes(c -> info(c, null))
                .then(Commands.literal("creer")
                        .then(Commands.argument("tag", StringArgumentType.word())
                                .then(Commands.argument("nom", StringArgumentType.greedyString()).executes(Clans::create))))
                .then(Commands.literal("inviter")
                        .then(Commands.argument("joueur", EntityArgument.player()).executes(Clans::invite)))
                .then(Commands.literal("rejoindre")
                        .then(Commands.argument("tag", StringArgumentType.word()).executes(Clans::join)))
                .then(Commands.literal("quitter").executes(Clans::leave))
                .then(Commands.literal("exclure")
                        .then(Commands.argument("pseudo", StringArgumentType.word()).executes(Clans::kick)))
                .then(Commands.literal("chef")
                        .then(Commands.argument("joueur", EntityArgument.player()).executes(Clans::promote)))
                .then(Commands.literal("dissoudre").executes(Clans::disband))
                .then(Commands.literal("info")
                        .executes(c -> info(c, null))
                        .then(Commands.argument("tag", StringArgumentType.word()).executes(c -> info(c, StringArgumentType.getString(c, "tag")))))
                .then(Commands.literal("top").executes(Clans::top))
                .then(Commands.literal("chat")
                        .then(Commands.argument("message", StringArgumentType.greedyString()).executes(Clans::chat))));
        d.register(Commands.literal("cc")
                .then(Commands.argument("message", StringArgumentType.greedyString()).executes(Clans::chat)));
    }

    private static MutableComponent pre() {
        return Component.literal("[CLAN] ").withStyle(s -> s.withColor(COLOR).withBold(true));
    }

    private static void say(ServerPlayer p, String msg) {
        p.sendSystemMessage(pre().append(Component.literal(msg).withStyle(ChatFormatting.WHITE)));
    }

    private static int fail(ServerPlayer p, String msg) {
        p.sendSystemMessage(pre().append(Component.literal(msg).withStyle(ChatFormatting.RED)));
        return 0;
    }

    private static void toMembers(MinecraftServer server, Clan c, Component msg) {
        for (String m : c.members) {
            ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(m));
            if (o != null) {
                o.sendSystemMessage(msg);
            }
        }
    }

    private static void refreshTab(MinecraftServer server, String uuid) {
        ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(uuid));
        if (o != null) {
            o.refreshTabListName();
        }
    }

    private static String name(String uuid) {
        String n = data().names.get(uuid);
        return n == null ? uuid.substring(0, 8) : n;
    }

    private static int create(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String tag = StringArgumentType.getString(ctx, "tag").toUpperCase(Locale.ROOT);
        String nom = StringArgumentType.getString(ctx, "nom").trim();
        if (!tag.matches("[A-Z0-9]{2,4}")) {
            return fail(p, "Le tag fait 2 à 4 lettres ou chiffres (ex. FLG).");
        }
        if (nom.isEmpty() || nom.length() > 24) {
            return fail(p, "Le nom fait 1 à 24 caractères.");
        }
        synchronized (Clans.class) {
            if (of(p.getUUID()) != null) {
                return fail(p, "Tu es déjà dans un clan : /clan quitter d'abord.");
            }
            if (data().clans.containsKey(tag)) {
                return fail(p, "Le tag " + tag + " est déjà pris.");
            }
            Clan c = new Clan();
            c.tag = tag;
            c.name = nom;
            c.leader = p.getUUID().toString();
            c.members.add(c.leader);
            c.created = System.currentTimeMillis();
            data().clans.put(tag, c);
            data().names.put(c.leader, p.getGameProfile().getName());
            dirty = true;
        }
        p.refreshTabListName();
        say(p, "Clan [" + tag + "] " + nom + " créé. Invite tes amis : /clan inviter <joueur>.");
        return 1;
    }

    private static int invite(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        ServerPlayer t = EntityArgument.getPlayer(ctx, "joueur");
        Clan c = of(p.getUUID());
        if (c == null || !c.leader.equals(p.getUUID().toString())) {
            return fail(p, "Seul le chef d'un clan peut inviter.");
        }
        if (c.members.size() >= MAX_MEMBERS) {
            return fail(p, "Clan complet (" + MAX_MEMBERS + " membres).");
        }
        if (of(t.getUUID()) != null) {
            return fail(p, t.getGameProfile().getName() + " est déjà dans un clan.");
        }
        synchronized (Clans.class) {
            INVITES.put(t.getUUID(), Map.entry(c.tag, System.currentTimeMillis() + INVITE_MS));
        }
        say(p, "Invitation envoyée à " + t.getGameProfile().getName() + " (5 min).");
        t.sendSystemMessage(pre().append(Component.literal(p.getGameProfile().getName() + " t'invite dans [" + c.tag + "] " + c.name + ". ")
                .withStyle(ChatFormatting.WHITE)).append(Component.literal("[Rejoindre]").withStyle(s -> s.withColor(COLOR).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/clan rejoindre " + c.tag)))));
        return 1;
    }

    private static int join(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String tag = StringArgumentType.getString(ctx, "tag").toUpperCase(Locale.ROOT);
        Clan c;
        synchronized (Clans.class) {
            Map.Entry<String, Long> inv = INVITES.get(p.getUUID());
            if (inv == null || !inv.getKey().equals(tag) || inv.getValue() < System.currentTimeMillis()) {
                return fail(p, "Pas d'invitation valide pour [" + tag + "].");
            }
            if (of(p.getUUID()) != null) {
                return fail(p, "Tu es déjà dans un clan.");
            }
            c = data().clans.get(tag);
            if (c == null) {
                return fail(p, "Ce clan n'existe plus.");
            }
            if (c.members.size() >= MAX_MEMBERS) {
                return fail(p, "Clan complet (" + MAX_MEMBERS + " membres).");
            }
            INVITES.remove(p.getUUID());
            c.members.add(p.getUUID().toString());
            data().names.put(p.getUUID().toString(), p.getGameProfile().getName());
            dirty = true;
        }
        p.refreshTabListName();
        toMembers(p.getServer(), c, pre().append(Component.literal(p.getGameProfile().getName() + " rejoint le clan.").withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Clan c;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (c == null) {
                return fail(p, "Tu n'es dans aucun clan.");
            }
            String me = p.getUUID().toString();
            c.members.remove(me);
            if (c.members.isEmpty()) {
                data().clans.remove(c.tag);
            } else if (c.leader.equals(me)) {
                // Le plus ancien membre restant devient chef.
                c.leader = c.members.get(0);
            }
            dirty = true;
        }
        p.refreshTabListName();
        say(p, "Tu as quitté [" + c.tag + "].");
        if (!c.members.isEmpty()) {
            toMembers(p.getServer(), c, pre().append(Component.literal(p.getGameProfile().getName() + " a quitté le clan. Chef : " + name(c.leader) + ".")
                    .withStyle(ChatFormatting.WHITE)));
        }
        return 1;
    }

    private static int kick(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String who = StringArgumentType.getString(ctx, "pseudo");
        Clan c;
        String target = null;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (c == null || !c.leader.equals(p.getUUID().toString())) {
                return fail(p, "Seul le chef peut exclure.");
            }
            for (String m : c.members) {
                if (name(m).equalsIgnoreCase(who)) {
                    target = m;
                }
            }
            if (target == null || target.equals(c.leader)) {
                return fail(p, who + " n'est pas un membre que tu peux exclure.");
            }
            c.members.remove(target);
            dirty = true;
        }
        refreshTab(p.getServer(), target);
        ServerPlayer t = p.getServer().getPlayerList().getPlayer(UUID.fromString(target));
        if (t != null) {
            t.sendSystemMessage(pre().append(Component.literal("Tu as été exclu de [" + c.tag + "].").withStyle(ChatFormatting.RED)));
        }
        toMembers(p.getServer(), c, pre().append(Component.literal(name(target) + " a été exclu du clan.").withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    private static int promote(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        ServerPlayer t = EntityArgument.getPlayer(ctx, "joueur");
        Clan c;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (c == null || !c.leader.equals(p.getUUID().toString())) {
                return fail(p, "Seul le chef peut passer la main.");
            }
            if (!c.members.contains(t.getUUID().toString())) {
                return fail(p, t.getGameProfile().getName() + " n'est pas dans ton clan.");
            }
            c.leader = t.getUUID().toString();
            dirty = true;
        }
        toMembers(p.getServer(), c, pre().append(Component.literal(t.getGameProfile().getName() + " est le nouveau chef.").withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    private static int disband(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Clan c;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (c == null || !c.leader.equals(p.getUUID().toString())) {
                return fail(p, "Seul le chef peut dissoudre le clan.");
            }
            data().clans.remove(c.tag);
            dirty = true;
        }
        toMembers(p.getServer(), c, pre().append(Component.literal("Le clan [" + c.tag + "] est dissous.").withStyle(ChatFormatting.RED)));
        for (String m : c.members) {
            refreshTab(p.getServer(), m);
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx, String tagArg) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Clan c = tagArg == null ? of(p.getUUID()) : data().clans.get(tagArg.toUpperCase(Locale.ROOT));
        if (c == null) {
            say(p, tagArg == null ? "Tu n'es dans aucun clan. /clan creer <TAG> <nom> ou demande une invitation." : "Clan introuvable.");
            say(p, "Commandes : creer, inviter, rejoindre, quitter, exclure, chef, dissoudre, info, top, /cc <message>.");
            return 1;
        }
        int rank = ranking().indexOf(c) + 1;
        say(p, "[" + c.tag + "] " + c.name + "  ·  " + c.members.size() + "/" + MAX_MEMBERS + " membres  ·  #" + rank + " au classement");
        say(p, c.wins + " victoires, " + c.kills + " kills");
        List<String> names = new ArrayList<>();
        for (String m : c.members) {
            boolean online = p.getServer().getPlayerList().getPlayer(UUID.fromString(m)) != null;
            names.add((m.equals(c.leader) ? "★" : "") + name(m) + (online ? " (en ligne)" : ""));
        }
        say(p, "Membres : " + String.join(", ", names));
        return 1;
    }

    private static synchronized List<Clan> ranking() {
        List<Clan> l = new ArrayList<>(data().clans.values());
        l.sort((a, b) -> a.wins != b.wins ? Integer.compare(b.wins, a.wins) : Integer.compare(b.kills, a.kills));
        return l;
    }

    private static int top(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        List<Clan> l = ranking();
        if (l.isEmpty()) {
            say(p, "Aucun clan pour l'instant. Crée le premier : /clan creer <TAG> <nom>.");
            return 1;
        }
        say(p, "Classement des clans (victoires) :");
        for (int i = 0; i < Math.min(10, l.size()); i++) {
            Clan c = l.get(i);
            say(p, (i + 1) + ". [" + c.tag + "] " + c.name + " : " + c.wins + " victoires, " + c.kills + " kills");
        }
        return 1;
    }

    private static int chat(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Clan c = of(p.getUUID());
        if (c == null) {
            return fail(p, "Tu n'es dans aucun clan.");
        }
        String msg = StringArgumentType.getString(ctx, "message");
        toMembers(p.getServer(), c, Component.literal("[" + c.tag + "] ").withStyle(s -> s.withColor(COLOR))
                .append(Component.literal(p.getGameProfile().getName() + " : ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(msg).withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    // ------------------------------------------------------------------ cycle

    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) {
        synchronized (Clans.class) {
            String k = e.getEntity().getUUID().toString();
            if (of(e.getEntity().getUUID()) != null && !e.getEntity().getGameProfile().getName().equals(data().names.get(k))) {
                data().names.put(k, e.getEntity().getGameProfile().getName());
                dirty = true;
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % 600 != 0) {
            return;
        }
        save();
    }

    public static synchronized void save() {
        if (dirty && data != null) {
            Json.save("clans-data.json", data);
            dirty = false;
        }
    }
}
