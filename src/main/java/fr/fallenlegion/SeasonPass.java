package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CPass;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Passe de saison gratuit, cale sur la saison ranked (Seasons) : il repart a zero a chaque
 * /fl saison fin. Actif a partir de {@code start}. Les points viennent du jeu (kill, partie,
 * victoire, defis) ; chaque palier atteint donne sa recompense tout de suite (hors ligne : a la connexion).
 * Config : config/fallenlegion/passe.json ; donnees : passe-data.json.
 */
public final class SeasonPass {
    private SeasonPass() {
    }

    public static class Reward {
        public String label = "";
        /** Icone (id d'objet, NBT accepte) ; vide = choisie selon la recompense. */
        public String icon = "";
        public int xp;
        public String crate = "";
        public int crateAmount = 1;
        /** Deblocage force : "anim:<id>", "streak:<id>", "trim:pattern:<id>", "trim:material:<id>"... */
        public String unlock = "";
        public List<String> commands = new ArrayList<>();

        public Reward() {
        }

        static Reward xp(int n) {
            Reward r = new Reward();
            r.xp = n;
            r.label = n + " XP";
            return r;
        }

        static Reward crate(String id, int n, String label) {
            Reward r = new Reward();
            r.crate = id;
            r.crateAmount = n;
            r.label = label;
            return r;
        }

        static Reward unlock(String key, String label) {
            Reward r = new Reward();
            r.unlock = key;
            r.label = label;
            return r;
        }

        Reward plus(int xpAmount) {
            xp += xpAmount;
            return this;
        }
    }

    public static class Config {
        public boolean enabled = true;
        /** Premier jour du passe (AAAA-MM-JJ, fuseau timezone). */
        public String start = "2027-01-11";
        public String timezone = "Europe/Paris";
        /** Points pour passer un palier. */
        public int tierPoints = 1000;
        public int pointsKill = 10;
        public int pointsMatch = 50;
        public int pointsWin = 50;
        public int pointsWave = 20;
        public int pointsDaily = 150;
        public int pointsWeekly = 500;
        public List<Reward> tiers = new ArrayList<>(List.of(
                Reward.crate("quotidienne", 1, "Caisse du jour"),
                Reward.xp(500),
                Reward.crate("quotidienne", 2, "2 Caisses du jour"),
                Reward.xp(750),
                Reward.unlock("trim:material:gold", "Trim Or"),
                Reward.crate("arsenal", 1, "Caisse Arsenal"),
                Reward.xp(1000),
                Reward.unlock("streak:gilet", "Série Gilet lourd"),
                Reward.crate("quotidienne", 2, "2 Caisses du jour"),
                Reward.crate("serie_7j", 1, "Caisse série 7 jours"),
                Reward.xp(1250),
                Reward.unlock("trim:pattern:snout", "Trim Groin"),
                Reward.crate("arsenal", 1, "Caisse Arsenal"),
                Reward.xp(1500),
                Reward.unlock("streak:invisible", "Série Invisibilité tactique"),
                Reward.crate("quotidienne", 3, "3 Caisses du jour"),
                Reward.crate("rang", 1, "Caisse de rang"),
                Reward.xp(2000),
                Reward.unlock("trim:pattern:rib", "Trim Côtes"),
                Reward.crate("serie_7j", 1, "Caisse série 7 jours"),
                Reward.unlock("anim:douilles", "Fond Pluie de douilles"),
                Reward.unlock("streak:fantome", "Série Fantôme"),
                Reward.xp(2500),
                Reward.crate("arsenal", 2, "2 Caisses Arsenal"),
                Reward.unlock("trim:pattern:shaper", "Trim Façonneur"),
                Reward.crate("serie_30j", 1, "Caisse série 30 jours"),
                Reward.xp(3000),
                Reward.unlock("anim:radar", "Fond Scan radar"),
                Reward.crate("prototype", 1, "Caisse Prototype"),
                Reward.crate("prototype", 2, "2 Caisses Prototype").plus(5000)));
    }

    public static class Data {
        /** Numero de saison des points ci-dessous : different de la saison en cours = remise a zero. */
        public int season;
        public Map<String, Integer> points = new HashMap<>();
        /** Paliers deja recompenses. */
        public Map<String, Integer> granted = new HashMap<>();
    }

    private static Config cfg = new Config();
    private static Data data;
    private static boolean dirty;

    public static void load() {
        cfg = Json.load("passe.json", Config.class, Config::new);
        if (cfg.tiers == null) {
            cfg.tiers = new ArrayList<>();
        }
        cfg.tierPoints = Math.max(1, cfg.tierPoints);
        data = null;
    }

    private static synchronized Data data() {
        if (data == null) {
            data = Json.load("passe-data.json", Data.class, Data::new);
            if (data.points == null) {
                data.points = new HashMap<>();
            }
            if (data.granted == null) {
                data.granted = new HashMap<>();
            }
        }
        int season = Seasons.number();
        if (data.season != season) {
            // Nouvelle saison ranked : le passe repart a zero.
            data.season = season;
            data.points.clear();
            data.granted.clear();
            dirty = true;
        }
        return data;
    }

    private static ZoneId zone() {
        try {
            return ZoneId.of(cfg.timezone);
        } catch (Exception e) {
            return ZoneId.of("Europe/Paris");
        }
    }

    private static LocalDate startDate() {
        try {
            return LocalDate.parse(cfg.start);
        } catch (Exception e) {
            return LocalDate.MIN;
        }
    }

    public static boolean active() {
        return cfg.enabled && !cfg.tiers.isEmpty() && !LocalDate.now(zone()).isBefore(startDate());
    }

