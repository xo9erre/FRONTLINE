package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.game.MatchState;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CSurvie;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Menu SURVIE (onglet des stats) : creer ou rejoindre une partie, choisir la difficulte, boutique de
 * depart payee avec l'argent gagne en Survie, classement unique (score = vagues x multiplicateur de difficulte).
 * La Survie n'est plus proposee au vote des modes : on y entre seulement par ce menu.
 * Donnees : config/fallenlegion/survie-lobby.json.
 */
public final class SurvieLobby {
    private SurvieLobby() {
    }

    public enum Diff {
        FACILE("Facile", 0.75, 0.7, 0.8, 0.75),
        NORMAL("Normal", 1.0, 1.0, 1.0, 1.0),
        DIFFICILE("Difficile", 1.35, 1.3, 1.2, 1.5),
        CAUCHEMAR("Cauchemar", 1.8, 1.6, 1.4, 2.0);

        public final String label;
        /** Multiplicateurs : PV des monstres, degats, nombre de monstres, gains (argent, XP, score). */
        public final double hp;
        public final double dmg;
        public final double count;
        public final double reward;

        Diff(String label, double hp, double dmg, double count, double reward) {
            this.label = label;
            this.hp = hp;
            this.dmg = dmg;
            this.count = count;
            this.reward = reward;
        }

        static Diff parse(String s) {
            for (Diff d : values()) {
                if (d.name().equalsIgnoreCase(s)) {
                    return d;
                }
            }
            return NORMAL;
        }
    }

    /** Article de la boutique : consomme a la partie suivante. */
    public enum Item {
        PISTOLET("Pistolet", "Un pistolet en plus du couteau.", "minecraft:iron_nugget", 120, 1),
        SMG("Mitraillette", "Une mitraillette en plus du couteau.", "minecraft:iron_ingot", 350, 1),
        FUSIL("Fusil d'assaut", "Un fusil d'assaut en plus du couteau.", "minecraft:crossbow", 700, 1),
        ARMURE("Armure de fer", "Casque et plastron en fer.", "minecraft:iron_chestplate", 250, 1),
        A_VISEUR("Accessoire : viseur", "Un viseur ou une lunette au hasard, à monter sur ton arme.", "minecraft:spyglass", 150, 1),
        A_POIGNEE("Accessoire : poignée", "Une poignée au hasard (moins de recul).", "minecraft:stick", 120, 1),
        A_BOUCHE("Accessoire : bouche", "Silencieux, frein de bouche ou compensateur au hasard.", "minecraft:iron_bars", 120, 1),
        A_CHARGEUR("Accessoire : chargeur", "Un chargeur grande capacité au hasard.", "minecraft:bundle", 180, 1),
        VIE("Vie d'équipe", "+1 vie pour l'équipe au départ.", "minecraft:totem_of_undying", 200, 2),
        B_VIE("Bonus : cœurs", "Carte « Cœurs en plus » dès la vague 1.", "minecraft:golden_apple", 300, 1),
        B_DEGATS("Bonus : dégâts", "Carte « Munitions perforantes » dès la vague 1.", "minecraft:spectral_arrow", 300, 1),
        B_VITESSE("Bonus : vitesse", "Carte « Jambes légères » dès la vague 1.", "minecraft:sugar", 300, 1),
        B_BLINDAGE("Bonus : blindage", "Carte « Blindage » dès la vague 1.", "minecraft:shield", 300, 1),
        B_REGEN("Bonus : régénération", "Carte « Régénération » dès la vague 1.", "minecraft:ghast_tear", 400, 1),
        B_VAMPIRE("Bonus : vol de vie", "Carte « Vol de vie » dès la vague 1.", "minecraft:redstone", 300, 1);

        public final String label;
        public final String desc;
        public final String icon;
        public final int price;
        public final int max;

        Item(String label, String desc, String icon, int price, int max) {
            this.label = label;
            this.desc = desc;
            this.icon = icon;
            this.price = price;
            this.max = max;
        }
    }

    public static class Entry {
        public int score;
        public int wave;
        public String diff;
        public List<String> players = new ArrayList<>();
        public String date;
    }

    public static class Data {
        public Map<String, Integer> coins = new HashMap<>();
        public Map<String, Map<String, Integer>> stock = new HashMap<>();
        public List<Entry> board = new ArrayList<>();
    }

    /** Partie creee depuis le menu, en attente ou en cours. */
    static final class Game {
        UUID host;
        Diff diff;
        int startIn;
    }

    private static final int BOARD = 10;
    private static final int WAIT_TICKS = 20 * 20;
    private static Data data;
    private static boolean dirty;
    private static final Map<String, Game> GAMES = new LinkedHashMap<>();

