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
 * decouvertes. Une quete se decouvre quand TOUS ses prerequis sont remplis : quetes a terminer
 * avant ("requires") et declencheurs caches ("reveal"). Elle apparait alors dans l'onglet DEFIS
 * avec ses objectifs ("objectives", tous necessaires).
 *
 * <p>Recompenses : motifs / materiaux d'armure (trims), tenues lrarmor prestige et armes
 * reservees (invisibles dans les loadouts tant qu'on ne les a pas gagnees), XP, commandes.
 *
 * <p>Compteurs : un declencheur compte depuis l'ajout de la quete, un objectif depuis la
 * decouverte. Les conditions a seuil (LEVEL, RANK, REFERRALS) lisent l'etat du joueur.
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
        STREAKS("séries de kills déclenchées"),
        COOP_WAVES("vagues nettoyées en Survie"),
        COOP_KILLS("monstres tués en Survie"),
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
        /** Texte affiche ; vide = "<target> <type>". */
        public String label = "";

        public Goal() {
        }

        Goal(Trigger type, int target) {
            this.type = type;
            this.target = target;
        }

        Goal(Trigger type, int target, String label) {
            this(type, target);
            this.label = label;
        }

        public String text() {
            if (label != null && !label.isBlank()) {
                return label;
            }
            return switch (type) {
                case LEVEL -> "Atteindre le niveau " + target;
                case RANK -> "Atteindre " + BrConfig.get().rankName(target);
                case REFERRALS -> target + " " + type.label;
                default -> target + " " + type.label;
            };
        }
    }

    private static Goal g(Trigger t, int n) {
        return new Goal(t, n);
    }

    public static class Def {
        public String id;
        public String name;
        /** Phrase affichee a la decouverte (indice de ce qui l'a declenchee). */
        public String flavor = "";
        /** Quete difficile (bandeau rouge dans le menu). */
        public boolean hard;
        /** Visible des le depart dans le menu (verrouillee + conditions) au lieu d'etre secrete. */
        public boolean visible;
        /** Quetes a avoir terminees avant de pouvoir decouvrir celle-ci. */
        public List<String> requires = new ArrayList<>();
        /** Declencheurs caches, tous necessaires. */
        public List<Goal> reveal = new ArrayList<>();
        /** Objectifs affiches, tous necessaires. */
        public List<Goal> objectives = new ArrayList<>();
        /** "pattern:silence", "material:netherite"... */
        public List<String> trims = new ArrayList<>();
        /** Tenue lrarmor complete, ex. "lrarmor:medical" (casque, plastron, pantalon, bottes). */
        public String armor = "";
        public String armorName = "";
        /** Armes reservees a cette quete : invisibles dans les loadouts tant qu'on ne les a pas. */
        public List<String> weapons = new ArrayList<>();
        /** Series de kills debloquees (ids de StreakDefs, ex. "balise"). */
        public List<String> streaks = new ArrayList<>();
        public int xp;
        public List<String> commands = new ArrayList<>();
        /** Texte de recompense des commandes (ex. "Caisse Arsenal") ; vide = rien d'affiche. */
        public String commandsLabel = "";
        /** Objet d'icone dans le menu. */
        public String icon = "minecraft:paper";

        public Def() {
        }

        Def(String id, String name, String icon, String flavor) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.flavor = flavor;
        }

        Def shown() {
            visible = true;
            return this;
        }

        Def after(String... ids) {
            requires.addAll(List.of(ids));
            return this;
        }

        Def when(Goal... gs) {
            reveal.addAll(List.of(gs));
            return this;
        }

        Def goal(Goal... gs) {
            objectives.addAll(List.of(gs));
            return this;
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
            hard = true;
            return this;
        }

        Def streak(String id) {
            streaks.add(id);
            return this;
        }

        Def cmd(String c, String label) {
            commands.add(c);
            commandsLabel = label;
            return this;
        }

        Def xp(int n) {
            xp = n;
            return this;
        }

        public String rewardText() {
            List<String> parts = new ArrayList<>();
            for (String w : weapons) {
                parts.add("Arme " + UnlockManager.displayName(w));
            }
            if (armor != null && !armor.isBlank()) {
                parts.add("Armure prestige " + (armorName == null || armorName.isBlank() ? armor : armorName));
            }
            for (String t : trims) {
                parts.add(Trims.label(t));
            }
            if (streaks != null) {
                for (String id : streaks) {
                    StreakDefs.Def sd = StreakDefs.get(id);
                    parts.add("Série " + (sd == null ? id : sd.name()));
                }
            }
            if (commandsLabel != null && !commandsLabel.isBlank()) {
                parts.add(commandsLabel);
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
        /**
         * Niveaux du catalogue codmatchmaking imposes au demarrage. Une arme listee ici redevient
         * une arme de progression (retiree des recompenses). Par defaut, la SCAR-H Daffa's reste au
         * niveau 31 ; la SCAR-H TaCZ est l'arme de la quete "Force de frappe".
         */
        public Map<String, Integer> catalogLevels = new LinkedHashMap<>(Map.of("daffas_arsenal:scarhahaha", 31));
        public List<Def> quests = new ArrayList<>(List.of(
                // Premier soir : trois quetes simples puis une recompense, pour accrocher les nouveaux.
                new Def("premiers_pas", "Premiers pas", "minecraft:leather_boots", "Bienvenue dans la Légion. Termine ta première partie.").shown()
                        .goal(new Goal(Trigger.MATCHES, 1, "Terminer 1 partie")).xp(500),
                new Def("premiere_serie", "Première série", "minecraft:blaze_powder", "Enchaîne les kills sans mourir : ta série se déclenche toute seule.").shown()
                        .goal(new Goal(Trigger.STREAKS, 1, "Déclencher 1 série de kills")).xp(750),
                new Def("premiere_caisse", "Ouvre-la", "minecraft:chest", "Ta caisse du jour t'attend dans le menu CAISSES.").shown()
                        .goal(new Goal(Trigger.CRATES, 1, "Ouvrir 1 caisse")).xp(500),
                new Def("recrue", "Recrue confirmée", "minecraft:iron_helmet", "Tu connais la maison. Montre que tu sais gagner.").shown()
                        .after("premiers_pas", "premiere_serie", "premiere_caisse")
                        .goal(new Goal(Trigger.MATCHES, 5, "Terminer 5 parties"), new Goal(Trigger.WINS, 1, "Gagner 1 partie"))
                        .cmd("tdmcase give {player} arsenal", "Caisse Arsenal").xp(1500),
                new Def("rempart", "Le Rempart", "minecraft:shield", "Les vagues se brisent sur toi.").shown()
                        .when(g(Trigger.COOP_WAVES, 1)).goal(g(Trigger.COOP_WAVES, 30))
                        .cmd("tdmcase give {player} arsenal", "Caisse Arsenal").xp(2000),
                new Def("exterminateur", "Exterminateur", "minecraft:zombie_head", "Il en reste toujours un. Plus maintenant.").shown()
                        .after("rempart").goal(g(Trigger.COOP_KILLS, 500))
                        .cmd("tdmcase give {player} prototype", "Caisse Prototype").xp(3000),
                new Def("silence", "Le Silence", "minecraft:silence_armor_trim_smithing_template", "Dix camos... Les armes parlent. Fais-les taire.")
                        .when(g(Trigger.CAMOS, 10)).goal(g(Trigger.KNIFE_KILLS, 100))
                        .trim("pattern:silence").xp(3000),
                new Def("oiseau_nuit", "Oiseau de nuit", "minecraft:phantom_membrane", "Tu joues quand les autres dorment.")
                        .when(g(Trigger.NIGHT_MATCHES, 1)).goal(g(Trigger.NIGHT_MATCHES, 15))
                        .armor("lrarmor:joker", "Joker").xp(2500),
                new Def("increvable", "Increvable", "minecraft:totem_of_undying", "150 morts et tu reviens toujours.")
                        .when(g(Trigger.DEATHS, 150)).goal(g(Trigger.WINS, 40))
                        .armor("lrarmor:medical", "Médic").xp(2500),
                new Def("survivant", "Patient zéro", "minecraft:rotten_flesh", "Tu as survécu à l'infection. Une fois.").shown()
                        .when(g(Trigger.INFECTED_SURVIVE, 1)).goal(g(Trigger.INFECTED_SURVIVE, 20))
                        .armor("lrarmor:chemical_protective", "Protection chimique").xp(2000),
                new Def("contagion", "Contagion", "minecraft:fermented_spider_eye", "La horde grandit avec toi.").shown()
                        .after("survivant").when(g(Trigger.INFECTED_KILLS, 10)).goal(g(Trigger.INFECTED_KILLS, 150))
                        .armor("lrarmor:armored_chemical", "Chimique blindée").xp(2000),
                new Def("federal", "Agent fédéral", "minecraft:iron_bars", "Argent atteint. Le bureau t'a repéré.").shown()
                        .when(g(Trigger.RANK, 3)).goal(g(Trigger.RANKED_KILLS, 300))
                        .armor("lrarmor:dea_armed", "DEA").xp(3000),
                new Def("dernier", "Dernier debout", "minecraft:golden_apple", "Un seul survivant. Toi.")
                        .when(g(Trigger.BR_WINS, 1)).goal(g(Trigger.BR_WINS, 5))
                        .armor("lrarmor:atf", "ATF").trim("pattern:shaper").xp(3000),
                new Def("veteran", "Vétéran", "minecraft:netherite_ingot", "Niveau 50. Il est temps de prouver ta loyauté.").shown()
                        .when(g(Trigger.LEVEL, 50)).goal(g(Trigger.MATCHES, 250))
                        .armor("lrarmor:irs", "IRS").trim("material:netherite").xp(3000),
                new Def("lynx", "Œil de lynx", "minecraft:spyglass", "Dix cibles abattues de très loin.")
                        .when(g(Trigger.LONG_KILLS, 10)).goal(g(Trigger.LONG_KILLS, 150))
                        .trim("pattern:eye").xp(2500),
                new Def("demolition", "Démolisseur", "minecraft:tnt", "Tout ce qui explose t'appartient.")
                        .when(g(Trigger.EXPLOSIVE_KILLS, 25)).goal(g(Trigger.EXPLOSIVE_KILLS, 250))
                        .trim("material:diamond").xp(2500),
                new Def("collectionneur", "Collectionneur", "minecraft:chest", "25 caisses ouvertes. Tu ne t'arrêteras pas là.").shown()
                        .when(g(Trigger.CRATES, 25)).goal(g(Trigger.CRATES, 100))
                        .armor("lrarmor:fbi", "FBI").xp(2000),
                // ---- Quetes difficiles : armes reservees (plusieurs prerequis, plusieurs objectifs)
                new Def("tireur_elite", "Tireur d'élite", "minecraft:spyglass", "Œil de lynx ne suffit plus. Prouve-le en ranked.").shown()
                        .after("lynx").when(g(Trigger.LONG_KILLS, 50), g(Trigger.RANK, 3))
                        .goal(g(Trigger.LONG_KILLS, 400), g(Trigger.RANKED_KILLS, 200), g(Trigger.WINS, 40))
                        .weapon("tacz:mrad").xp(5000),
                new Def("chasseur_primes", "Chasseur de primes", "minecraft:crossbow", "Niveau 40 et des cibles abattues de loin : on a du travail pour toi.").shown()
                        .when(g(Trigger.LEVEL, 40), g(Trigger.LONG_KILLS, 25))
                        .goal(g(Trigger.LONG_KILLS, 250), g(Trigger.KILLS, 1500), g(Trigger.MATCHES, 100))
                        .weapon("lradd:axmc").xp(5000),
                new Def("mur_plomb", "Mur de plomb", "minecraft:anvil", "Mille kills. Il te faut plus de munitions.").shown()
                        .when(g(Trigger.KILLS, 1000), g(Trigger.MATCHES, 100))
                        .goal(g(Trigger.KILLS, 2500), g(Trigger.WINS, 80), g(Trigger.RANKED_KILLS, 250))
                        .weapon("lradd:mg42").xp(5000),
                new Def("force_frappe", "Force de frappe", "minecraft:iron_sword", "Agent fédéral et rang Or : l'unité d'élite t'attend.").shown()
                        .after("federal").when(g(Trigger.RANK, 6))
                        .goal(g(Trigger.RANKED_KILLS, 600), g(Trigger.WINS, 60), g(Trigger.MATCHES, 150))
                        .weapon("tacz:scar_h").xp(5000),
                new Def("ralliement", "Point de ralliement", "minecraft:beacon", "Tu tiens la ligne partie après partie : pose ta balise.").shown()
                        .goal(g(Trigger.MATCHES, 100), g(Trigger.WINS, 25))
                        .streak("balise").xp(2000)));
        /**
         * Quetes par defaut deja proposees a ce serveur. Une quete par defaut absente de cette liste
         * est ajoutee au chargement (nouvelle quete d'une mise a jour), puis memorisee : une quete
         * supprimee a la main ne revient pas.
         */
        public List<String> offeredDefaults;
    }

    public static class PlayerData {
        /** "id#i" -> compteur du declencheur i. */
        public Map<String, Integer> reveal = new HashMap<>();
        /** "id#i" -> progression de l'objectif i. */
        public Map<String, Integer> progress = new HashMap<>();
        public Set<String> revealed = new LinkedHashSet<>();
        public Set<String> done = new LinkedHashSet<>();
    }

    public static class Store {
        public Map<String, PlayerData> players = new HashMap<>();
    }

    public record Objective(String text, int progress, int target) {
    }

    /** Ligne de l'onglet DEFIS. */
    public record Row(String name, String reward, String icon, boolean done, boolean hard, boolean locked, boolean secret, List<Objective> objectives) {
    }

    private static Config cfg = new Config();
    private static Store store;
    private static boolean dirty;

    /** Quetes par defaut ajoutees apres la premiere version : fusionnees dans un quests.json existant. */
    private static final List<String> NEW_DEFAULTS = List.of("ralliement", "premiers_pas", "premiere_serie", "premiere_caisse", "recrue", "rempart", "exterminateur");

    public static void load() {
        cfg = Json.load("quests.json", Config.class, Config::new);
        if (cfg.quests == null) {
            cfg.quests = new ArrayList<>();
        }
        if (cfg.catalogLevels == null) {
            cfg.catalogLevels = new LinkedHashMap<>();
        }
        List<Def> defaults = new Config().quests;
        boolean changed = false;
        if (cfg.offeredDefaults == null) {
            // Serveur d'avant la fusion : tout est considere comme deja propose, sauf les ajouts recents.
            cfg.offeredDefaults = new ArrayList<>();
            for (Def d : defaults) {
                if (!NEW_DEFAULTS.contains(d.id)) {
                    cfg.offeredDefaults.add(d.id);
                }
            }
            changed = true;
        }
        for (Def d : defaults) {
            if (cfg.offeredDefaults.contains(d.id)) {
                continue;
            }
            cfg.offeredDefaults.add(d.id);
            changed = true;
            if (cfg.quests.stream().noneMatch(q -> q != null && d.id.equals(q.id))) {
                // Meme place que dans la liste par defaut (les quetes de demarrage restent en tete).
                cfg.quests.add(Math.min(defaults.indexOf(d), cfg.quests.size()), d);
            }
        }
        if (changed) {
            Json.save("quests.json", cfg);
        }
        cfg.quests.removeIf(d -> d == null || d.id == null || d.objectives == null || d.objectives.isEmpty());
        for (Def d : cfg.quests) {
            if (d.reveal == null) {
                d.reveal = new ArrayList<>();
            }
            if (d.requires == null) {
                d.requires = new ArrayList<>();
            }
            if (d.trims == null) {
                d.trims = new ArrayList<>();
            }
            if (d.weapons == null) {
                d.weapons = new ArrayList<>();
            }
            if (d.streaks == null) {
                d.streaks = new ArrayList<>();
            }
            d.reveal.removeIf(x -> x == null || x.type == null);
            d.objectives.removeIf(x -> x == null || x.type == null);
        }
        cfg.quests.removeIf(d -> d.objectives.isEmpty());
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

    // ------------------------------------------------------------------ catalogue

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

    /**
     * Au demarrage : met les tenues prestige dans le catalogue codmatchmaking, marque tenues et
     * armes de quete "recompense" (seule la possession les debloque, invisibles sinon) et applique
     * {@code catalogLevels}.
     */
    public static void onServerStarted(MinecraftServer server) {
        List<String> ids = new ArrayList<>();
        WeaponRegistry reg = WeaponRegistry.getInstance();
        boolean changed = false;
        for (Def d : cfg.quests) {
            for (String id : armorPieces(d.armor)) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null || !ForgeRegistries.ITEMS.containsKey(rl)) {
                    FallenLegion.LOGGER.warn("[FallenLegion] Quetes : armure inconnue {}", id);
                    continue;
                }
                ids.add(id);
                if (reg.getWeapon(id) == null) {
                    String name = new ItemStack(ForgeRegistries.ITEMS.getValue(rl)).getHoverName().getString();
                    reg.registerWeapon(id, name, 0, WeaponCategory.ARMOR);
                    changed = true;
                }
            }
            for (String w : d.weapons) {
                if (reg.getWeapon(w) == null) {
                    reg.scanTaczWeapons();
                }
                if (reg.getWeapon(w) == null) {
                    FallenLegion.LOGGER.warn("[FallenLegion] Quete {} : arme absente du catalogue {}", d.id, w);
                }
                ids.add(w);
            }
        }
        for (Map.Entry<String, Integer> e : cfg.catalogLevels.entrySet()) {
            WeaponDefinition def = reg.getWeapon(e.getKey());
            if (def != null && e.getValue() != null && def.getUnlockLevel() != e.getValue() && !Rewards.isReward(def.getUnlockLevel())) {
                def.setUnlockLevel(e.getValue());
                changed = true;
            }
        }
        if (changed) {
            reg.save();
        }
        if (!ids.isEmpty()) {
            UnlockManager.addRewardsForced(ids);
        }
        for (String id : cfg.catalogLevels.keySet()) {
            if (!ids.contains(id)) {
                UnlockManager.removeReward(id);
            }
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            refresh(p);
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
        if (ZonedDateTime.now(zone()).getHour() < 5) {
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
        if (player == null || !cfg.enabled || amount <= 0 || type.threshold()) {
            return;
        }
        PlayerData pd = data(player.getUUID());
        for (Def d : cfg.quests) {
            if (pd.done.contains(d.id)) {
                continue;
            }
            boolean revealed = pd.revealed.contains(d.id);
            List<Goal> goals = revealed ? d.objectives : d.reveal;
            Map<String, Integer> counters = revealed ? pd.progress : pd.reveal;
            for (int i = 0; i < goals.size(); i++) {
                Goal goal = goals.get(i);
                if (goal.type != type) {
                    continue;
                }
                String key = d.id + "#" + i;
                int before = counters.getOrDefault(key, 0);
                if (before >= goal.target) {
                    continue;
                }
                int now = Math.min(goal.target, before + amount);
                counters.put(key, now);
                dirty = true;
                if (revealed && d.visible && now < goal.target && milestone(before, now, goal.target)) {
                    Chat.bar(player, Chat.Tag.QUETE, Chat.text(d.name + " · " + goal.text() + " : ")
                            .append(Chat.hl(Chat.Tag.QUETE, now + "/" + goal.target)));
                }
            }
        }
        refresh(player);
    }

    /** Affiche la progression a chaque dixieme (evite de spammer la barre d'action). */
    private static boolean milestone(int before, int now, int target) {
        int step = Math.max(1, target / 10);
        return before / step != now / step;
    }

    private static int stateValue(UUID uuid, Trigger t) {
        return switch (t) {
            case LEVEL -> XpSources.level(uuid);
            case RANK -> Ranks.held(uuid);
            case REFERRALS -> Referrals.validated(uuid);
            default -> -1;
        };
    }

    private static int value(UUID uuid, Map<String, Integer> counters, String key, Goal goal) {
        if (goal.type.threshold()) {
            return Math.max(0, Math.min(goal.target, stateValue(uuid, goal.type)));
        }
        return counters.getOrDefault(key, 0);
    }

    private static boolean met(UUID uuid, Map<String, Integer> counters, Def d, List<Goal> goals) {
        for (int i = 0; i < goals.size(); i++) {
            if (value(uuid, counters, d.id + "#" + i, goals.get(i)) < goals.get(i).target) {
                return false;
            }
        }
        return true;
    }

    /** Decouvre / termine tout ce qui peut l'etre (en chaine : une quete terminee peut en reveler une autre). */
    public static synchronized void refresh(ServerPlayer player) {
        if (player == null || !cfg.enabled) {
            return;
        }
        UUID uuid = player.getUUID();
        PlayerData pd = data(uuid);
        boolean again = true;
        for (int pass = 0; again && pass < 8; pass++) {
            again = false;
            for (Def d : cfg.quests) {
                if (pd.done.contains(d.id)) {
                    continue;
                }
                if (!pd.revealed.contains(d.id)) {
                    if (pd.done.containsAll(d.requires) && met(uuid, pd.reveal, d, d.reveal)) {
                        reveal(player, pd, d);
                        again = true;
                    }
                } else if (met(uuid, pd.progress, d, d.objectives)) {
                    complete(player, pd, d);
                    again = true;
                }
            }
        }
    }

    private static void reveal(ServerPlayer player, PlayerData pd, Def d) {
        if (!pd.revealed.add(d.id)) {
            return;
        }
        dirty = true;
        Chat.send(player, Chat.Tag.QUETE, Chat.text(d.visible ? (d.hard ? "Quête difficile débloquée : " : "Quête spéciale débloquée : ")
                : d.hard ? "Quête difficile découverte : " : "Quête spéciale découverte : ")
                .append(Chat.hl(Chat.Tag.QUETE, d.name)));
        if (d.flavor != null && !d.flavor.isBlank()) {
            Chat.send(player, Chat.Tag.QUETE, Chat.muted("« " + d.flavor + " »"));
        }
        if (d.visible) {
            for (Goal goal : d.objectives) {
                Chat.send(player, Chat.Tag.QUETE, Chat.text(" • " + goal.text()));
            }
        } else {
            Chat.send(player, Chat.Tag.QUETE, Chat.muted("Objectifs secrets : ils ne seront révélés qu'à la fin."));
        }
        Chat.send(player, Chat.Tag.QUETE, Chat.text("Récompense : ").append(Chat.hl(Chat.Tag.QUETE, d.rewardText())));
        Chat.send(player, Chat.Tag.QUETE, Chat.muted("Suivi : menu DÉFIS."));
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDER_EYE_DEATH, SoundSource.PLAYERS, 0.8F, 0.7F);
    }

    private static void complete(ServerPlayer player, PlayerData pd, Def d) {
        if (!pd.done.add(d.id)) {
            return;
        }
        pd.revealed.add(d.id);
        dirty = true;
        Chat.send(player, Chat.Tag.QUETE, Chat.text("Quête accomplie : ").append(Chat.hl(Chat.Tag.QUETE, d.name)));
        giveRewards(player, d);
        Chat.broadcast(player.getServer(), Chat.Tag.QUETE, Chat.text(player.getName().getString()
                + (d.hard ? " a accompli une quête difficile : " : " a accompli une quête spéciale : "))
                .append(Chat.hl(Chat.Tag.QUETE, d.name)));
        player.level().playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1F, 1F);
    }

    private static void giveRewards(ServerPlayer player, Def d) {
        List<String> owned = new ArrayList<>(d.weapons);
        owned.addAll(armorPieces(d.armor));
        if (!owned.isEmpty()) {
            UnlockManager.addRewardsForced(owned);
            for (String id : owned) {
                UnlockManager.grantForced(player, id);
            }
        }
        for (String w : d.weapons) {
            Chat.send(player, Chat.Tag.DEBLOCAGE, Chat.text("Arme de quête : ").append(Chat.hl(Chat.Tag.DEBLOCAGE, UnlockManager.displayName(w))));
        }
        if (d.armor != null && !d.armor.isBlank()) {
            Chat.send(player, Chat.Tag.DEBLOCAGE, Chat.text("Armure prestige : ").append(Chat.hl(Chat.Tag.DEBLOCAGE,
                    d.armorName == null || d.armorName.isBlank() ? d.armor : d.armorName)).append(Chat.text(" (4 pièces, dans tes loadouts)")));
        }
        for (String t : d.trims) {
            if (Trims.entry(t) != null) {
                Trims.give(player, t, true);
            } else {
                FallenLegion.LOGGER.warn("[FallenLegion] Quete {} : trim inconnu {}", d.id, t);
            }
        }
        for (String sid : d.streaks) {
            StreakDefs.Def sd = StreakDefs.get(sid);
            if (sd == null) {
                FallenLegion.LOGGER.warn("[FallenLegion] Quete {} : serie inconnue {}", d.id, sid);
                continue;
            }
            UnlockManager.grantForced(player, StreakDefs.unlockKey(sid));
            Chat.send(player, Chat.Tag.DEBLOCAGE, Chat.text("Série débloquée : ").append(Chat.hl(Chat.Tag.DEBLOCAGE, sd.name())));
        }
        if (!d.streaks.isEmpty()) {
            StreakDefs.sendMenu(player);
        }
        Grants.xp(player, d.xp);
        Grants.commands(player.getServer(), d.commands, player.getName().getString(), Map.of());
    }

    // ------------------------------------------------------------------ affichage / admin

    public static synchronized List<Row> rows(UUID uuid) {
        PlayerData pd = data(uuid);
        List<Row> out = new ArrayList<>();
        for (Def d : cfg.quests) {
            boolean done = pd.done.contains(d.id);
            boolean locked = !done && !pd.revealed.contains(d.id);
            if (locked && !d.visible) {
                continue;
            }
            List<Objective> objs = new ArrayList<>();
            if (locked) {
                for (String req : d.requires) {
                    Def r = def(req);
                    objs.add(new Objective("Terminer « " + (r == null ? req : r.name) + " »", pd.done.contains(req) ? 1 : 0, 1));
                }
                for (int i = 0; i < d.reveal.size(); i++) {
                    Goal goal = d.reveal.get(i);
                    objs.add(new Objective(goal.text(), value(uuid, pd.reveal, d.id + "#" + i, goal), goal.target));
                }
            } else if (done || d.visible) {
                for (int i = 0; i < d.objectives.size(); i++) {
                    Goal goal = d.objectives.get(i);
                    int v = done ? goal.target : value(uuid, pd.progress, d.id + "#" + i, goal);
                    objs.add(new Objective(goal.text(), v, goal.target));
                }
            }
            out.add(new Row(d.name, d.rewardText(), d.icon == null ? "" : d.icon, done, d.hard, locked, !done && !d.visible, objs));
        }
        return out;
    }

    /** Quetes secretes pas encore decouvertes par ce joueur. */
    public static synchronized int hidden(UUID uuid) {
        if (!cfg.enabled) {
            return 0;
        }
        PlayerData pd = data(uuid);
        int n = 0;
        for (Def d : cfg.quests) {
            if (!d.visible && !pd.done.contains(d.id) && !pd.revealed.contains(d.id)) {
                n++;
            }
        }
        return n;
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
                pd.progress.keySet().removeIf(k -> k.startsWith(d.id + "#"));
                pd.reveal.keySet().removeIf(k -> k.startsWith(d.id + "#"));
            }
            default -> {
                return "Action inconnue : " + action + " (reveler, terminer, reset)";
            }
        }
        dirty = true;
        saveIfDirty();
        return d.name + " : " + action + " pour " + p.getName().getString();
    }

    public static synchronized String status(UUID uuid) {
        PlayerData pd = data(uuid);
        StringBuilder sb = new StringBuilder();
        for (Def d : cfg.quests) {
            sb.append("\n ").append(d.id).append(" : ");
            if (pd.done.contains(d.id)) {
                sb.append("FAITE");
                continue;
            }
            boolean rev = pd.revealed.contains(d.id);
            List<Goal> goals = rev ? d.objectives : d.reveal;
            Map<String, Integer> counters = rev ? pd.progress : pd.reveal;
            sb.append(rev ? "en cours" : "cachée");
            if (!rev && !d.requires.isEmpty()) {
                sb.append(" [après ").append(String.join(", ", d.requires)).append(']');
            }
            for (int i = 0; i < goals.size(); i++) {
                Goal goal = goals.get(i);
                sb.append(" | ").append(goal.type.name()).append(' ')
                        .append(value(uuid, counters, d.id + "#" + i, goal)).append('/').append(goal.target);
            }
        }
        return sb.toString();
    }
}
