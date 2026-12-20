package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.game.Team;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Groupes de joueurs (4 max) pour jouer ensemble ce soir : quand le chef entre dans une partie, les membres
 * libres le suivent, dans son equipe en TDM. /groupe inviter | accepter | refuser | quitter | exclure | chef |
 * rejoindre, /gc pour le chat de groupe. En memoire seulement : le groupe disparait au redemarrage.
 */
public final class Groups {
    private Groups() {
    }

    public static final int MAX = 4;
    private static final long INVITE_MS = 60_000;

    static final class Group {
        UUID leader;
        final Set<UUID> members = new LinkedHashSet<>();
    }

    private record Invite(UUID leader, long at) {
    }

    private static final Map<UUID, Group> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, Invite> INVITES = new HashMap<>();
    /** Equipe imposee au prochain joueur ajoute a une partie (membre qui suit son chef). Lu par GameSessionMixin. */
    public static Team forcedTeam;
    private static boolean pulling;

    // ------------------------------------------------------------------ outils

    private static MinecraftServer server() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    private static ServerPlayer online(UUID id) {
        MinecraftServer s = server();
        return s == null ? null : s.getPlayerList().getPlayer(id);
    }

    private static String name(UUID id) {
        ServerPlayer p = online(id);
        return p != null ? p.getGameProfile().getName() : "?";
    }

    private static void tell(Group g, Component body) {
        for (UUID id : g.members) {
            ServerPlayer p = online(id);
            if (p != null) {
                Chat.send(p, Chat.Tag.GROUPE, body);
            }
        }
    }

