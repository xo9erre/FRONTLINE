package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Event de Noel (config/fallenlegion/noel.json).
 * Calendrier de l'Avent : une case par jour, ouverte par le joueur dans le menu /noel (la case n
 * correspond au n-ieme jour de l'event ; une case pas ouverte le jour meme est perdue). Le dernier cadeau est
 * l'exclusif. Rappel dans le chat a la connexion tant que la case du jour n'est pas ouverte.
 * Client sans le mod : /noel ouvre la case directement et l'affiche dans le chat. Les defis de Noel sont dans challenges.json ("noel"), actifs seulement pendant l'event.
 * Progression : <monde>/fallenlegion/noel.json.
 */
public final class Noel {
    private Noel() {
    }

    public static class Gift {
        public String label = "";
        public int xp;
        /** Caisse donnee ; vide = aucune. */
        public String crate = "";
        /** Deblocage force (arme, skin, "anim:<id>") ; vide = aucun. */
        public String unlock = "";
        public List<String> commands = new ArrayList<>();
        /** Icone du menu ("ns:objet") ; vide = deduite du cadeau. */
        public String icon = "";
        /**
         * Condition : toutes les cases de ce numero (1 = premiere) jusqu'a celle-ci doivent etre ouvertes ;
         * sinon seule l'XP est donnee (pas de caisse, de deblocage ni de commande). 0 = sans condition.
         */
        public int requireFrom;

        public Gift() {
        }

        Gift(String label, int xp, String crate, String unlock) {
            this.label = label;
            this.xp = xp;
            this.crate = crate;
            this.unlock = unlock;
        }
    }

    public static class Config {
        public boolean enabled = true;
        public String start = "2026-12-17";
        /** Dernier jour inclus. */
        public String end = "2027-01-10";
        public String timezone = "Europe/Paris";
        public String crateId = "noel";
        public List<Gift> gifts = new ArrayList<>(defaults());
        /** Arrivee du parcours du spawn de Noel "x y z" (overworld) ; vide = pas de recompense. */
        public String parkourEnd = "2938 124 3011";
        public int parkourXp = 500;
        /** Caisse en plus a l'arrivee ; vide = aucune. */
        public String parkourCrate = "";
        // Points d'event (classement de Noel).
        public int pointsCalendar = 50;
        public int pointsChallenge = 30;
        /** A chaque parcours recompense (une fois par jour, comme l'XP). */
        public int pointsParkour = 100;
        public int pointsWin = 10;
        public int pointsMatch = 3;
        public int pointsKill = 1;
        /** Recompenses du classement, donnees le lendemain du dernier jour (hors ligne : a la connexion). */
        public List<TopReward> topRewards = new ArrayList<>(List.of(
                new TopReward(1, 1, "Top 1", "minecraft:nether_star", 10000, List.of("prototype", "prototype", "prototype"),
                        List.of("anim:aurore", "anim:cadeaux")),
                new TopReward(2, 3, "Top 2 et 3", "minecraft:gold_block", 5000, List.of("prototype", "prototype"),
                        List.of("anim:cadeaux")),
                new TopReward(4, 10, "Top 4 à 10", "minecraft:red_shulker_box", 2000, List.of("noel", "noel"), List.of())));
    }

    public static class TopReward {
        public int from;
        public int to;
        public String label = "";
        public String icon = "";
        public int xp;
        public List<String> crates = new ArrayList<>();
        /** Deblocages forces ("anim:<id>", "streak:<id>", arme...). */
        public List<String> unlocks = new ArrayList<>();

        public TopReward() {
        }

        TopReward(int from, int to, String label, String icon, int xp, List<String> crates, List<String> unlocks) {
            this.from = from;
            this.to = to;
            this.label = label;
            this.icon = icon;
            this.xp = xp;
            this.crates = new ArrayList<>(crates);
            this.unlocks = new ArrayList<>(unlocks);
        }

        /** Lignes affichees dans le menu. */
        public List<String> lines() {
            List<String> out = new ArrayList<>();
            for (String u : unlocks) {
                out.add(unlockLabel(u));
            }
            Map<String, Integer> count = new java.util.LinkedHashMap<>();
            for (String c : crates) {
                count.merge(c, 1, Integer::sum);
            }
            count.forEach((c, n) -> out.add(n + " caisse" + (n > 1 ? "s " : " ") + crateLabel(c)));
            if (xp > 0) {
                out.add(String.format(java.util.Locale.ROOT, "%,d XP", xp).replace(',', ' '));
            }
            return out;
        }
    }

