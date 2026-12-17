package fr.fallenlegion;

import com.codmatchmaking.weapon.WeaponCategory;
import com.codmatchmaking.weapon.WeaponDefinition;
import com.codmatchmaking.weapon.WeaponRegistry;
import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.core.xp.XpSources;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Quetes speciales (config/fallenlegion/quests.json) : invisibles tant qu'elles ne sont pas
 * decouvertes. Chaque quete a un declencheur cache ("reveal") ; une fois decouverte, elle apparait
 * dans l'onglet DEFIS avec son objectif. Recompenses : motifs / materiaux d'armure (trims),
 * armures prestige lrarmor (4 pieces, reservees : invisibles dans les loadouts tant qu'on ne les
 * a pas gagnees), XP et commandes.
 *
 * <p>Compteurs : le declencheur compte depuis l'ajout de la quete, l'objectif depuis la decouverte.
 * Declencheurs a seuil (LEVEL, RANK, REFERRALS) : verifies a la connexion et a chaque evenement.
 */
public final class Quests {
    private Quests() {
    }

    public enum Trigger {
        KILLS("kills"),
        KNIFE_KILLS("kills au couteau"),
        EXPLOSIVE_KILLS("kills à l'explosif"),
        LONG_KILLS("kills à plus de 40 blocs"),
        RANKED_KILLS("kills en ranked"),
        MATCHES("parties terminées"),
        WINS("victoires"),
        BR_WINS("Top 1 en Battle Royale"),
        INFECTED_SURVIVE("survies en Infecté"),
        INFECTED_KILLS("contaminations en Infecté"),
        CAMOS("camos débloqués"),
        DEATHS("morts en partie"),
        NIGHT_MATCHES("parties terminées entre minuit et 5 h"),
        CRATES("caisses ouvertes"),
        // A seuil (etat du joueur) :
        LEVEL("niveau"),
        RANK("palier ranked"),
        REFERRALS("filleuls validés");

        public final String label;

        Trigger(String label) {
            this.label = label;
        }

        boolean threshold() {
            return this == LEVEL || this == RANK || this == REFERRALS;
        }