    private static MutableComponent button(String label, String cmd, ChatFormatting color, String hover) {
        return Component.literal(label).withStyle(st -> st.withColor(color).withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
    }

    /** Membres du groupe du joueur (lui compris), ou liste vide. */
    public static List<UUID> membersOf(UUID id) {
        Group g = BY_PLAYER.get(id);
        return g == null ? List.of() : new ArrayList<>(g.members);
    }

    public static boolean isLeader(UUID id) {
        Group g = BY_PLAYER.get(id);
        return g != null && id.equals(g.leader);
    }

    public static boolean sameGroup(UUID a, UUID b) {
        Group g = BY_PLAYER.get(a);
        return g != null && g.members.contains(b);
    }

    // ------------------------------------------------------------------ commandes

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("groupe")
                .executes(c -> list(c.getSource().getPlayerOrException()))
                .then(Commands.literal("inviter").then(Commands.argument("joueur", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                        .executes(c -> invite(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "joueur")))))
                .then(Commands.literal("accepter").executes(c -> accept(c.getSource().getPlayerOrException())))
                .then(Commands.literal("refuser").executes(c -> refuse(c.getSource().getPlayerOrException())))
                .then(Commands.literal("quitter").executes(c -> leave(c.getSource().getPlayerOrException(), true)))
                .then(Commands.literal("rejoindre").executes(c -> joinLeader(c.getSource().getPlayerOrException())))
                .then(Commands.literal("exclure").then(Commands.argument("joueur", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(memberNames(c.getSource()), b))
                        .executes(c -> kick(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "joueur")))))
                .then(Commands.literal("chef").then(Commands.argument("joueur", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(memberNames(c.getSource()), b))
                        .executes(c -> promote(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "joueur"))))));
        d.register(Commands.literal("gc").then(Commands.argument("message", StringArgumentType.greedyString())
                .executes(c -> chat(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "message")))));
    }

    private static List<String> memberNames(CommandSourceStack src) {
        List<String> out = new ArrayList<>();
        if (src.getEntity() instanceof ServerPlayer p) {
            for (UUID id : membersOf(p.getUUID())) {
                if (!id.equals(p.getUUID())) {
                    out.add(name(id));
                }
            }
        }
        return out;
    }

    private static int list(ServerPlayer p) {
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null) {
            Chat.send(p, Chat.Tag.GROUPE, Chat.text("Tu n'es dans aucun groupe. ").append(Chat.muted("/groupe inviter <joueur> pour en créer un (" + MAX + " max).")));
            return 1;
        }
        MutableComponent msg = Chat.text("Groupe (" + g.members.size() + "/" + MAX + ") : ");
        boolean first = true;
        for (UUID id : g.members) {
            if (!first) {
                msg.append(Chat.muted(", "));
            }
            first = false;
            ServerPlayer m = online(id);
            String where = "";
            if (m != null) {
                GameSession s = GameManager.getInstance().getSessionForPlayer(id);
                where = s == null ? " (lobby)" : " (" + s.getMapDefinition().getName() + ")";
            }
            msg.append(Component.literal((id.equals(g.leader) ? "★ " : "") + name(id)).withStyle(id.equals(g.leader) ? ChatFormatting.GOLD : ChatFormatting.WHITE))
                    .append(Chat.muted(where));
        }
        Chat.send(p, Chat.Tag.GROUPE, msg);
        return 1;
    }

    private static int invite(ServerPlayer p, String who) {
        ServerPlayer t = p.getServer().getPlayerList().getPlayerByName(who);
        if (t == null || t == p) {
            Chat.error(p, t == p ? "Tu ne peux pas t'inviter toi-même." : who + " n'est pas connecté.");
            return 0;
        }
        Group g = BY_PLAYER.get(p.getUUID());
        if (g != null && !g.leader.equals(p.getUUID())) {
            Chat.error(p, "Seul le chef du groupe (" + name(g.leader) + ") peut inviter.");
            return 0;
        }
        if (g != null && g.members.size() >= MAX) {
            Chat.error(p, "Groupe complet (" + MAX + " max).");
            return 0;
        }
        if (BY_PLAYER.containsKey(t.getUUID())) {
            Chat.error(p, t.getGameProfile().getName() + " est déjà dans un groupe.");
            return 0;
        }
        INVITES.put(t.getUUID(), new Invite(p.getUUID(), System.currentTimeMillis()));
        Chat.send(t, Chat.Tag.GROUPE, Chat.text(p.getGameProfile().getName() + " t'invite dans son groupe. ")
                .append(button("[ACCEPTER]", "/groupe accepter", ChatFormatting.GREEN, "Rejoindre le groupe"))
                .append(Component.literal(" "))
                .append(button("[REFUSER]", "/groupe refuser", ChatFormatting.RED, "Refuser l'invitation")));
        Chat.send(p, Chat.Tag.GROUPE, "Invitation envoyée à " + t.getGameProfile().getName() + " (1 min).");
        return 1;
    }

    private static int accept(ServerPlayer p) {
        Invite inv = INVITES.remove(p.getUUID());
        if (inv == null || System.currentTimeMillis() - inv.at() > INVITE_MS) {
            Chat.error(p, "Aucune invitation en attente.");
            return 0;
        }
        if (BY_PLAYER.containsKey(p.getUUID())) {
            Chat.error(p, "Quitte d'abord ton groupe (/groupe quitter).");
            return 0;
        }
        ServerPlayer leader = online(inv.leader());
        if (leader == null) {
            Chat.error(p, "Le joueur qui t'a invité n'est plus connecté.");
            return 0;
        }
        Group g = BY_PLAYER.get(inv.leader());
        if (g == null) {
            g = new Group();
            g.leader = inv.leader();
            g.members.add(inv.leader());
            BY_PLAYER.put(inv.leader(), g);
        } else if (!g.leader.equals(inv.leader())) {
            Chat.error(p, "Ce joueur n'est plus chef de son groupe.");
            return 0;
        }
        if (g.members.size() >= MAX) {
            Chat.error(p, "Groupe complet.");
            return 0;
        }
        g.members.add(p.getUUID());
        BY_PLAYER.put(p.getUUID(), g);
        tell(g, Chat.text(p.getGameProfile().getName() + " rejoint le groupe (" + g.members.size() + "/" + MAX + "). ")
                .append(Chat.muted("Le chef emmène le groupe dans ses parties. /gc pour parler au groupe.")));
        // Le chef est deja en partie : proposition de le rejoindre.
        GameSession s = GameManager.getInstance().getSessionForPlayer(g.leader);
        if (s != null && GameManager.getInstance().getSessionForPlayer(p.getUUID()) == null) {
            joinLeader(p);
        }
        return 1;
    }

    private static int refuse(ServerPlayer p) {
        Invite inv = INVITES.remove(p.getUUID());
        if (inv == null) {
            Chat.error(p, "Aucune invitation en attente.");
            return 0;
        }
        ServerPlayer l = online(inv.leader());
        if (l != null) {
            Chat.send(l, Chat.Tag.GROUPE, p.getGameProfile().getName() + " a refusé l'invitation.");
        }
        Chat.send(p, Chat.Tag.GROUPE, "Invitation refusée.");
        return 1;
    }

    private static int leave(ServerPlayer p, boolean say) {
        return remove(p.getUUID(), say ? p.getGameProfile().getName() + " quitte le groupe." : null) ? 1 : 0;
    }

    /** Retire un joueur ; le chef qui part passe la main ; un groupe d'une personne est dissous. */
    private static boolean remove(UUID id, String why) {
        Group g = BY_PLAYER.remove(id);
        if (g == null) {
            ServerPlayer p = online(id);
            if (p != null && why != null) {
                Chat.error(p, "Tu n'es dans aucun groupe.");
            }
            return false;
        }
        g.members.remove(id);
        ServerPlayer gone = online(id);
        if (gone != null && why != null) {
            Chat.send(gone, Chat.Tag.GROUPE, "Tu as quitté le groupe.");
        }
        if (g.members.size() <= 1) {
            for (UUID rest : g.members) {
                BY_PLAYER.remove(rest);
                ServerPlayer r = online(rest);
                if (r != null) {
                    Chat.send(r, Chat.Tag.GROUPE, "Groupe dissous (plus personne avec toi).");
                }
            }
            g.members.clear();
            return true;
        }
        if (g.leader.equals(id)) {
            g.leader = g.members.iterator().next();
        }
        tell(g, Chat.text((why == null ? name(id) + " s'est déconnecté." : why) + " Chef : " + name(g.leader) + "."));
        return true;
    }

    private static int kick(ServerPlayer p, String who) {
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null || !g.leader.equals(p.getUUID())) {
            Chat.error(p, "Seul le chef peut exclure.");
            return 0;
        }
        for (UUID id : new ArrayList<>(g.members)) {
            if (!id.equals(p.getUUID()) && name(id).equalsIgnoreCase(who)) {
                ServerPlayer t = online(id);
                remove(id, who + " a été exclu du groupe.");
                if (t != null) {
                    Chat.send(t, Chat.Tag.GROUPE, "Tu as été exclu du groupe.");
                }
                return 1;
            }
        }
        Chat.error(p, who + " n'est pas dans ton groupe.");
        return 0;
    }

    private static int promote(ServerPlayer p, String who) {
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null || !g.leader.equals(p.getUUID())) {
            Chat.error(p, "Seul le chef peut passer la main.");
            return 0;
        }
        for (UUID id : g.members) {
            if (!id.equals(p.getUUID()) && name(id).equalsIgnoreCase(who)) {
                g.leader = id;
                tell(g, Chat.text(name(id) + " est le nouveau chef du groupe."));
                return 1;
            }
        }
        Chat.error(p, who + " n'est pas dans ton groupe.");
        return 0;
    }

    private static int chat(ServerPlayer p, String msg) {
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null) {
            Chat.error(p, "Tu n'es dans aucun groupe.");
            return 0;
        }
        Component line = Component.literal("[GROUPE] ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
                .append(Component.literal(p.getGameProfile().getName() + " : ").withStyle(ChatFormatting.AQUA))
                .append(Component.literal(msg).withStyle(ChatFormatting.WHITE));
        for (UUID id : g.members) {
            ServerPlayer m = online(id);
            if (m != null) {
                m.sendSystemMessage(line);
            }
        }
        return 1;
    }

    // ------------------------------------------------------------------ suivre le chef

    /** Un membre rejoint la partie du chef (quitte la sienne si besoin). */
    private static int joinLeader(ServerPlayer p) {
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null || g.leader.equals(p.getUUID())) {
            Chat.error(p, g == null ? "Tu n'es dans aucun groupe." : "Tu es le chef.");
            return 0;
        }
        GameManager gm = GameManager.getInstance();
        GameSession s = gm.getSessionForPlayer(g.leader);
        if (s == null) {
            Chat.error(p, name(g.leader) + " n'est pas en partie.");
            return 0;
        }
        if (s == gm.getSessionForPlayer(p.getUUID())) {
            Chat.send(p, Chat.Tag.GROUPE, "Tu es déjà dans la partie du chef.");
            return 1;
        }
        if (RankedManager.isRanked(s)) {
            Chat.error(p, "Le chef est en partie classée : rejoins-la avec /ranked.");
            return 0;
        }
        if (gm.isPlayerInGame(p.getUUID())) {
            gm.leaveGame(p);
        }
        return follow(p, s, g.leader) ? 1 : 0;
    }

    private static boolean follow(ServerPlayer member, GameSession s, UUID leader) {
        GameManager gm = GameManager.getInstance();
        Team team = s.isFFA() ? null : s.getPlayerTeam(leader);
        GameManager.JoinResult r;
        pulling = true;
        forcedTeam = team;
        try {
            r = gm.joinGame(member, s.getMapDefinition().getName());
        } finally {
            forcedTeam = null;
            pulling = false;
        }
        if (r == GameManager.JoinResult.SUCCESS) {
            Chat.send(member, Chat.Tag.GROUPE, "Tu suis " + name(leader) + " sur " + s.getMapDefinition().getName() + ".");
            return true;
        }
        Chat.error(member, "Impossible de suivre " + name(leader) + " (" + switch (r) {
            case FULL -> "partie pleine";
            case MATCH_ENDING -> "partie en fin ou fermée";
            default -> r.name();
        } + ").");
        return false;
    }

    /** GameManager.joinGame a reussi : si c'est un chef, ses membres libres le suivent. */
    public static void onJoined(ServerPlayer p, String map) {
        if (pulling) {
            return;
        }
        Group g = BY_PLAYER.get(p.getUUID());
        if (g == null || !g.leader.equals(p.getUUID())) {
            return;
        }
        GameManager gm = GameManager.getInstance();
        GameSession s = gm.getSessionForPlayer(p.getUUID());
        if (s == null || RankedManager.isRanked(s) || s.getState() == MatchState.ENDED) {
            return;
        }
        for (UUID id : new ArrayList<>(g.members)) {
            if (id.equals(p.getUUID())) {
                continue;
            }
            ServerPlayer m = online(id);
            if (m == null) {
                continue;
            }
            if (gm.isPlayerInGame(id)) {
                if (gm.getSessionForPlayer(id) != s) {
                    Chat.send(m, Chat.Tag.GROUPE, Chat.text(p.getGameProfile().getName() + " est parti sur " + map + ". ")
                            .append(button("[LE SUIVRE]", "/groupe rejoindre", ChatFormatting.GREEN, "Quitter ta partie et rejoindre le chef")));
                }
                continue;
            }
            follow(m, s, p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        INVITES.remove(e.getEntity().getUUID());
        if (BY_PLAYER.containsKey(e.getEntity().getUUID())) {
            remove(e.getEntity().getUUID(), null);
        }
    }
}