    static String unlockLabel(String u) {
        return switch (u) {
            case "anim:aurore" -> "Fond animé « Aurore boréale » (exclusif)";
            case "anim:cadeaux" -> "Fond animé « Chute de cadeaux » (exclusif)";
            case "anim:neige" -> "Fond animé « Chute de neige »";
            default -> {
                if (u.startsWith("anim:")) {
                    yield "Fond animé " + u.substring(5);
                }
                if (u.startsWith("streak:")) {
                    StreakDefs.Def d = StreakDefs.get(u.substring(7));
                    yield "Série " + (d == null ? u.substring(7) : d.name());
                }
                yield UnlockManager.displayName(u);
            }
        };
    }

    static String crateLabel(String id) {
        return switch (id) {
            case "noel" -> "de Noël";
            case "prototype" -> "Prototype";
            default -> id;
        };
    }

    private static List<Gift> defaults() {
        List<Gift> g = new ArrayList<>();
        for (int day = 1; day <= 21; day++) {
            if (day == 21) {
                Gift last = new Gift("Fond animé « Chute de neige » (exclusif)", 3000, "noel", "anim:neige");
                last.requireFrom = 3;
                g.add(last);
            } else if (day % 7 == 0) {
                g.add(new Gift("Caisse de Noël", 1500, "noel", ""));
            } else if (day % 3 == 0) {
                g.add(new Gift("Caisse de Noël", 750, "noel", ""));
            } else {
                g.add(new Gift("Bonus d'XP", 500 + day * 25, "", ""));
            }
        }
        return g;
    }

    public static class Data {
        /** uuid -> jours de calendrier ouverts. */
        public Map<String, Integer> opened = new HashMap<>();
        /** uuid -> cases ouvertes (index 0 = premier jour de l'event). Une case ratee est perdue. */
        public Map<String, List<Integer>> days = new HashMap<>();
        /** uuid -> dernier jour ouvert (yyyy-mm-dd). */
        public Map<String, String> lastDay = new HashMap<>();
        /** uuid -> dernier jour ou le parcours a ete recompense. */
        public Map<String, String> parkour = new HashMap<>();
        /** uuid -> points d'event. */
        public Map<String, Integer> points = new HashMap<>();
        /** uuid -> pseudo (pour le classement hors ligne). */
        public Map<String, String> names = new HashMap<>();
        /** Joueurs deja payes pour le parcours (points une seule fois). */
        public java.util.Set<String> parkourPoints = new java.util.HashSet<>();
        /** Classement clos et recompenses attribuees. */
        public boolean finished;
        /** uuid -> place, recompense pas encore remise (joueur hors ligne a la cloture). */
        public Map<String, Integer> pendingTop = new HashMap<>();
        /** Classement final (uuid dans l'ordre). */
        public List<String> finalTop = new ArrayList<>();
        /** Points d'event deja initialises (cases et parcours faits avant le classement). */
        public boolean pointsInit;
    }

    private static Config config = new Config();
    private static Data data = new Data();
    private static Path file;
    private static boolean dirty;
    /** "uuid|jour" deja prevenus que la case du jour attend (memoire seulement). */
    private static final java.util.Set<String> reminded = new java.util.HashSet<>();

    public static void load() {
        Config c = Json.load("noel.json", Config.class, Config::new);
        if (c.gifts == null || c.gifts.isEmpty()) {
            c.gifts = new ArrayList<>(defaults());
        }
        config = c;
        Json.save("noel.json", c);
        // L'exclusif du calendrier ne sort jamais par les niveaux.
        List<String> forced = new ArrayList<>();
        Gift last = c.gifts.get(c.gifts.size() - 1);
        if (last.unlock != null && !last.unlock.isBlank() && !last.unlock.startsWith("anim:")) {
            forced.add(last.unlock);
        }
        if (!forced.isEmpty()) {
            UnlockManager.addRewardsForced(forced);
        }
    }

    public static Config get() {
        return config;
    }

    private static LocalDate today() {
        try {
            return LocalDate.now(ZoneId.of(config.timezone));
        } catch (Exception e) {
            return LocalDate.now();
        }
    }

    public static boolean active() {
        if (!config.enabled) {
            return false;
        }
        try {
            LocalDate t = today();
            return !t.isBefore(LocalDate.parse(config.start)) && !t.isAfter(LocalDate.parse(config.end));
        } catch (Exception e) {
            return false;
        }
    }