        static Trigger of(Challenges.Type t) {
            try {
                return valueOf(t.name());
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    public static class Goal {
        public Trigger type;
        public int target = 1;

        public Goal() {
        }

        Goal(Trigger type, int target) {
            this.type = type;
            this.target = target;
        }
    }

    public static class Def {
        public String id;
        public String name;
        /** Texte de l'objectif ; vide = "<target> <type>". */
        public String description = "";
        /** Phrase affichee a la decouverte (indice de ce qui l'a declenchee). */
        public String flavor = "";
        public Goal reveal;
        public Goal objective;
        /** "pattern:silence", "material:netherite"... */
        public List<String> trims = new ArrayList<>();
        /** Tenue lrarmor complete, ex. "lrarmor:medical" (casque, plastron, pantalon, bottes). */
        public String armor = "";
        /** Nom affiche de la tenue. */
        public String armorName = "";
        /** Armes reservees a cette quete (ids TaCZ "gat:xxx" ou objets) : invisibles tant qu'on ne les a pas. */
        public List<String> weapons = new ArrayList<>();
        public int xp;
        public List<String> commands = new ArrayList<>();
        /** Objet d'icone dans le menu. */
        public String icon = "minecraft:paper";

        public Def() {
        }

        Def(String id, String name, Goal reveal, Goal objective, String icon) {
            this.id = id;
            this.name = name;
            this.reveal = reveal;
            this.objective = objective;
            this.icon = icon;
        }

        Def trim(String key) {
            trims.add(key);
            return this;
        }

        Def armor(String suit, String label) {
            armor = suit;
            armorName = label;
            return this;
        }

        Def weapon(String id) {
            weapons.add(id);
            return this;
        }

        Def xp(int n) {
            xp = n;
            return this;
        }

        Def text(String desc, String flav) {
            description = desc;
            flavor = flav;
            return this;
        }

        public String objectiveText() {
            if (description != null && !description.isBlank()) {
                return description;
            }
            return objective == null || objective.type == null ? "?" : objective.target + " " + objective.type.label;
        }

        public String rewardText() {
            List<String> parts = new ArrayList<>();
            if (armor != null && !armor.isBlank()) {
                parts.add("Armure prestige " + (armorName == null || armorName.isBlank() ? armor : armorName));
            }
            for (String w : weapons) {
                parts.add("Arme " + UnlockManager.displayName(w));
            }
            for (String t : trims) {
                parts.add(Trims.label(t));
            }
            if (xp > 0) {
                parts.add(xp + " XP");
            }
            return String.join(" + ", parts);
        }
    }

    public static class Config {
        public boolean enabled = true;
        public String timezone = "Europe/Paris";
        public List<Def> quests = new ArrayList<>(List.of(
                new Def("silence", "Le Silence", new Goal(Trigger.CAMOS, 10), new Goal(Trigger.KNIFE_KILLS, 100), "minecraft:silence_armor_trim_smithing_template")
                        .text("100 kills au couteau", "Dix camos... Les armes parlent. Fais-les taire.")
                        .trim("pattern:silence").xp(3000),
                new Def("oiseau_nuit", "Oiseau de nuit", new Goal(Trigger.NIGHT_MATCHES, 1), new Goal(Trigger.NIGHT_MATCHES, 15), "minecraft:phantom_membrane")
                        .text("Termine 15 parties entre minuit et 5 h", "Tu joues quand les autres dorment.")
                        .armor("lrarmor:joker", "Joker").xp(2500),
                new Def("increvable", "Increvable", new Goal(Trigger.DEATHS, 150), new Goal(Trigger.WINS, 40), "minecraft:totem_of_undying")
                        .text("Remporte 40 victoires", "150 morts et tu reviens toujours.")
                        .armor("lrarmor:medical", "Médic").xp(2500),
                new Def("survivant", "Patient zéro", new Goal(Trigger.INFECTED_SURVIVE, 1), new Goal(Trigger.INFECTED_SURVIVE, 20), "minecraft:rotten_flesh")
                        .text("Survis 20 fois en Infecté", "Tu as survécu à l'infection. Une fois.")
                        .armor("lrarmor:chemical_protective", "Protection chimique").xp(2000),
                new Def("contagion", "Contagion", new Goal(Trigger.INFECTED_KILLS, 10), new Goal(Trigger.INFECTED_KILLS, 150), "minecraft:fermented_spider_eye")
                        .text("150 contaminations en Infecté", "La horde grandit avec toi.")
                        .armor("lrarmor:armored_chemical", "Chimique blindée").xp(2000),
                new Def("federal", "Agent fédéral", new Goal(Trigger.RANK, 3), new Goal(Trigger.RANKED_KILLS, 300), "minecraft:iron_bars")
                        .text("300 kills en ranked", "Argent atteint. Le bureau t'a repéré.")
                        .armor("lrarmor:dea_armed", "DEA").xp(3000),
                new Def("dernier", "Dernier debout", new Goal(Trigger.BR_WINS, 1), new Goal(Trigger.BR_WINS, 5), "minecraft:golden_apple")
                        .text("5 Top 1 en Battle Royale", "Un seul survivant. Toi.")
                        .armor("lrarmor:atf", "ATF").trim("pattern:shaper").xp(3000),
                new Def("veteran", "Vétéran", new Goal(Trigger.LEVEL, 50), new Goal(Trigger.MATCHES, 250), "minecraft:netherite_ingot")
                        .text("Termine 250 parties", "Niveau 50. Il est temps de prouver ta loyauté.")
                        .armor("lrarmor:irs", "IRS").trim("material:netherite").xp(3000),
                new Def("lynx", "Œil de lynx", new Goal(Trigger.LONG_KILLS, 10), new Goal(Trigger.LONG_KILLS, 150), "minecraft:spyglass")
                        .text("150 kills à plus de 40 blocs", "Dix cibles abattues de très loin.")
                        .trim("pattern:eye").xp(2500),
                new Def("demolition", "Démolisseur", new Goal(Trigger.EXPLOSIVE_KILLS, 25), new Goal(Trigger.EXPLOSIVE_KILLS, 250), "minecraft:tnt")
                        .text("250 kills à l'explosif", "Tout ce qui explose t'appartient.")
                        .trim("material:diamond").xp(2500),
                new Def("collectionneur", "Collectionneur", new Goal(Trigger.CRATES, 25), new Goal(Trigger.CRATES, 100), "minecraft:chest")
                        .text("Ouvre 100 caisses", "25 caisses ouvertes. Tu ne t'arrêteras pas là.")
                        .armor("lrarmor:fbi", "FBI").xp(2000)));
    }

    public static class PlayerData {
        public Map<String, Integer> reveal = new HashMap<>();
        public Map<String, Integer> progress = new HashMap<>();
        public Set<String> revealed = new LinkedHashSet<>();
        public Set<String> done = new LinkedHashSet<>();
    }

    public static class Store {
        public Map<String, PlayerData> players = new HashMap<>();
    }

    /** Ligne de l'onglet DEFIS. */
    public record Row(String name, String objective, String reward, String icon, int progress, int target, boolean done) {
    }

    private static Config cfg = new Config();
    private static Store store;
    private static boolean dirty;

    public static void load() {
        cfg = Json.load("quests.json", Config.class, Config::new);
        if (cfg.quests == null) {
            cfg.quests = new ArrayList<>();
        }
        cfg.quests.removeIf(d -> d == null || d.id == null || d.reveal == null || d.objective == null
                || d.reveal.type == null || d.objective.type == null);
    }

    public static Config config() {
        return cfg;
    }

    private static synchronized Store store() {
        if (store == null) {
            store = Json.load("quests-data.json", Store.class, Store::new);
            if (store.players == null) {
                store.players = new HashMap<>();
            }
        }
        return store;
    }

    private static PlayerData data(UUID uuid) {
        PlayerData d = store().players.computeIfAbsent(uuid.toString(), k -> new PlayerData());
        if (d.reveal == null) {
            d.reveal = new HashMap<>();
        }
        if (d.progress == null) {
            d.progress = new HashMap<>();
        }
        if (d.revealed == null) {
            d.revealed = new LinkedHashSet<>();
        }
        if (d.done == null) {
            d.done = new LinkedHashSet<>();
        }
        return d;
    }

    public static synchronized void saveIfDirty() {
        if (dirty && store != null) {
            Json.save("quests-data.json", store);
            dirty = false;
        }
    }

    // ------------------------------------------------------------------ armures prestige

    private static final String[] PIECES = {"_helmet", "_chestplate", "_leggings", "_boots"};

    public static List<String> armorPieces(String suit) {
        List<String> out = new ArrayList<>();
        if (suit == null || suit.isBlank()) {
            return out;
        }
        for (String p : PIECES) {
            out.add(suit + p);
        }
        return out;
    }

    /** Toutes les pieces d'armure prestige des quetes. */
    public static List<String> prestigePieces() {
        List<String> out = new ArrayList<>();
        for (Def d : cfg.quests) {
            out.addAll(armorPieces(d.armor));
        }
        return out;
    }

    /**
     * Au demarrage : met les pieces prestige dans le catalogue codmatchmaking (niveau 0) et les
     * marque "recompense" (seule la possession les debloque, invisibles sinon).
     */
    public static void onServerStarted(MinecraftServer server) {
        List<String> ids = new ArrayList<>();
        WeaponRegistry reg = WeaponRegistry.getInstance();
        boolean changed = false;
        for (String id : prestigePieces()) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null || !ForgeRegistries.ITEMS.containsKey(rl)) {
                FallenLegion.LOGGER.warn("[FallenLegion] Quetes : armure inconnue {}", id);
                continue;
            }
            ids.add(id);
            WeaponDefinition def = reg.getWeapon(id);
            if (def == null) {
                String name = new ItemStack(ForgeRegistries.ITEMS.getValue(rl)).getHoverName().getString();
                reg.registerWeapon(id, name, 0, WeaponCategory.ARMOR);
                changed = true;
            }
        }
        if (changed) {
            reg.save();
        }
        for (Def d : cfg.quests) {
            for (String w : d.weapons) {
                if (reg.getWeapon(w) == null) {
                    FallenLegion.LOGGER.warn("[FallenLegion] Quete {} : arme absente du catalogue {}", d.id, w);
                }
                ids.add(w);
            }
        }
        if (!ids.isEmpty()) {
            UnlockManager.addRewardsForced(ids);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            checkThresholds(p);
        }
    }

