package fr.fallenlegion;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CClan;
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
 * Tout passe par le menu CLAN (menu Echap ou /clan) ; /cc <message> reste un raccourci de chat de clan.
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
        /** Objectifs de la semaine (voir ClanWeekly) : semaine en cours, progression, contribution, objectifs atteints. */
        public String week = "";
        public Map<String, Integer> weekly = new HashMap<>();
        public Map<String, Integer> contrib = new HashMap<>();
        public List<String> done = new ArrayList<>();
    }

    public static class Data {
        /** TAG (majuscules) -> clan. */
        public Map<String, Clan> clans = new LinkedHashMap<>();
        /** uuid -> nom connu (pour les membres hors ligne). */
        public Map<String, String> names = new HashMap<>();
        /** uuid -> recompenses d'objectifs de clan pas encore remises (joueur hors ligne). */
        public Map<String, List<String>> owed = new HashMap<>();
    }

    private static Data data;
    private static boolean dirty;
    /** invite (uuid) -> invitations en attente (plusieurs clans possibles). */
    private static final Map<UUID, List<Invite>> INVITES = new HashMap<>();

    static synchronized Data data() {
        if (data == null) {
            data = Json.load("clans-data.json", Data.class, Data::new);
            if (data.clans == null) {
                data.clans = new LinkedHashMap<>();
            }
            if (data.names == null) {
                data.names = new HashMap<>();
            }
            if (data.owed == null) {
                data.owed = new HashMap<>();
            }
        }
        return data;
    }

    static synchronized void markDirty() {
        dirty = true;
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
        ClanWeekly.onProgress(p, type, amount);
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

    // ------------------------------------------------------------------ menu

    /** /clan ouvre le menu ; /cc reste un raccourci de chat de clan. Tout le reste passe par le menu. */
    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("clan").executes(c -> {
            send(c.getSource().getPlayerOrException(), "", true, true);
            return 1;
        }));
        d.register(Commands.literal("cc")
                .then(Commands.argument("message", StringArgumentType.greedyString()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    String err = chat(p, StringArgumentType.getString(c, "message"));
                    if (err != null) {
                        fail(p, err);
                    }
                    return 1;
                })));
    }

    /** Action recue du menu. Chaque action renvoie l'etat a jour avec un message. */
    public static void handle(ServerPlayer p, String action, String a, String b) {
        String err;
        String okMsg = "";
        switch (action) {
            case "open" -> {
                send(p, "", true, false);
                return;
            }
            case "create" -> {
                err = create(p, a, b);
                okMsg = "Clan créé. Invite tes amis depuis l'onglet GESTION.";
            }
            case "invite" -> {
                err = invite(p, a);
                okMsg = "Invitation envoyée à " + a + " (5 min).";
            }
            case "accept" -> {
                err = join(p, a);
                okMsg = "Bienvenue dans [" + a.toUpperCase(Locale.ROOT) + "].";
            }
            case "decline" -> {
                synchronized (Clans.class) {
                    List<Invite> l = INVITES.get(p.getUUID());
                    if (l != null) {
                        l.removeIf(i -> i.tag.equalsIgnoreCase(a));
                    }
                }
                err = null;
                okMsg = "Invitation refusée.";
            }
            case "leave" -> {
                err = leave(p);
                okMsg = "Tu as quitté le clan.";
            }
            case "kick" -> {
                err = kick(p, a);
                okMsg = a + " a été exclu.";
            }
            case "lead" -> {
                err = promote(p, a);
                okMsg = a + " est le nouveau chef.";
            }
            case "disband" -> {
                err = disband(p);
                okMsg = "Clan dissous.";
            }
            case "chat" -> {
                err = chat(p, b);
                okMsg = "";
            }
            default -> {
                return;
            }
        }
        send(p, err != null ? err : okMsg, err == null, false);
    }

    private record Invite(String tag, String from, long expires) {
    }

    /** Etat du menu pour ce joueur. */
    public static void send(ServerPlayer p, String message, boolean ok, boolean open) {
        S2CClan s = new S2CClan();
        s.open = open;
        s.message = message == null ? "" : message;
        s.ok = ok;
        s.max = MAX_MEMBERS;
        MinecraftServer server = p.getServer();
        synchronized (Clans.class) {
            Clan c = of(p.getUUID());
            List<Clan> rk = ranking();
            if (c != null) {
                s.tag = c.tag;
                s.name = c.name;
                s.leader = c.leader.equals(p.getUUID().toString());
                s.rank = rk.indexOf(c) + 1;
                s.wins = c.wins;
                s.kills = c.kills;
                ClanWeekly.ensureWeek(c);
                for (String m : c.members) {
                    boolean online = server != null && server.getPlayerList().getPlayer(UUID.fromString(m)) != null;
                    s.members.add(new S2CClan.Member(name(m), online, m.equals(c.leader), c.contrib.getOrDefault(m, 0)));
                }
                ClanWeekly.fill(s, c);
            } else {
                List<Invite> l = INVITES.get(p.getUUID());
                if (l != null) {
                    l.removeIf(i -> i.expires < System.currentTimeMillis() || !data().clans.containsKey(i.tag));
                    for (Invite i : l) {
                        Clan ic = data().clans.get(i.tag);
                        s.invites.add(new S2CClan.Invite(i.tag, ic.name, i.from));
                    }
                }
            }
            for (int i = 0; i < Math.min(10, rk.size()); i++) {
                Clan t = rk.get(i);
                s.top.add(new S2CClan.Top(t.tag, t.name, t.members.size(), t.wins, t.kills));
            }
            if (s.leader && server != null) {
                for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                    if (o != p && of(o.getUUID()) == null && s.free.size() < 100) {
                        s.free.add(o.getGameProfile().getName());
                    }
                }
            }
        }
        FlNetwork.sendTo(p, s);
    }

    /** Rafraichit le menu des autres joueurs concernes (s'ils l'ont ouvert ; sinon le client ignore). */
    private static void refreshMenus(MinecraftServer server, Iterable<String> uuids) {
        for (String m : uuids) {
            ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(m));
            if (o != null) {
                send(o, "", true, false);
            }
        }
    }

    private static MutableComponent pre() {
        return Component.literal("[CLAN] ").withStyle(s -> s.withColor(COLOR).withBold(true));
    }

    private static void fail(ServerPlayer p, String msg) {
        p.sendSystemMessage(pre().append(Component.literal(msg).withStyle(ChatFormatting.RED)));
    }

    private static void toMembers(MinecraftServer server, Clan c, Component msg) {
        for (String m : c.members) {
            ServerPlayer o = server.getPlayerList().getPlayer(UUID.fromString(m));
            if (o != null) {
                o.sendSystemMessage(msg);
            }
        }
    }

    private static Component note(String msg) {
        return pre().append(Component.literal(msg).withStyle(ChatFormatting.WHITE));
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

    private static boolean isLeader(Clan c, ServerPlayer p) {
        return c != null && c.leader.equals(p.getUUID().toString());
    }

    private static String create(ServerPlayer p, String tagIn, String nomIn) {
        String tag = tagIn.trim().toUpperCase(Locale.ROOT);
        String nom = nomIn.trim();
        if (!tag.matches("[A-Z0-9]{2,4}")) {
            return "Le tag fait 2 à 4 lettres ou chiffres (ex. FLG).";
        }
        if (nom.isEmpty() || nom.length() > 24) {
            return "Le nom fait 1 à 24 caractères.";
        }
        synchronized (Clans.class) {
            if (of(p.getUUID()) != null) {
                return "Tu es déjà dans un clan.";
            }
            if (data().clans.containsKey(tag)) {
                return "Le tag " + tag + " est déjà pris.";
            }
            Clan c = new Clan();
            c.tag = tag;
            c.name = nom;
            c.leader = p.getUUID().toString();
            c.members.add(c.leader);
            c.created = System.currentTimeMillis();
            data().clans.put(tag, c);
            data().names.put(c.leader, p.getGameProfile().getName());
            INVITES.remove(p.getUUID());
            dirty = true;
        }
        p.refreshTabListName();
        return null;
    }

    private static String invite(ServerPlayer p, String who) {
        ServerPlayer t = p.getServer().getPlayerList().getPlayerByName(who.trim());
        Clan c = of(p.getUUID());
        if (!isLeader(c, p)) {
            return "Seul le chef du clan peut inviter.";
        }
        if (t == null) {
            return who + " n'est pas connecté.";
        }
        if (t == p) {
            return "Tu ne peux pas t'inviter toi-même.";
        }
        if (c.members.size() >= MAX_MEMBERS) {
            return "Clan complet (" + MAX_MEMBERS + " membres).";
        }
        if (of(t.getUUID()) != null) {
            return t.getGameProfile().getName() + " est déjà dans un clan.";
        }
        synchronized (Clans.class) {
            List<Invite> l = INVITES.computeIfAbsent(t.getUUID(), k -> new ArrayList<>());
            l.removeIf(i -> i.tag.equals(c.tag));
            l.add(new Invite(c.tag, p.getGameProfile().getName(), System.currentTimeMillis() + INVITE_MS));
        }
        t.sendSystemMessage(note(p.getGameProfile().getName() + " t'invite dans [" + c.tag + "] " + c.name + ". ")
                .copy().append(Component.literal("[Ouvrir le menu]").withStyle(s -> s.withColor(COLOR).withUnderlined(true)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/clan")))));
        send(t, "", true, false);
        return null;
    }

    private static String join(ServerPlayer p, String tagIn) {
        String tag = tagIn.trim().toUpperCase(Locale.ROOT);
        Clan c;
        synchronized (Clans.class) {
            List<Invite> l = INVITES.get(p.getUUID());
            Invite inv = l == null ? null : l.stream().filter(i -> i.tag.equals(tag)).findFirst().orElse(null);
            if (inv == null || inv.expires < System.currentTimeMillis()) {
                return "Pas d'invitation valide pour [" + tag + "].";
            }
            if (of(p.getUUID()) != null) {
                return "Tu es déjà dans un clan.";
            }
            c = data().clans.get(tag);
            if (c == null) {
                return "Ce clan n'existe plus.";
            }
            if (c.members.size() >= MAX_MEMBERS) {
                return "Clan complet (" + MAX_MEMBERS + " membres).";
            }
            INVITES.remove(p.getUUID());
            c.members.add(p.getUUID().toString());
            data().names.put(p.getUUID().toString(), p.getGameProfile().getName());
            dirty = true;
        }
        p.refreshTabListName();
        toMembers(p.getServer(), c, note(p.getGameProfile().getName() + " rejoint le clan."));
        refreshMenus(p.getServer(), c.members);
        return null;
    }

    private static String leave(ServerPlayer p) {
        Clan c;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (c == null) {
                return "Tu n'es dans aucun clan.";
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
        if (!c.members.isEmpty()) {
            toMembers(p.getServer(), c, note(p.getGameProfile().getName() + " a quitté le clan. Chef : " + name(c.leader) + "."));
            refreshMenus(p.getServer(), c.members);
        }
        return null;
    }

    private static String kick(ServerPlayer p, String who) {
        Clan c;
        String target = null;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (!isLeader(c, p)) {
                return "Seul le chef peut exclure.";
            }
            for (String m : c.members) {
                if (name(m).equalsIgnoreCase(who)) {
                    target = m;
                }
            }
            if (target == null || target.equals(c.leader)) {
                return who + " n'est pas un membre que tu peux exclure.";
            }
            c.members.remove(target);
            dirty = true;
        }
        refreshTab(p.getServer(), target);
        ServerPlayer t = p.getServer().getPlayerList().getPlayer(UUID.fromString(target));
        if (t != null) {
            t.sendSystemMessage(pre().append(Component.literal("Tu as été exclu de [" + c.tag + "].").withStyle(ChatFormatting.RED)));
            send(t, "", true, false);
        }
        toMembers(p.getServer(), c, note(name(target) + " a été exclu du clan."));
        refreshMenus(p.getServer(), c.members);
        return null;
    }

    private static String promote(ServerPlayer p, String who) {
        Clan c;
        String target = null;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (!isLeader(c, p)) {
                return "Seul le chef peut passer la main.";
            }
            for (String m : c.members) {
                if (name(m).equalsIgnoreCase(who)) {
                    target = m;
                }
            }
            if (target == null || target.equals(c.leader)) {
                return who + " n'est pas dans ton clan.";
            }
            c.leader = target;
            dirty = true;
        }
        toMembers(p.getServer(), c, note(name(target) + " est le nouveau chef."));
        refreshMenus(p.getServer(), c.members);
        return null;
    }

    private static String disband(ServerPlayer p) {
        Clan c;
        synchronized (Clans.class) {
            c = of(p.getUUID());
            if (!isLeader(c, p)) {
                return "Seul le chef peut dissoudre le clan.";
            }
            data().clans.remove(c.tag);
            dirty = true;
        }
        toMembers(p.getServer(), c, pre().append(Component.literal("Le clan [" + c.tag + "] est dissous.").withStyle(ChatFormatting.RED)));
        for (String m : c.members) {
            refreshTab(p.getServer(), m);
        }
        refreshMenus(p.getServer(), c.members);
        return null;
    }

    private static synchronized List<Clan> ranking() {
        List<Clan> l = new ArrayList<>(data().clans.values());
        l.sort((a, b) -> a.wins != b.wins ? Integer.compare(b.wins, a.wins) : Integer.compare(b.kills, a.kills));
        return l;
    }

    private static String chat(ServerPlayer p, String msg) {
        Clan c = of(p.getUUID());
        if (c == null) {
            return "Tu n'es dans aucun clan.";
        }
        msg = msg == null ? "" : msg.trim();
        if (msg.isEmpty()) {
            return "Message vide.";
        }
        if (msg.length() > 200) {
            msg = msg.substring(0, 200);
        }
        toMembers(p.getServer(), c, Component.literal("[" + c.tag + "] ").withStyle(s -> s.withColor(COLOR))
                .append(Component.literal(p.getGameProfile().getName() + " : ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(msg).withStyle(ChatFormatting.WHITE)));
        return null;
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
        if (e.getEntity() instanceof ServerPlayer sp) {
            ClanWeekly.payOwed(sp);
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
