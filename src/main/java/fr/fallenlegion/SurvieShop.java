package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.mojang.brigadier.CommandDispatcher;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCoopBonus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;

/**
 * Boutique de la Survie, payee avec l'argent de la Survie (garde d'une partie a l'autre).
 * <ul>
 * <li>Preparation avant la vague 1 : temps illimite, la partie part quand tous les joueurs sont prets,
 * ou quand le chef (createur de la partie, sinon chef de groupe, sinon premier joueur) la lance.</li>
 * <li>Toutes les {@link CoopBonuses#EVERY} vagues : meme menu avec les 3 cartes bonus en plus,
 * {@link CoopBonuses#CHOICE_TICKS} au plus, fini plus tot si tout le monde est pret.</li>
 * </ul>
 * Chaque article se prend au plus {@code max} fois par ouverture de la boutique.
 */
public final class SurvieShop {
    private SurvieShop() {
    }

    public static final int PREP = 1;
    public static final int WAVE = 2;

    /** Etat de la boutique d'une partie. */
    static final class State {
        int phase;
        int ticks;
        final java.util.Set<UUID> ready = new java.util.HashSet<>();
        final Map<UUID, Map<String, Integer>> bought = new HashMap<>();
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("boutique").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Ctx x = ctx(p);
            if (x == null || x.m.shop.phase == 0) {
                Chat.send(p, Chat.Tag.SURVIE, Chat.text("La boutique de la Survie n'est pas ouverte."));
                return 0;
            }
            sendTo(x.s, x.m, p, true, "", true);
            return 1;
        }));
    }

    private record Ctx(GameSession s, CoopManager.Match m) {
    }

    private static Ctx ctx(ServerPlayer p) {
        GameSession s = GameManager.getInstance().getSessionForPlayer(p.getUUID());
        CoopManager.Match m = CoopManager.match(s);
        return m == null ? null : new Ctx(s, m);
    }

    // ------------------------------------------------------------------ phases

    static boolean isOpen(CoopManager.Match m) {
        return m.shop.phase != 0;
    }

    static void openPrep(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        open(s, m, players, PREP, 0);
        CoopManager.say(s, Component.literal("PRÉPARATION : achète ton équipement, puis clique sur PRÊT. La vague 1 part quand tout le monde est prêt.")
                .withStyle(ChatFormatting.GREEN));
    }

    static void openWave(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        open(s, m, players, WAVE, CoopBonuses.CHOICE_TICKS);
    }

    private static void open(GameSession s, CoopManager.Match m, List<ServerPlayer> players, int phase, int ticks) {
        State st = m.shop;
        st.phase = phase;
        st.ticks = ticks;
        st.ready.clear();
        st.bought.clear();
        for (ServerPlayer p : players) {
            sendTo(s, m, p, true, "", true);
            p.sendSystemMessage(reopenButton());
        }
    }

    /** Joueur arrive pendant que la boutique est ouverte. */
    static void onLateJoin(GameSession s, CoopManager.Match m, ServerPlayer p) {
        if (isOpen(m)) {
            sendTo(s, m, p, true, "", true);
            p.sendSystemMessage(reopenButton());
        }
    }

    private static Component reopenButton() {
        return Chat.hl(Chat.Tag.SURVIE, "Boutique").append(Chat.text(" ouverte. Menu fermé par erreur : "))
                .append(Component.literal("[ROUVRIR]").withStyle(Style.EMPTY.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/boutique"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("/boutique")))));
    }

    /**
     * Chaque tick pendant que la boutique est ouverte (aucun monstre n'apparait).
     * Renvoie true quand la boutique se ferme : la vague suivante peut partir.
     */
    static boolean tick(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        State st = m.shop;
        st.ready.removeIf(id -> players.stream().noneMatch(p -> p.getUUID().equals(id)));
        boolean all = !players.isEmpty() && st.ready.size() >= players.size();
        boolean timeUp = st.phase == WAVE && --st.ticks <= 0;
        if (all || timeUp) {
            finish(s, m, players);
            return true;
        }
        if (m.ticks % 20 == 0) {
            String head = st.phase == PREP ? "Préparation" : "Boutique";
            String time = st.phase == PREP ? "" : " · " + Math.max(0, st.ticks / 20) + " s";
            for (ServerPlayer p : players) {
                Chat.bar(p, Chat.Tag.SURVIE, Chat.text(head + " · " + st.ready.size() + "/" + players.size() + " prêt(s)" + time
                        + (st.ready.contains(p.getUUID()) ? "" : " · /boutique")));
            }
        }
        return false;
    }

    private static void finish(GameSession s, CoopManager.Match m, List<ServerPlayer> players) {
        m.shop.phase = 0;
        m.shop.ready.clear();
        m.shop.bought.clear();
        for (ServerPlayer p : players) {
            close(p);
        }
    }

    static void close(ServerPlayer p) {
        FlNetwork.sendTo(p, new S2CCoopBonus());
    }

    /** Chef : createur de la partie, sinon chef de groupe, sinon premier joueur. */
    static UUID chef(GameSession s, List<ServerPlayer> players) {
        UUID host = SurvieLobby.hostOf(s);
        for (ServerPlayer p : players) {
            if (p.getUUID().equals(host)) {
                return host;
            }
        }
        for (ServerPlayer p : players) {
            if (Groups.isLeader(p.getUUID())) {
                return p.getUUID();
            }
        }
        return players.isEmpty() ? null : players.get(0).getUUID();
    }

    // ------------------------------------------------------------------ actions du menu

    public static void action(ServerPlayer p, String raw) {
        Ctx x = ctx(p);
        if (x == null) {
            return;
        }
        GameSession s = x.s;
        CoopManager.Match m = x.m;
        if (raw.startsWith("card:")) {
            CoopBonuses.choose(p, raw.substring(5));
            return;
        }
        if (raw.equals("open")) {
            if (isOpen(m)) {
                sendTo(s, m, p, true, "", true);
            }
            return;
        }
        if (!isOpen(m)) {
            close(p);
            return;
        }
        List<ServerPlayer> players = CoopManager.playersOf(s);
        switch (raw) {
            case "ready" -> {
                if (!m.shop.ready.remove(p.getUUID())) {
                    m.shop.ready.add(p.getUUID());
                }
                refresh(s, m);
            }
            case "force" -> {
                if (p.getUUID().equals(chef(s, players))) {
                    CoopManager.say(s, Component.literal(p.getName().getString() + " lance la vague sans attendre.").withStyle(ChatFormatting.YELLOW));
                    m.shop.ready.clear();
                    for (ServerPlayer o : players) {
                        m.shop.ready.add(o.getUUID());
                    }
                }
            }
            default -> {
                if (raw.startsWith("buy:")) {
                    String err = buy(s, m, p, raw.substring(4));
                    sendTo(s, m, p, false, err == null ? "Acheté." : err, err == null);
                    refresh(s, m, p);
                }
            }
        }
    }

    private static String buy(GameSession s, CoopManager.Match m, ServerPlayer p, String id) {
        SurvieLobby.Item it;
        try {
            it = SurvieLobby.Item.valueOf(id);
        } catch (IllegalArgumentException e) {
            return "Article inconnu.";
        }
        String why = unavailable(m, p, it);
        if (why != null) {
            return why;
        }
        if (!SurvieLobby.spend(p.getUUID(), it.price)) {
            return "Pas assez d'argent (" + SurvieLobby.coins(p.getUUID()) + " / " + it.price + " $).";
        }
        m.shop.bought.computeIfAbsent(p.getUUID(), k -> new HashMap<>()).merge(it.name(), 1, Integer::sum);
        int lives = SurvieLobby.applyItem(s, m, p, it);
        if (lives > 0) {
            m.lives = Math.min(CoopManager.LIFE_CAP, m.lives + lives);
            CoopManager.say(s, Component.literal(p.getName().getString() + " achète une vie : " + m.lives + " vies.").withStyle(ChatFormatting.GREEN));
        }
        return null;
    }

    private static int bought(CoopManager.Match m, UUID id, SurvieLobby.Item it) {
        Map<String, Integer> b = m.shop.bought.get(id);
        return b == null ? 0 : b.getOrDefault(it.name(), 0);
    }

    /** Raison pour laquelle l'article ne peut pas etre pris maintenant (null = achetable, hors argent). */
    private static String unavailable(CoopManager.Match m, ServerPlayer p, SurvieLobby.Item it) {
        if (bought(m, p.getUUID(), it) >= it.max) {
            return "Déjà pris " + it.max + " fois dans cette boutique.";
        }
        CoopBonuses.Bonus b = SurvieLobby.bonusOf(it);
        if (b != null && CoopBonuses.stacks(m.bonuses, p.getUUID(), b) >= b.max) {
            return "Bonus déjà au maximum.";
        }
        if (it == SurvieLobby.Item.VIE && m.lives >= CoopManager.LIFE_CAP) {
            return "L'équipe a déjà le maximum de vies.";
        }
        return null;
    }

    // ------------------------------------------------------------------ envoi

    static void refresh(GameSession s, CoopManager.Match m) {
        refresh(s, m, null);
    }

    /** Met a jour le menu de tous les joueurs (sauf {@code skip}, deja servi). */
    private static void refresh(GameSession s, CoopManager.Match m, ServerPlayer skip) {
        if (!isOpen(m)) {
            return;
        }
        for (ServerPlayer p : CoopManager.playersOf(s)) {
            if (p != skip) {
                sendTo(s, m, p, false, "", true);
            }
        }
    }

    private static void sendTo(GameSession s, CoopManager.Match m, ServerPlayer p, boolean open, String message, boolean ok) {
        if (!isOpen(m)) {
            close(p);
            return;
        }
        List<ServerPlayer> players = CoopManager.playersOf(s);
        S2CCoopBonus msg = new S2CCoopBonus();
        msg.phase = m.shop.phase;
        msg.open = open;
        msg.wave = m.wave;
        msg.seconds = m.shop.phase == PREP ? -1 : Math.max(0, m.shop.ticks / 20);
        List<CoopBonuses.Bonus> offer = m.bonuses.offers.get(p.getUUID());
        if (m.shop.phase == WAVE && offer != null) {
            for (CoopBonuses.Bonus b : offer) {
                msg.cards.add(new S2CCoopBonus.Card(b.name(), b.label, b.desc, b.icon));
            }
        }
        CoopBonuses.Bonus picked = m.shop.phase == WAVE ? m.bonuses.picked.get(p.getUUID()) : null;
        msg.picked = picked == null ? "" : picked.label;
        msg.coins = SurvieLobby.coins(p.getUUID());
        for (SurvieLobby.Item it : SurvieLobby.Item.values()) {
            msg.shop.add(new S2CCoopBonus.Item(it.name(), it.label, it.desc, it.icon, it.price, bought(m, p.getUUID(), it), it.max,
                    unavailable(m, p, it) == null));
        }
        msg.ready = (int) players.stream().filter(o -> m.shop.ready.contains(o.getUUID())).count();
        msg.total = players.size();
        msg.meReady = m.shop.ready.contains(p.getUUID());
        UUID chef = chef(s, players);
        msg.chef = p.getUUID().equals(chef);
        ServerPlayer c = chef == null ? null : CoopManager.onlinePlayer(chef);
        msg.chefName = c == null ? "" : c.getGameProfile().getName();
        msg.message = message;
        msg.ok = ok;
        FlNetwork.sendTo(p, msg);
    }
}