    // ------------------------------------------------------------------ evenements

    public static void onChallenge(ServerPlayer player, Challenges.Type type, int amount) {
        Trigger t = Trigger.of(type);
        if (t != null) {
            event(player, t, amount);
        }
    }

    /** Fin de partie : compte les parties de nuit. */
    public static void onMatchFinished(ServerPlayer player) {
        int h = ZonedDateTime.now(zone()).getHour();
        if (h < 5) {
            event(player, Trigger.NIGHT_MATCHES, 1);
        }
    }

    private static ZoneId zone() {
        try {
            return ZoneId.of(cfg.timezone);
        } catch (Exception e) {
            return ZoneId.of("Europe/Paris");
        }
    }

    public static synchronized void event(ServerPlayer player, Trigger type, int amount) {
        if (player == null || !cfg.enabled || amount <= 0) {
            return;
        }
        PlayerData pd = data(player.getUUID());
        for (Def d : cfg.quests) {
            if (pd.done.contains(d.id)) {
                continue;
            }
            if (!pd.revealed.contains(d.id)) {
                if (d.reveal.type == type && !type.threshold()) {
                    int now = Math.min(d.reveal.target, pd.reveal.getOrDefault(d.id, 0) + amount);
                    pd.reveal.put(d.id, now);
                    dirty = true;
                    if (now >= d.reveal.target) {
                        reveal(player, pd, d);
                    }
                }
                // Une quete decouverte a l'instant ne compte pas l'evenement qui l'a revelee.
                continue;
            }
            if (d.objective.type == type && !type.threshold()) {
                int before = pd.progress.getOrDefault(d.id, 0);
                int now = Math.min(d.objective.target, before + amount);
                pd.progress.put(d.id, now);
                dirty = true;
                if (now >= d.objective.target) {
                    complete(player, pd, d);
                } else if (milestone(before, now, d.objective.target)) {
                    Chat.bar(player, Chat.Tag.QUETE, Chat.text(d.name + " : ").append(Chat.hl(Chat.Tag.QUETE, now + "/" + d.objective.target)));
                }
            }
        }
        checkThresholds(player);
    }