    private static synchronized Data data() {
        if (data == null) {
            data = Json.load("survie-lobby.json", Data.class, Data::new);
            if (data.coins == null) {
                data.coins = new HashMap<>();
            }
            if (data.stock == null) {
                data.stock = new HashMap<>();
            }
            if (data.board == null) {
                data.board = new ArrayList<>();
            }
        }
        return data;
    }

    public static synchronized void save() {
        if (dirty && data != null) {
            Json.save("survie-lobby.json", data);
            dirty = false;
        }
    }

    // ------------------------------------------------------------------ argent

    public static synchronized int coins(UUID id) {
        return data().coins.getOrDefault(id.toString(), 0);
    }

    public static synchronized void addCoins(UUID id, int amount) {
        if (amount <= 0) {
            return;
        }
        data().coins.merge(id.toString(), amount, Integer::sum);
        dirty = true;
    }

    private static synchronized int owned(UUID id, Item it) {
        Map<String, Integer> m = data().stock.get(id.toString());
        return m == null ? 0 : m.getOrDefault(it.name(), 0);
    }

    // ------------------------------------------------------------------ difficulte (CoopManager)

    public static synchronized Diff diffFor(GameSession s) {
        Game g = s == null || s.getMapDefinition() == null ? null : GAMES.get(MapModes.key(s.getMapDefinition().getName()));
        return g == null ? Diff.NORMAL : g.diff;
    }