    /** "lundi 11 janvier" */
    private static String startLabel() {
        LocalDate d = startDate();
        if (d == LocalDate.MIN) {
            return "";
        }
        Locale fr = Locale.FRENCH;
        return d.getDayOfWeek().getDisplayName(TextStyle.FULL, fr) + " " + d.getDayOfMonth() + " "
                + d.getMonth().getDisplayName(TextStyle.FULL, fr);
    }

    public static synchronized int points(UUID id) {
        return data().points.getOrDefault(id.toString(), 0);
    }

    public static int tier(int points) {
        return Math.min(cfg.tiers.size(), points / cfg.tierPoints);
    }

    // ------------------------------------------------------------------ gains

    /** Points de jeu : appele par Challenges.progress. */
    public static void onProgress(ServerPlayer p, Challenges.Type type, int amount) {
        int pts = switch (type) {
            case KILLS -> cfg.pointsKill * amount;
            case MATCHES -> cfg.pointsMatch * amount;
            // BR_WINS est toujours accompagne d'un WINS : compte une seule fois.
            case WINS -> cfg.pointsWin * amount;
            case COOP_WAVES -> cfg.pointsWave * amount;
            default -> 0;
        };
        add(p, pts);
    }

    /** Defi du jour ou de la semaine termine : appele par Challenges. */
    public static void onChallengeDone(ServerPlayer p, boolean weekly) {
        add(p, weekly ? cfg.pointsWeekly : cfg.pointsDaily);
    }

    public static void add(ServerPlayer p, int pts) {
        if (p == null || pts <= 0 || !active()) {
            return;
        }
        synchronized (SeasonPass.class) {
            data().points.merge(p.getUUID().toString(), pts, Integer::sum);
            dirty = true;
        }
        grantReached(p);
    }

    /** Donne les recompenses des paliers atteints et pas encore donnes. */
    private static void grantReached(ServerPlayer p) {
        List<Integer> todo = new ArrayList<>();
        synchronized (SeasonPass.class) {
            Data d = data();
            String key = p.getUUID().toString();
            int reached = tier(d.points.getOrDefault(key, 0));
            int done = d.granted.getOrDefault(key, 0);
            for (int t = done; t < reached; t++) {
                todo.add(t);
            }
            if (!todo.isEmpty()) {
                d.granted.put(key, reached);
                dirty = true;
            }
        }
        for (int t : todo) {
            give(p, t);
        }
        if (!todo.isEmpty()) {
            send(p);
        }
    }

    private static void give(ServerPlayer p, int t) {
        Reward r = cfg.tiers.get(t);
        Chat.send(p, Chat.Tag.XP, Chat.text("Passe de saison, palier " + (t + 1) + " : ")
                .append(Chat.hl(Chat.Tag.XP, r.label == null || r.label.isBlank() ? "récompense" : r.label)));
        FlNetwork.sendTo(p, new fr.fallenlegion.net.S2CNotice(Component.literal("PASSE · PALIER " + (t + 1)), 0xFFBEF232));
        if (r.xp > 0) {
            Grants.xp(p, r.xp);
        }
        if (r.crate != null && !r.crate.isBlank()) {
            for (int i = 0; i < Math.max(1, r.crateAmount); i++) {
                Crates.give(p, r.crate, "passe de saison");
            }
        }
        if (r.unlock != null && !r.unlock.isBlank()) {
            UnlockManager.grantForced(p, r.unlock);
            if (r.unlock.startsWith("anim:")) {
                Cosmetics.sync(p);
            } else if (r.unlock.startsWith(Trims.PREFIX)) {
                Trims.sync(p);
            }
        }
        if (r.commands != null && !r.commands.isEmpty()) {
            Grants.commands(p.getServer(), r.commands, p.getName().getString(), Map.of());
        }
    }

    // ------------------------------------------------------------------ menu

    static String icon(Reward r) {
        if (r.icon != null && !r.icon.isBlank()) {
            return r.icon;
        }
        String u = r.unlock == null ? "" : r.unlock;
        if (u.startsWith("streak:")) {
            StreakDefs.Def d = StreakDefs.get(u.substring(7));
            return d != null ? d.icon() : "minecraft:clock";
        }
        if (u.startsWith("anim:")) {
            return "minecraft:painting";
        }
        if (u.startsWith(Trims.PREFIX)) {
            return "minecraft:smithing_table";
        }
        if (!u.isBlank()) {
            return "minecraft:nether_star";
        }
        if (r.crate != null && !r.crate.isBlank()) {
            return r.crate.startsWith("prototype") ? "minecraft:ender_chest" : "minecraft:chest";
        }
        return "minecraft:experience_bottle";
    }

    public static void send(ServerPlayer p) {
        List<S2CPass.Tier> tiers = new ArrayList<>();
        for (Reward r : cfg.tiers) {
            String label = r.label == null || r.label.isBlank() ? "Récompense" : r.label;
            tiers.add(new S2CPass.Tier(label, icon(r)));
        }
        int pts = points(p.getUUID());
        List<String> rules = List.of(
                "Kill : +" + cfg.pointsKill,
                "Partie terminée : +" + cfg.pointsMatch,
                "Victoire : +" + cfg.pointsWin,
                "Défi du jour : +" + cfg.pointsDaily,
                "Défi de la semaine : +" + cfg.pointsWeekly);
        FlNetwork.sendTo(p, new S2CPass(active(), Seasons.number(), active() ? "" : startLabel(), pts, cfg.tierPoints, tiers, rules));
    }

    // ------------------------------------------------------------------ cycle

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && active()) {
            grantReached(p);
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
            Json.save("passe-data.json", data);
            dirty = false;
        }
    }
}