    /** Affiche la progression a chaque dixieme (evite de spammer la barre d'action). */
    private static boolean milestone(int before, int now, int target) {
        int step = Math.max(1, target / 10);
        return before / step != now / step;
    }

    private static int stateValue(ServerPlayer p, Trigger t) {
        return switch (t) {
            case LEVEL -> XpSources.level(p.getUUID());
            case RANK -> Ranks.held(p.getUUID());
            case REFERRALS -> Referrals.validated(p.getUUID());
            default -> -1;
        };
    }

    /** Declencheurs / objectifs a seuil (niveau, palier ranked, filleuls). */
    public static synchronized void checkThresholds(ServerPlayer player) {
        if (player == null || !cfg.enabled) {
            return;
        }
        PlayerData pd = data(player.getUUID());
        for (Def d : cfg.quests) {
            if (pd.done.contains(d.id)) {
                continue;
            }
            if (!pd.revealed.contains(d.id)) {
                if (d.reveal.type.threshold() && stateValue(player, d.reveal.type) >= d.reveal.target) {
                    reveal(player, pd, d);
                }
                continue;
            }
            if (d.objective.type.threshold()) {
                int v = Math.max(0, stateValue(player, d.objective.type));
                if (pd.progress.getOrDefault(d.id, -1) != Math.min(v, d.objective.target)) {
                    pd.progress.put(d.id, Math.min(v, d.objective.target));
                    dirty = true;
                }
                if (v >= d.objective.target) {
                    complete(player, pd, d);
                }
            }
        }
    }

    private static void reveal(ServerPlayer player, PlayerData pd, Def d) {
        if (!pd.revealed.add(d.id)) {
            return;
        }
        dirty = true;
        Chat.send(player, Chat.Tag.QUETE, Chat.text("Quête spéciale découverte : ").append(Chat.hl(Chat.Tag.QUETE, d.name)));
        if (d.flavor != null && !d.flavor.isBlank()) {
            Chat.send(player, Chat.Tag.QUETE, Chat.muted("« " + d.flavor + " »"));
        }
        Chat.send(player, Chat.Tag.QUETE, Chat.text("Objectif : " + d.objectiveText() + "  ·  ").append(Chat.hl(Chat.Tag.QUETE, d.rewardText())));
        Chat.send(player, Chat.Tag.QUETE, Chat.muted("Suivi : menu DÉFIS."));
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDER_EYE_DEATH, SoundSource.PLAYERS, 0.8F, 0.7F);
    }