    /** Jours ouverts par ce joueur. */
    public static synchronized int opened(UUID id) {
        return data.days.getOrDefault(id.toString(), List.of()).size();
    }

    /** Case du jour (0 = premier jour de l'event) ; -1 si hors calendrier. */
    public static int todayIndex() {
        try {
            long d = today().toEpochDay() - LocalDate.parse(config.start).toEpochDay();
            return d >= 0 && d < config.gifts.size() ? (int) d : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    public static synchronized List<Integer> openedDays(UUID id) {
        return new ArrayList<>(data.days.getOrDefault(id.toString(), List.of()));
    }

    /** Case du jour deja ouverte (ou pas de case aujourd'hui). */
    public static synchronized boolean openedToday(UUID id) {
        int t = todayIndex();
        return t < 0 || data.days.getOrDefault(id.toString(), List.of()).contains(t);
    }

    public static int total() {
        return config.gifts.size();
    }

    public static String daysLeft() {
        try {
            long d = LocalDate.parse(config.end).toEpochDay() - today().toEpochDay() + 1;
            return d + (d > 1 ? " jours" : " jour");
        } catch (Exception e) {
            return "?";
        }
    }

    /** Appele chaque seconde : rappelle la case du jour et gere l'arrivee du parcours. */
    public static void tick(MinecraftServer server) {
        checkFinish(server);
        if (!active()) {
            return;
        }
        int[] end = parkourEnd();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            remind(p);
            if (end != null && p.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                    && Math.abs(p.getX() - (end[0] + 0.5)) <= 2.6 && Math.abs(p.getZ() - (end[2] + 0.5)) <= 2.6
                    && p.getY() >= end[1] - 0.5 && p.getY() <= end[1] + 2.5) {
                parkour(p);
            }
        }
    }

    private static int[] parkourEnd() {
        try {
            String[] a = config.parkourEnd.trim().split("[ ,]+");
            return new int[] {Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2])};
        } catch (Exception e) {
            return null;
        }
    }

    private static synchronized void parkour(ServerPlayer p) {
        String key = p.getUUID().toString();
        String today = today().toString();
        if (today.equals(data.parkour.get(key))) {
            return;
        }
        data.parkour.put(key, today);
        dirty = true;
        data.parkourPoints.add(key);
        addPoints(p, config.pointsParkour);
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Parcours de Noël terminé ! ").append(Chat.hl(Chat.Tag.NOEL, "+" + config.parkourXp + " XP"))
                .append(Chat.text(" et ")).append(Chat.hl(Chat.Tag.NOEL, "+" + config.pointsParkour + " pts")).append(Chat.text(" (une fois par jour)")));
        if (config.parkourXp > 0) {
            Grants.xp(p, config.parkourXp);
        }
        if (config.parkourCrate != null && !config.parkourCrate.isBlank()) {
            Crates.give(p, config.parkourCrate, "parcours de Noël");
        }
    }

    /** Ouvre la case du jour. Renvoie l'index ouvert, ou -1 (deja ouverte, calendrier fini, event termine). */
    public static synchronized int claim(ServerPlayer p) {
        if (!active()) {
            return -1;
        }
        String key = p.getUUID().toString();
        String today = today().toString();
        int n = todayIndex();
        List<Integer> mine = data.days.computeIfAbsent(key, k -> new ArrayList<>());
        if (n < 0 || mine.contains(n)) {
            return -1;
        }
        mine.add(n);
        data.lastDay.put(key, today);
        data.opened.put(key, mine.size());
        dirty = true;
        Gift g = config.gifts.get(n);
        addPoints(p, config.pointsCalendar);
        boolean last = n + 1 == config.gifts.size();
        int missedAt = firstMissed(mine, g, n);
        if (missedAt >= 0) {
            Chat.send(p, Chat.Tag.NOEL, Chat.text("Calendrier de l'Avent, case " + (n + 1) + "/" + config.gifts.size() + " : ")
                    .append(Chat.hl(Chat.Tag.NOEL, "+" + g.xp + " XP")));
            Chat.send(p, Chat.Tag.NOEL, "Il fallait ouvrir toutes les cases depuis la " + g.requireFrom + " : la case " + (missedAt + 1)
                    + " a été ratée, « " + g.label + " » est perdu.");
            if (g.xp > 0) {
                Grants.xp(p, g.xp);
            }
            Chat.send(p, Chat.Tag.NOEL, last ? "Calendrier terminé, joyeux Noël !" : "Prochaine case demain. Fin de l'event dans " + daysLeft() + ".");
            return n;
        }
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Calendrier de l'Avent, case " + (n + 1) + "/" + config.gifts.size() + " : ")
                .append(Chat.hl(Chat.Tag.NOEL, g.label.isBlank() ? "cadeau" : g.label)));
        if (g.xp > 0) {
            Grants.xp(p, g.xp);
        }
        if (g.crate != null && !g.crate.isBlank()) {
            Crates.give(p, g.crate, "calendrier de l'Avent");
        }
        if (g.unlock != null && !g.unlock.isBlank()) {
            UnlockManager.grantForced(p, g.unlock);
            if (g.unlock.startsWith("anim:")) {
                Cosmetics.sync(p);
            } else if (g.unlock.startsWith(Trims.PREFIX)) {
                Trims.sync(p);
            }
        }
        if (g.commands != null && !g.commands.isEmpty()) {
            Grants.commands(p.getServer(), g.commands, p.getName().getString(), Map.of());
        }
        if (last) {
            Chat.send(p, Chat.Tag.NOEL, "Calendrier terminé, joyeux Noël !");
        } else {
            Chat.send(p, Chat.Tag.NOEL, "Prochaine case demain. Fin de l'event dans " + daysLeft() + ".");
        }
        return n;
    }

    /** Premiere case ratee qui annule la condition du cadeau n (-1 = condition remplie ou absente). */
    private static int firstMissed(List<Integer> opened, Gift g, int n) {
        if (g.requireFrom <= 0) {
            return -1;
        }
        for (int i = Math.max(0, g.requireFrom - 1); i < n; i++) {
            if (!opened.contains(i)) {
                return i;
            }
        }
        return -1;
    }

    /** Une fois par jour et par joueur : la case du jour attend. */
    private static void remind(ServerPlayer p) {
        String key = p.getUUID().toString();
        String today = today().toString();
        synchronized (Noel.class) {
            int t = todayIndex();
            if (t < 0 || data.days.getOrDefault(key, List.of()).contains(t) || !reminded.add(key + "|" + today)) {
                return;
            }
        }
        int n = todayIndex();
        net.minecraft.network.chat.MutableComponent btn = Chat.hl(Chat.Tag.NOEL, "[OUVRIR]").withStyle(s -> s
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/noel"))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        net.minecraft.network.chat.Component.literal("Ouvrir le calendrier de l'Avent"))));
        Chat.send(p, Chat.Tag.NOEL, Chat.text("La case " + (n + 1) + " du calendrier de l'Avent t'attend ! ").append(btn));
        if (fr.fallenlegion.net.FlNetwork.hasMod(p)) {
            sendMenu(p, false, -1);
        }
    }

    /** Envoie l'etat du calendrier ; open = ouvrir le menu, revealed = case qui vient d'etre ouverte (-1 sinon). */
    public static void sendMenu(ServerPlayer p, boolean open, int revealed) {
        UUID id = p.getUUID();
        List<fr.fallenlegion.net.S2CNoel.Row> rows = new ArrayList<>();
        var ra = p.server.registryAccess();
        for (Gift g : config.gifts) {
            rows.add(new fr.fallenlegion.net.S2CNoel.Row(g.label == null || g.label.isBlank() ? "Cadeau" : g.label, icon(g, ra), details(g),
                    g.requireFrom));
        }
        boolean parkourDone;
        synchronized (Noel.class) {
            parkourDone = today().toString().equals(data.parkour.get(id.toString()));
        }
        fr.fallenlegion.net.S2CNoel msg = new fr.fallenlegion.net.S2CNoel(open, active(), opened(id), openedToday(id),
                daysLeft(), parkourDone, config.parkourXp, revealed, rows);
        msg.today = todayIndex();
        msg.days = openedDays(id);
        fr.fallenlegion.net.FlNetwork.sendTo(p, msg);
    }

    private static String icon(Gift g, net.minecraft.core.RegistryAccess ra) {
        if (g.icon != null && !g.icon.isBlank()) {
            return g.icon;
        }
        String u = g.unlock == null ? "" : g.unlock;
        if (u.startsWith(Trims.PREFIX)) {
            String[] k = u.substring(Trims.PREFIX.length()).split(":", 2);
            try {
                net.minecraft.resources.ResourceLocation rl = new net.minecraft.resources.ResourceLocation(k[1]);
                net.minecraft.world.item.Item it = k[0].equals("pattern")
                        ? ra.registryOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN).getOptional(rl).map(x -> x.templateItem().value()).orElse(null)
                        : ra.registryOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL).getOptional(rl).map(x -> x.ingredient().value()).orElse(null);
                if (it != null) {
                    return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).toString();
                }
            } catch (Exception ignored) {
                // icone par defaut
            }
            return "minecraft:smithing_table";
        }
        if (u.startsWith("anim:")) {
            return u.equals("anim:neige") ? "minecraft:snowball" : "minecraft:painting";
        }
        if (u.startsWith("streak:")) {
            StreakDefs.Def d = StreakDefs.get(u.substring(7));
            return d != null ? d.icon() : "minecraft:clock";
        }
        if (!u.isBlank()) {
            return "minecraft:nether_star";
        }
        if (g.crate != null && !g.crate.isBlank()) {
            return "minecraft:chest";
        }
        return "minecraft:experience_bottle";
    }

    private static List<String> details(Gift g) {
        List<String> out = new ArrayList<>();
        if (g.requireFrom > 0) {
            out.add("Seulement si les cases " + g.requireFrom + " à " + (config.gifts.indexOf(g) + 1) + " sont toutes ouvertes");
            out.add("Sinon : +" + g.xp + " XP seulement");
        }
        String u = g.unlock == null ? "" : g.unlock;
        if (u.startsWith(Trims.PREFIX)) {
            out.add("Trim d'armure : " + Trims.label(u.substring(Trims.PREFIX.length())));
        } else if (u.startsWith("anim:")) {
            out.add("Fond animé des menus");
        } else if (u.startsWith("streak:")) {
            StreakDefs.Def d = StreakDefs.get(u.substring(7));
            out.add("Série : " + (d != null ? d.name() : u.substring(7)));
        } else if (!u.isBlank()) {
            out.add("Déblocage : " + UnlockManager.displayName(u));
        }
        if (g.crate != null && !g.crate.isBlank()) {
            var c = fr.fallenlegion.core.cases.CaseConfig.CASES.get(g.crate);
            out.add("+1 " + (c != null && c.name != null ? c.name : "caisse " + g.crate));
        }
        if (g.xp > 0) {
            out.add("+" + g.xp + " XP");
        }
        return out;
    }

    /** Lignes du calendrier pour /noel (client sans le mod). */
    public static List<String> lines(UUID id) {
        List<String> out = new ArrayList<>();
        List<Integer> mine = openedDays(id);
        int t = todayIndex();
        boolean over = t < 0 && active();
        for (int i = 0; i < config.gifts.size(); i++) {
            Gift g = config.gifts.get(i);
            String mark = mine.contains(i) ? "✔ " : i == t ? "▶ " : (over || i < t) ? "✘ " : "· ";
            out.add(mark + "Case " + (i + 1) + " : " + g.label + (!mine.contains(i) && (over || i < t) ? " (ratée)" : ""));
        }
        return out;
    }

    // ------------------------------------------------------------------ classement

    /** Ajoute des points d'event (seulement pendant l'event) et met a jour le suivi du joueur. */
    public static void addPoints(ServerPlayer p, int n) {
        if (p == null || n <= 0 || !active()) {
            return;
        }
        synchronized (Noel.class) {
            String key = p.getUUID().toString();
            data.points.merge(key, n, Integer::sum);
            data.names.put(key, p.getGameProfile().getName());
            dirty = true;
        }
        sendEvent(p, false);
    }

    /** Points de jeu : appele par Challenges.progress. */
    public static void onProgress(ServerPlayer p, Challenges.Type type, int amount) {
        if (!active()) {
            return;
        }
        int pts = switch (type) {
            case KILLS -> config.pointsKill * amount;
            case MATCHES -> config.pointsMatch * amount;
            case WINS, BR_WINS -> config.pointsWin * amount;
            default -> 0;
        };
        addPoints(p, pts);
    }

    public static synchronized int points(UUID id) {
        return data.points.getOrDefault(id.toString(), 0);
    }

    /** uuid tries par points decroissants (egalite : premier arrive en tete de map, ordre stable par uuid). */
    private static synchronized List<Map.Entry<String, Integer>> ranking() {
        List<Map.Entry<String, Integer>> l = new ArrayList<>();
        for (Map.Entry<String, Integer> e : data.points.entrySet()) {
            if (e.getValue() > 0) {
                l.add(Map.entry(e.getKey(), e.getValue()));
            }
        }
        l.sort((a, b) -> b.getValue().equals(a.getValue()) ? a.getKey().compareTo(b.getKey()) : Integer.compare(b.getValue(), a.getValue()));
        return l;
    }

    private static String name(MinecraftServer server, String uuid) {
        String n;
        synchronized (Noel.class) {
            n = data.names.get(uuid);
        }
        if (n != null) {
            return n;
        }
        try {
            ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(uuid));
            if (p != null) {
                return p.getGameProfile().getName();
            }
            var prof = server.getProfileCache() == null ? null : server.getProfileCache().get(UUID.fromString(uuid));
            if (prof != null && prof.isPresent()) {
                return prof.get().getName();
            }
        } catch (Exception ignored) {
            // uuid illisible
        }
        return "?";
    }

    private static TopReward rewardFor(int rank) {
        for (TopReward r : config.topRewards) {
            if (rank >= r.from && rank <= r.to) {
                return r;
            }
        }
        return null;
    }

    /** Le lendemain du dernier jour : fige le classement et donne les recompenses. */
    private static void checkFinish(MinecraftServer server) {
        if (!config.enabled) {
            return;
        }
        LocalDate end;
        try {
            end = LocalDate.parse(config.end);
        } catch (Exception e) {
            return;
        }
        if (!today().isAfter(end)) {
            return;
        }
        List<Map.Entry<String, Integer>> top;
        synchronized (Noel.class) {
            if (data.finished) {
                return;
            }
            data.finished = true;
            dirty = true;
            top = ranking();
            int max = 0;
            for (TopReward r : config.topRewards) {
                max = Math.max(max, r.to);
            }
            data.finalTop.clear();
            for (int i = 0; i < top.size() && i < Math.max(max, 10); i++) {
                data.finalTop.add(top.get(i).getKey());
                if (rewardFor(i + 1) != null) {
                    data.pendingTop.put(top.get(i).getKey(), i + 1);
                }
            }
        }
        Chat.broadcast(server, Chat.Tag.NOEL, Chat.text("Fin de l'event de Noël ! Classement final :"));
        for (int i = 0; i < top.size() && i < 10; i++) {
            Chat.broadcast(server, Chat.Tag.NOEL, Chat.text(" " + (i + 1) + ". ").append(Chat.hl(Chat.Tag.NOEL, name(server, top.get(i).getKey())))
                    .append(Chat.text(" : " + top.get(i).getValue() + " pts")));
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            deliver(p);
        }
        saveIfDirty();
    }

    /** Remet la recompense de classement en attente (cloture ou connexion). */
    public static void deliver(ServerPlayer p) {
        Integer rank;
        synchronized (Noel.class) {
            rank = data.pendingTop.remove(p.getUUID().toString());
            if (rank != null) {
                dirty = true;
            }
        }
        if (rank == null) {
            return;
        }
        TopReward r = rewardFor(rank);
        if (r == null) {
            return;
        }
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Classement de Noël : tu finis ").append(Chat.hl(Chat.Tag.NOEL, rank + (rank == 1 ? "er" : "e")))
                .append(Chat.text(" ! Récompense " + r.label + " :")));
        for (String l : r.lines()) {
            Chat.send(p, Chat.Tag.NOEL, Chat.text(" • " + l));
        }
        if (r.xp > 0) {
            Grants.xp(p, r.xp);
        }
        for (String c : r.crates) {
            Crates.give(p, c, "classement de Noël");
        }
        boolean anim = false;
        for (String u : r.unlocks) {
            UnlockManager.grantForced(p, u);
            anim |= u.startsWith("anim:");
        }
        if (anim) {
            Cosmetics.sync(p);
        }
        saveIfDirty();
    }

    /** Envoie l'etat de l'event (menu EVENEMENT et suivi en partie) ; full = avec la vitrine des recompenses. */
    public static void sendEvent(ServerPlayer p, boolean full) {
        if (p == null || !fr.fallenlegion.net.FlNetwork.hasMod(p)) {
            return;
        }
        MinecraftServer server = p.getServer();
        UUID id = p.getUUID();
        List<Map.Entry<String, Integer>> rank = ranking();
        int mine = 0;
        List<fr.fallenlegion.net.S2CEvent.Entry> top = new ArrayList<>();
        for (int i = 0; i < rank.size(); i++) {
            if (rank.get(i).getKey().equals(id.toString())) {
                mine = i + 1;
            }
            if (i < 10) {
                top.add(new fr.fallenlegion.net.S2CEvent.Entry(name(server, rank.get(i).getKey()), rank.get(i).getValue()));
            }
        }
        List<fr.fallenlegion.net.S2CEvent.Challenge> ch = new ArrayList<>();
        for (Challenges.Row r : Challenges.noelRows(id)) {
            ch.add(new fr.fallenlegion.net.S2CEvent.Challenge(r.text(), r.progress(), r.target(), r.xp()));
        }
        fr.fallenlegion.net.S2CEvent msg = new fr.fallenlegion.net.S2CEvent(active(), daysLeft(), Challenges.timeLeft(false),
                opened(id), total(), openedToday(id), points(id), mine, rank.size(), top, ch);
        if (full) {
            msg.full = true;
            for (TopReward r : config.topRewards) {
                msg.rewards.add(new fr.fallenlegion.net.S2CEvent.Reward(r.label, r.icon == null ? "" : r.icon, r.lines()));
            }
            for (StreakDefs.Def d : StreakDefs.ALL) {
                if (d.source() != null && d.source().startsWith("Event de Noël")) {
                    msg.streaks.add(new fr.fallenlegion.net.S2CEvent.Reward(d.name(), d.icon(), List.of(d.desc(), d.source())));
                }
            }
            for (fr.fallenlegion.net.S2CCrates.Case c : CaseBridge.build(p, false).cases) {
                if (c.id().equalsIgnoreCase(config.crateId)) {
                    msg.loots.addAll(c.loots());
                }
            }
            msg.pointRules = List.of("Case du calendrier : " + config.pointsCalendar, "Défi de Noël : " + config.pointsChallenge,
                    "Parcours (1 fois par jour) : " + config.pointsParkour, "Victoire : " + config.pointsWin,
                    "Partie terminée : " + config.pointsMatch, "Kill : " + config.pointsKill);
        }
        fr.fallenlegion.net.FlNetwork.sendTo(p, msg);
    }

    // ------------------------------------------------------------------ stockage

    public static synchronized void loadData(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion").resolve("noel.json");
        data = new Data();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Data d = Json.GSON.fromJson(r, Data.class);
                if (d != null) {
                    data = d;
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] noel.json illisible", e);
            }
        }
        if (data.opened == null) {
            data.opened = new HashMap<>();
        }
        if (data.lastDay == null) {
            data.lastDay = new HashMap<>();
        }
        if (data.days == null) {
            data.days = new HashMap<>();
        }
        // Ancien format (nombre de cases ouvertes a la suite) : les n premieres cases.
        for (Map.Entry<String, Integer> e : data.opened.entrySet()) {
            if (!data.days.containsKey(e.getKey())) {
                List<Integer> l = new ArrayList<>();
                for (int i = 0; i < e.getValue(); i++) {
                    l.add(i);
                }
                data.days.put(e.getKey(), l);
                dirty = true;
            }
        }
        if (data.parkour == null) {
            data.parkour = new HashMap<>();
        }
        if (data.names == null) {
            data.names = new HashMap<>();
        }
        if (data.parkourPoints == null) {
            data.parkourPoints = new java.util.HashSet<>();
        }
        if (data.pendingTop == null) {
            data.pendingTop = new HashMap<>();
        }
        if (data.finalTop == null) {
            data.finalTop = new ArrayList<>();
        }
        if (data.points == null) {
            data.points = new HashMap<>();
        }
        if (!data.pointsInit) {
            // Premier lancement du classement : cases deja ouvertes et parcours deja fait comptent.
            data.pointsInit = true;
            for (Map.Entry<String, Integer> e : data.opened.entrySet()) {
                data.points.merge(e.getKey(), e.getValue() * config.pointsCalendar, Integer::sum);
            }
            for (String k : data.parkour.keySet()) {
                data.points.merge(k, config.pointsParkour, Integer::sum);
                data.parkourPoints.add(k);
            }
            dirty = true;
        }
    }

    public static synchronized void saveIfDirty() {
        if (!dirty || file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("noel.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(data, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (Exception e) {
            FallenLegion.LOGGER.error("[FallenLegion] sauvegarde de noel.json impossible", e);
        }
    }
}