    /** Debut de partie Survie : achats du joueur consommes et appliques. Renvoie les vies d'equipe en plus. */
    static int applyShop(GameSession s, CoopManager.Match m, ServerPlayer p) {
        Map<String, Integer> mine;
        synchronized (SurvieLobby.class) {
            mine = data().stock.remove(p.getUUID().toString());
            if (mine != null) {
                dirty = true;
            }
        }
        if (mine == null || mine.isEmpty()) {
            return 0;
        }
        int lives = 0;
        List<String> used = new ArrayList<>();
        for (Map.Entry<String, Integer> e : mine.entrySet()) {
            Item it;
            try {
                it = Item.valueOf(e.getKey());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            int n = e.getValue();
            if (n <= 0) {
                continue;
            }
            used.add(it.label + (n > 1 ? " x" + n : ""));
            for (int k = 0; k < n; k++) {
                lives += applyItem(s, m, p, it);
            }
        }
        p.inventoryMenu.broadcastChanges();
        Chat.send(p, Chat.Tag.SURVIE, Chat.text("Achats utilisés : " + String.join(", ", used)));
        return lives;
    }

    /** Donne un article de la boutique au joueur. Renvoie les vies d'equipe en plus (article VIE). */
    static int applyItem(GameSession s, CoopManager.Match m, ServerPlayer p, Item it) {
        switch (it) {
            case PISTOLET, SMG, FUSIL -> {
                String gun = it == Item.PISTOLET ? BrConfig.get().coopShopPistol : it == Item.SMG ? BrConfig.get().coopShopSmg : BrConfig.get().coopShopRifle;
                ItemStack stack;
                try {
                    stack = com.codmatchmaking.loadout.TaczLoadoutBuilder.buildGunStack(gun, new HashMap<>());
                } catch (Throwable t) {
                    stack = ItemStack.EMPTY;
                }
                give(p, stack);
            }
            case A_VISEUR, A_POIGNEE, A_BOUCHE, A_CHARGEUR -> {
                String type = it == Item.A_VISEUR ? "SCOPE" : it == Item.A_POIGNEE ? "GRIP" : it == Item.A_BOUCHE ? "MUZZLE" : "EXTENDED_MAG";
                give(p, SurvieAttachments.random(type, p.getRandom()));
            }
            case ARMURE -> {
                p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            }
            case VIE -> {
                return 1;
            }
            default -> CoopBonuses.grant(s, m, p, bonusOf(it));
        }
        p.inventoryMenu.broadcastChanges();
        return 0;
    }

    /** Carte bonus d'un article B_* (null sinon). */
    static CoopBonuses.Bonus bonusOf(Item it) {
        return it.name().startsWith("B_") ? CoopBonuses.Bonus.valueOf(it.name().substring(2)) : null;
    }

    /** Arme ou accessoire : premier emplacement libre de la barre (hors couteau et munitions), sinon l'inventaire, sinon au sol. */
    private static void give(ServerPlayer p, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        for (int i = 1; i < 8; i++) {
            if (inv.getItem(i).isEmpty()) {
                inv.setItem(i, stack);
                return;
            }
        }
        if (!inv.add(stack)) {
            p.drop(stack, false);
        }
    }

    /** Debit en partie : false si l'argent manque. */
    static synchronized boolean spend(UUID id, int amount) {
        int c = coins(id);
        if (c < amount) {
            return false;
        }
        data().coins.put(id.toString(), c - amount);
        dirty = true;
        return true;
    }

    /** Createur de la partie de Survie de cette session (null si inconnu). */
    static synchronized UUID hostOf(GameSession s) {
        Game g = s == null || s.getMapDefinition() == null ? null : GAMES.get(MapModes.key(s.getMapDefinition().getName()));
        return g == null ? null : g.host;
    }

    // ------------------------------------------------------------------ classement

    /** Fin de partie : argent de fin deja verse au fil des vagues ; ici le classement. */
    static synchronized void record(GameSession s, int wave, List<ServerPlayer> players, Diff diff) {
        if (wave <= 0 || players.isEmpty()) {
            return;
        }
        Entry e = new Entry();
        e.wave = wave;
        e.diff = diff.name();
        e.score = (int) Math.round(wave * diff.reward * 10);
        e.date = LocalDate.now().toString();
        for (ServerPlayer p : players) {
            e.players.add(p.getGameProfile().getName());
        }
        e.players.sort(String::compareToIgnoreCase);
        List<Entry> b = data().board;
        // Meme equipe : on garde seulement son meilleur score.
        Entry same = b.stream().filter(o -> o.players.equals(e.players)).findFirst().orElse(null);
        if (same != null && same.score >= e.score) {
            return;
        }
        if (same != null) {
            b.remove(same);
        }
        b.add(e);
        b.sort((x, y) -> Integer.compare(y.score, x.score));
        while (b.size() > BOARD) {
            b.remove(b.size() - 1);
        }
        dirty = true;
        int rank = b.indexOf(e) + 1;
        if (rank > 0) {
            CoopManager.say(s, Component.literal("CLASSEMENT SURVIE : " + rank + "e place (score " + e.score + ")")
                    .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        }
    }

    // ------------------------------------------------------------------ menu

    public static void handle(ServerPlayer p, String action, String a) {
        String err = null;
        String ok = "";
        boolean close = false;
        switch (action) {
            case "open" -> {
            }
            case "create" -> {
                err = create(p, Diff.parse(a));
                ok = "Partie créée : lancement dans 20 s. Les autres peuvent la rejoindre depuis ce menu.";
                close = err == null;
            }
            case "join" -> {
                err = join(p, a);
                ok = "Partie rejointe.";
                close = err == null;
            }
            case "diff" -> {
                err = setDiff(p, Diff.parse(a));
                ok = "Difficulté : " + Diff.parse(a).label;
            }
            case "buy" -> {
                err = "La boutique est maintenant dans la partie : préparation avant la vague 1, puis toutes les "
                        + CoopBonuses.EVERY + " vagues.";
            }
            default -> {
                return;
            }
        }
        send(p, err != null ? err : ok, err == null, close);
    }

    private static List<MapDefinition> coopMaps() {
        List<MapDefinition> out = new ArrayList<>();
        for (MapDefinition def : MapRegistry.getInstance().getAllMaps()) {
            if (MapModes.canHost(def, FlMode.COOP)) {
                out.add(def);
            }
        }
        return out;
    }

    private static String create(ServerPlayer p, Diff diff) {
        if (GameManager.getInstance().isPlayerInGame(p.getUUID())) {
            return "Tu es déjà dans une partie.";
        }
        MinecraftServer server = p.getServer();
        MapDefinition pick = null;
        for (MapDefinition def : coopMaps()) {
            if (MapModes.isFree(def, null) && !GAMES.containsKey(MapModes.key(def.getName()))) {
                pick = def;
                break;
            }
        }
        if (pick == null) {
            return "Toutes les cartes Survie sont occupées. Rejoins une partie ou réessaie plus tard.";
        }
        if (!MapModes.apply(server, pick.getName(), FlMode.COOP)) {
            return "Impossible de passer " + pick.getName() + " en Survie.";
        }
        Game g = new Game();
        g.host = p.getUUID();
        g.diff = diff;
        g.startIn = WAIT_TICKS;
        synchronized (SurvieLobby.class) {
            GAMES.put(MapModes.key(pick.getName()), g);
        }
        GameManager.JoinResult r = GameManager.getInstance().joinGame(p, pick.getName());
        if (r != GameManager.JoinResult.SUCCESS) {
            synchronized (SurvieLobby.class) {
                GAMES.remove(MapModes.key(pick.getName()));
            }
            return "Impossible de rejoindre la carte (" + r + ").";
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal("[SURVIE] ").withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD)
                .append(Component.literal(p.getGameProfile().getName() + " lance une partie (" + diff.label + ") sur " + pick.getName()
                        + ". Menu Stats > SURVIE pour la rejoindre.").withStyle(ChatFormatting.GRAY)), false);
        return null;
    }

    private static String join(ServerPlayer p, String map) {
        if (GameManager.getInstance().isPlayerInGame(p.getUUID())) {
            return "Tu es déjà dans une partie.";
        }
        GameSession s = GameManager.getInstance().getSession(map);
        if (s == null || !GAMES.containsKey(MapModes.key(map))) {
            return "Cette partie n'existe plus.";
        }
        if (s.getState() == MatchState.ENDED || s.getState() == MatchState.VOTING) {
            return "La partie se termine.";
        }
        GameManager.JoinResult r = GameManager.getInstance().joinGame(p, map);
        return r == GameManager.JoinResult.SUCCESS ? null : "Impossible de rejoindre (" + r + ").";
    }

    private static synchronized String setDiff(ServerPlayer p, Diff diff) {
        for (Map.Entry<String, Game> e : GAMES.entrySet()) {
            if (e.getValue().host.equals(p.getUUID())) {
                GameSession s = GameManager.getInstance().getSession(e.getKey());
                if (s != null && s.getState() == MatchState.PLAYING) {
                    return "Partie déjà lancée.";
                }
                e.getValue().diff = diff;
                return null;
            }
        }
        return null;
    }

    public static void send(ServerPlayer p, String msg, boolean ok, boolean close) {
        S2CSurvie s = new S2CSurvie();
        s.message = msg == null ? "" : msg;
        s.ok = ok;
        s.close = close;
        s.coins = coins(p.getUUID());
        for (Item it : Item.values()) {
            s.shop.add(new S2CSurvie.Shop(it.name(), it.label, it.desc, it.icon, it.price, owned(p.getUUID(), it), it.max));
        }
        synchronized (SurvieLobby.class) {
            for (Map.Entry<String, Game> e : GAMES.entrySet()) {
                GameSession gs = GameManager.getInstance().getSession(e.getKey());
                if (gs == null) {
                    continue;
                }
                ServerPlayer host = p.getServer().getPlayerList().getPlayer(e.getValue().host);
                boolean waiting = gs.getState() == MatchState.WAITING || gs.getState() == MatchState.COUNTDOWN;
                String state = waiting ? "départ dans " + Math.max(0, e.getValue().startIn / 20) + " s"
                        : "vague " + CoopManager.wave(gs);
                s.games.add(new S2CSurvie.Game(e.getKey(), host == null ? "?" : host.getGameProfile().getName(),
                        e.getValue().diff.ordinal(), gs.getPlayerCount(), state, waiting, e.getValue().host.equals(p.getUUID()),
                        gs.getState() != MatchState.ENDED && gs.getState() != MatchState.VOTING
                                && gs.getPlayerCount() < gs.getMapDefinition().getMaxPlayers()));
            }
            for (Entry e : data().board) {
                s.board.add(new S2CSurvie.Row(e.score, e.wave, Diff.parse(e.diff).ordinal(), String.join(", ", e.players), e.date));
            }
        }
        FlNetwork.sendTo(p, s);
    }

    // ------------------------------------------------------------------ cycle

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        List<String> start = new ArrayList<>();
        synchronized (SurvieLobby.class) {
            GAMES.entrySet().removeIf(en -> {
                GameSession s = GameManager.getInstance().getSession(en.getKey());
                if (s == null || (s.getPlayerCount() == 0 && s.getState() != MatchState.PLAYING)) {
                    return true;
                }
                if (s.getState() == MatchState.WAITING && --en.getValue().startIn <= 0) {
                    start.add(en.getKey());
                }
                return false;
            });
        }
        for (String map : start) {
            GameManager.getInstance().forceStart(map);
        }
        if (server.getTickCount() % 600 == 0) {
            save();
        }
    }

    /** Fin d'une partie Survie : pas de vote du mode, retour au lobby ; la carte quitte la Survie. */
    public static boolean onStartVoting(GameSession s) {
        if (!CoopManager.isCoopMap(s)) {
            return false;
        }
        String map = s.getMapDefinition().getName();
        synchronized (SurvieLobby.class) {
            GAMES.remove(MapModes.key(map));
        }
        ((fr.fallenlegion.mixin.GameSessionAccessor) (Object) s).frontline$resetMatch();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            MapModes.apply(server, map, FlMode.FFA);
        }
        return true;
    }
}