    private static void complete(ServerPlayer player, PlayerData pd, Def d) {
        if (!pd.done.add(d.id)) {
            return;
        }
        dirty = true;
        Chat.send(player, Chat.Tag.QUETE, Chat.text("Quête spéciale accomplie : ").append(Chat.hl(Chat.Tag.QUETE, d.name)));
        giveRewards(player, d);
        Chat.broadcast(player.getServer(), Chat.Tag.QUETE, Chat.text(player.getName().getString() + " a accompli une quête spéciale : ")
                .append(Chat.hl(Chat.Tag.QUETE, d.name)));
        player.level().playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1F, 1F);
    }

    private static void giveRewards(ServerPlayer player, Def d) {
        List<String> pieces = armorPieces(d.armor);
        if (!pieces.isEmpty()) {
            UnlockManager.addRewardsForced(pieces);
            for (String id : pieces) {
                UnlockManager.grantForced(player, id);
            }
            Chat.send(player, Chat.Tag.DEBLOCAGE, Chat.text("Armure prestige : ").append(Chat.hl(Chat.Tag.DEBLOCAGE,
                    d.armorName == null || d.armorName.isBlank() ? d.armor : d.armorName)).append(Chat.text(" (4 pièces, dans tes loadouts)")));
        }
        if (!d.weapons.isEmpty()) {
            UnlockManager.addRewardsForced(d.weapons);
            for (String w : d.weapons) {
                UnlockManager.grantForced(player, w);
                Chat.send(player, Chat.Tag.DEBLOCAGE, Chat.text("Arme de quête : ").append(Chat.hl(Chat.Tag.DEBLOCAGE, UnlockManager.displayName(w))));
            }
        }
        for (String t : d.trims) {
            if (Trims.entry(t) != null) {
                Trims.give(player, t, true);
            } else {
                FallenLegion.LOGGER.warn("[FallenLegion] Quete {} : trim inconnu {}", d.id, t);
            }
        }
        Grants.xp(player, d.xp);
        Grants.commands(player.getServer(), d.commands, player.getName().getString(), Map.of());
    }

    // ------------------------------------------------------------------ affichage / admin

    public static synchronized List<Row> rows(UUID uuid) {
        PlayerData pd = data(uuid);
        List<Row> out = new ArrayList<>();
        for (Def d : cfg.quests) {
            if (!pd.revealed.contains(d.id) && !pd.done.contains(d.id)) {
                continue;
            }
            boolean done = pd.done.contains(d.id);
            int prog = done ? d.objective.target : pd.progress.getOrDefault(d.id, 0);
            out.add(new Row(d.name, d.objectiveText(), d.rewardText(), d.icon == null ? "" : d.icon, prog, d.objective.target, done));
        }
        return out;
    }

    public static int total() {
        return cfg.enabled ? cfg.quests.size() : 0;
    }

    public static Def def(String id) {
        for (Def d : cfg.quests) {
            if (d.id.equalsIgnoreCase(id)) {
                return d;
            }
        }
        return null;
    }

    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Def d : cfg.quests) {
            out.add(d.id);
        }
        return out;
    }

    /** Admin : revele / termine / remet a zero une quete. */
    public static synchronized String admin(ServerPlayer p, String action, Def d) {
        PlayerData pd = data(p.getUUID());
        switch (action.toLowerCase(Locale.ROOT)) {
            case "reveler" -> reveal(p, pd, d);
            case "terminer" -> {
                pd.revealed.add(d.id);
                complete(p, pd, d);
            }
            case "reset" -> {
                pd.revealed.remove(d.id);
                pd.done.remove(d.id);
                pd.progress.remove(d.id);
                pd.reveal.remove(d.id);
                dirty = true;
            }
            default -> {
                return "Action inconnue : " + action;
            }
        }
        dirty = true;
        saveIfDirty();
        return d.name + " : " + action + " pour " + p.getName().getString();
    }

    public static synchronized String status(UUID uuid) {
        PlayerData pd = data(uuid);
        Map<String, String> m = new LinkedHashMap<>();
        for (Def d : cfg.quests) {
            String s = pd.done.contains(d.id) ? "FAITE"
                    : pd.revealed.contains(d.id) ? pd.progress.getOrDefault(d.id, 0) + "/" + d.objective.target
                    : "cachée (" + pd.reveal.getOrDefault(d.id, 0) + "/" + d.reveal.target + " " + d.reveal.type.name() + ")";
            m.put(d.id, s);
        }
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append("\n ").append(k).append(" : ").append(v));
        return sb.toString();
    }
}
