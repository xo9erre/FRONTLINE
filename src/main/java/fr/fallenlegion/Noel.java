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
 * Calendrier de l'Avent : une case par jour, ouverte par le joueur dans le menu /noel (le n-ieme
 * jour d'ouverture donne le n-ieme cadeau, un retard ne fait donc rien perdre). Le dernier cadeau est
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
        public String end = "2027-01-06";
        public String timezone = "Europe/Paris";
        public String crateId = "noel";
        public List<Gift> gifts = new ArrayList<>(defaults());
        /** Arrivee du parcours du spawn de Noel "x y z" (overworld) ; vide = pas de recompense. */
        public String parkourEnd = "2938 124 3011";
        public int parkourXp = 500;
        /** Caisse en plus a l'arrivee ; vide = aucune. */
        public String parkourCrate = "";
    }

    private static List<Gift> defaults() {
        List<Gift> g = new ArrayList<>();
        for (int day = 1; day <= 21; day++) {
            if (day == 21) {
                g.add(new Gift("Fond animé « Chute de neige » (exclusif)", 3000, "noel", "anim:neige"));
            } else if (day % 7 == 0) {
                g.add(new Gift("Caisse Prototype", 1500, "prototype", ""));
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
        /** uuid -> dernier jour ouvert (yyyy-mm-dd). */
        public Map<String, String> lastDay = new HashMap<>();
        /** uuid -> dernier jour ou le parcours a ete recompense. */
        public Map<String, String> parkour = new HashMap<>();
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
        return data.opened.getOrDefault(id.toString(), 0);
    }

    public static synchronized boolean openedToday(UUID id) {
        return today().toString().equals(data.lastDay.get(id.toString()));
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
        Chat.send(p, Chat.Tag.NOEL, Chat.text("Parcours de Noël terminé ! ").append(Chat.hl(Chat.Tag.NOEL, "+" + config.parkourXp + " XP"))
                .append(Chat.text(" (une fois par jour)")));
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
        if (today.equals(data.lastDay.get(key))) {
            return -1;
        }
        int n = data.opened.getOrDefault(key, 0);
        if (n >= config.gifts.size()) {
            return -1;
        }
        data.lastDay.put(key, today);
        dirty = true;
        Gift g = config.gifts.get(n);
        data.opened.put(key, n + 1);
        boolean last = n + 1 == config.gifts.size();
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

    /** Une fois par jour et par joueur : la case du jour attend. */
    private static void remind(ServerPlayer p) {
        String key = p.getUUID().toString();
        String today = today().toString();
        synchronized (Noel.class) {
            if (today.equals(data.lastDay.get(key)) || data.opened.getOrDefault(key, 0) >= config.gifts.size()
                    || !reminded.add(key + "|" + today)) {
                return;
            }
        }
        int n = opened(p.getUUID());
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
            rows.add(new fr.fallenlegion.net.S2CNoel.Row(g.label == null || g.label.isBlank() ? "Cadeau" : g.label, icon(g, ra), details(g)));
        }
        boolean parkourDone;
        synchronized (Noel.class) {
            parkourDone = today().toString().equals(data.parkour.get(id.toString()));
        }
        fr.fallenlegion.net.FlNetwork.sendTo(p, new fr.fallenlegion.net.S2CNoel(open, active(), opened(id), openedToday(id),
                daysLeft(), parkourDone, config.parkourXp, revealed, rows));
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
        int n = opened(id);
        for (int i = 0; i < config.gifts.size(); i++) {
            Gift g = config.gifts.get(i);
            out.add((i < n ? "✔ " : i == n ? "▶ " : "· ") + "Case " + (i + 1) + " : " + g.label);
        }
        return out;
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
        if (data.parkour == null) {
            data.parkour = new HashMap<>();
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
