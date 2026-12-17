package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.core.xp.XpSources;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CTrims;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterial;
import net.minecraft.world.item.armortrim.TrimPattern;

/**
 * "Skins" d'armure : armor trims vanilla (motif + materiau) choisis par loadout et par piece, dans leur
 * propre case du menu des loadouts. Ils ne changent que l'apparence et ne s'affichent que sur les armures
 * vanilla (tag minecraft:trimmable_armor) : les tenues lrarmor ont leurs propres modeles.
 *
 * Config : config/fallenlegion/trims.json. Chaque motif/materiau se debloque par :
 *  - "free": true (offert), "level" (niveau COD), "rank" (rang ranked tenu, nom de rankNames),
 *    "referrals" (filleuls valides) : verifies en direct ;
 *  - sinon par un gain : lot de caisse {"type":"trim","id":"pattern:ward"}, cadeau de calendrier
 *    "trim:material:amethyst", ou commande /fltrim give {player} pattern:ward (defis, saisons, camos...).
 *    "source" = texte affiche dans le menu pour dire ou l'obtenir.
 * Choix des joueurs : config/fallenlegion/trims-data.json.
 */
public final class Trims {
    private Trims() {
    }

    public static final String[] PIECES = {"head", "chest", "legs", "feet"};
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    public static final String PREFIX = "trim:";

    public static class Entry {
        public String id;
        public String label;
        public boolean free;
        public int level;
        public String rank;
        public int referrals;
        public String source = "";

        public Entry() {
        }

        static Entry free(String id, String label) {
            Entry e = new Entry();
            e.id = id;
            e.label = label;
            e.free = true;
            return e;
        }

        static Entry level(String id, String label, int level) {
            Entry e = new Entry();
            e.id = id;
            e.label = label;
            e.level = level;
            return e;
        }

        static Entry rank(String id, String label, String rank) {
            Entry e = new Entry();
            e.id = id;
            e.label = label;
            e.rank = rank;
            return e;
        }

        static Entry referrals(String id, String label, int n) {
            Entry e = new Entry();
            e.id = id;
            e.label = label;
            e.referrals = n;
            return e;
        }

        static Entry earned(String id, String label, String source) {
            Entry e = new Entry();
            e.id = id;
            e.label = label;
            e.source = source;
            return e;
        }
    }

    public static class Config {
        public boolean enabled = true;
        public List<Entry> patterns = new ArrayList<>(List.of(
                Entry.level("sentry", "Sentinelle", 3),
                Entry.level("coast", "Côte", 10),
                Entry.level("wild", "Sauvage", 18),
                Entry.level("dune", "Dune", 26),
                Entry.level("tide", "Marée", 38),
                Entry.level("wayfinder", "Éclaireur", 52),
                Entry.level("raiser", "Éleveur", 68),
                Entry.level("host", "Hôte", 85),
                Entry.earned("snout", "Groin", "Caisses (rare)"),
                Entry.earned("rib", "Côtes", "Caisses (épique)"),
                Entry.earned("shaper", "Façonneur", "Caisses (légendaire)"),
                Entry.earned("eye", "Œil", "Caisses (mythique)"),
                Entry.earned("ward", "Gardien", "Défis hebdomadaires"),
                Entry.earned("silence", "Silence", "Quête spéciale cachée"),
                Entry.rank("vex", "Vex", "Or"),
                Entry.referrals("spire", "Flèche", 1)));
        public List<Entry> materials = new ArrayList<>(List.of(
                Entry.free("quartz", "Quartz"),
                Entry.level("copper", "Cuivre", 6),
                Entry.level("iron", "Fer", 14),
                Entry.level("redstone", "Redstone", 22),
                Entry.level("lapis", "Lapis", 34),
                Entry.earned("gold", "Or", "Caisses (peu commun)"),
                Entry.earned("emerald", "Émeraude", "Défis quotidiens"),
                Entry.earned("amethyst", "Améthyste", "Event de Noël (calendrier, caisse de Noël)"),
                Entry.rank("diamond", "Diamant", "Diamant"),
                Entry.referrals("netherite", "Netherite", 3)));
    }

    public static class Choice {
        public String pattern;
        public String material;

        public Choice() {
        }

        public Choice(String pattern, String material) {
            this.pattern = pattern;
            this.material = material;
        }
    }

    public static class Store {
        /** uuid -> index du loadout -> piece (head/chest/legs/feet) -> choix. */
        public Map<String, Map<String, Map<String, Choice>>> players = new HashMap<>();
    }

    private static Config cfg = new Config();
    private static Store store;

    public static void load() {
        cfg = Json.load("trims.json", Config.class, Config::new);
        if (cfg.patterns == null) {
            cfg.patterns = new ArrayList<>();
        }
        if (cfg.materials == null) {
            cfg.materials = new ArrayList<>();
        }
    }

    public static Config config() {
        return cfg;
    }

    private static synchronized Store store() {
        if (store == null) {
            store = Json.load("trims-data.json", Store.class, Store::new);
            if (store.players == null) {
                store.players = new HashMap<>();
            }
        }
        return store;
    }

    // ------------------------------------------------------------------ deblocages

    /** "pattern:ward" -> entree de config, ou null. */
    public static Entry entry(String key) {
        if (key == null) {
            return null;
        }
        String k = key.toLowerCase(Locale.ROOT);
        if (k.startsWith(PREFIX)) {
            k = k.substring(PREFIX.length());
        }
        int i = k.indexOf(':');
        if (i < 0) {
            return null;
        }
        String kind = k.substring(0, i);
        String id = k.substring(i + 1);
        List<Entry> list = kind.equals("pattern") ? cfg.patterns : kind.equals("material") ? cfg.materials : null;
        if (list == null) {
            return null;
        }
        for (Entry e : list) {
            if (e.id != null && e.id.equalsIgnoreCase(id)) {
                return e;
            }
        }
        return null;
    }

    /** Nom affiche, ex. "Motif Dune" / "Matériau Or". */
    public static String label(String key) {
        Entry e = entry(key);
        String k = key.startsWith(PREFIX) ? key.substring(PREFIX.length()) : key;
        String kind = k.startsWith("pattern:") ? "Motif d'armure " : "Matériau d'armure ";
        return kind + (e != null && e.label != null ? e.label : k.substring(k.indexOf(':') + 1));
    }

    /** Ou l'obtenir (texte du menu). */
    public static String source(Entry e) {
        if (e.free) {
            return "Offert";
        }
        List<String> parts = new ArrayList<>();
        if (e.level > 0) {
            parts.add("Niveau " + e.level);
        }
        if (e.rank != null && !e.rank.isBlank()) {
            parts.add("Ranked : rang " + e.rank);
        }
        if (e.referrals > 0) {
            parts.add("Parrainage : " + e.referrals + " filleul" + (e.referrals > 1 ? "s validés" : " validé"));
        }
        if (e.source != null && !e.source.isBlank()) {
            parts.add(e.source);
        }
        return parts.isEmpty() ? "?" : String.join(" ou ", parts);
    }

    public static boolean unlocked(UUID uuid, String kind, Entry e) {
        if (e.free) {
            return true;
        }
        if (UnlockManager.has(uuid, PREFIX + kind + ":" + e.id.toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (e.level > 0 && XpSources.level(uuid) >= e.level) {
            return true;
        }
        if (e.rank != null && !e.rank.isBlank()) {
            BrConfig b = BrConfig.get();
            int need = b.rankNames.indexOf(e.rank);
            int held = Ranks.held(uuid);
            if (need >= 0 && held >= 0 && b.rankTier(held) >= need) {
                return true;
            }
        }
        return e.referrals > 0 && Referrals.validated(uuid) >= e.referrals;
    }

    public static boolean unlocked(UUID uuid, String key) {
        Entry e = entry(key);
        if (e == null) {
            return false;
        }
        String k = key.startsWith(PREFIX) ? key.substring(PREFIX.length()) : key;
        return unlocked(uuid, k.substring(0, k.indexOf(':')), e);
    }

    /** Donne un motif/materiau ("pattern:ward"). Renvoie false si inconnu ou deja debloque. */
    public static boolean give(ServerPlayer p, String key, boolean notify) {
        Entry e = entry(key);
        if (p == null || e == null) {
            return false;
        }
        String k = key.toLowerCase(Locale.ROOT);
        if (k.startsWith(PREFIX)) {
            k = k.substring(PREFIX.length());
        }
        if (unlocked(p.getUUID(), k)) {
            return false;
        }
        UnlockManager.grantForced(p, PREFIX + k);
        if (notify) {
            Chat.send(p, Chat.Tag.DEBLOCAGE, Chat.text("Débloqué : ").append(Chat.hl(Chat.Tag.DEBLOCAGE, label(k)))
                    .append(Chat.muted(" · case TRIM du menu des loadouts")));
        }
        sync(p);
        return true;
    }

    // ------------------------------------------------------------------ choix

    public static synchronized Choice choice(UUID uuid, int slot, String piece) {
        Map<String, Map<String, Choice>> bySlot = store().players.get(uuid.toString());
        if (bySlot == null) {
            return null;
        }
        Map<String, Choice> byPiece = bySlot.get(String.valueOf(slot));
        return byPiece == null ? null : byPiece.get(piece);
    }

    public static synchronized Map<String, Map<String, Choice>> choices(UUID uuid) {
        Map<String, Map<String, Choice>> m = store().players.get(uuid.toString());
        return m == null ? Map.of() : m;
    }

    /**
     * Choix du joueur pour une piece ("*" = les 4) d'un loadout. pattern vide = pas de trim.
     * Renvoie un message d'erreur, ou null si c'est bon.
     */
    public static String set(ServerPlayer p, int slot, String piece, String pattern, String material) {
        if (!cfg.enabled) {
            return "Les trims sont désactivés.";
        }
        if (slot < 0 || slot >= 10) {
            return "Loadout invalide.";
        }
        boolean all = "*".equals(piece);
        if (!all && indexOf(piece) < 0) {
            return "Pièce invalide.";
        }
        Choice c = null;
        if (pattern != null && !pattern.isBlank()) {
            if (material == null || material.isBlank()) {
                return "Choisis aussi un matériau.";
            }
            if (!unlocked(p.getUUID(), "pattern:" + pattern) || !unlocked(p.getUUID(), "material:" + material)) {
                return "Pas encore débloqué.";
            }
            c = new Choice(pattern.toLowerCase(Locale.ROOT), material.toLowerCase(Locale.ROOT));
        }
        synchronized (Trims.class) {
            Map<String, Choice> byPiece = store().players.computeIfAbsent(p.getUUID().toString(), k -> new HashMap<>())
                    .computeIfAbsent(String.valueOf(slot), k -> new HashMap<>());
            for (String pc : all ? PIECES : new String[]{piece}) {
                if (c == null) {
                    byPiece.remove(pc);
                } else {
                    byPiece.put(pc, c);
                }
            }
            Json.save("trims-data.json", store());
        }
        if (slot == activeSlot(p)) {
            applyWorn(p, slot);
        }
        return null;
    }

    private static int indexOf(String piece) {
        for (int i = 0; i < PIECES.length; i++) {
            if (PIECES[i].equals(piece)) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ application

    private static int activeSlot(ServerPlayer p) {
        try {
            return com.codmatchmaking.loadout.PlayerLoadoutManager.getInstance().getOrCreate(p.getUUID()).getActiveSlotIndex();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Apres l'application d'un loadout perso : pose les trims choisis pour ce loadout. */
    public static void apply(ServerPlayer p, Object loadout) {
        if (!cfg.enabled || p == null) {
            return;
        }
        int slot = -1;
        try {
            com.codmatchmaking.loadout.CustomLoadout[] all = com.codmatchmaking.loadout.PlayerLoadoutManager.getInstance()
                    .getOrCreate(p.getUUID()).getAllLoadouts();
            for (int i = 0; i < all.length; i++) {
                if (all[i] == loadout) {
                    slot = i;
                }
            }
        } catch (Throwable ignored) {
        }
        if (slot < 0) {
            slot = activeSlot(p);
        }
        if (slot >= 0) {
            applyWorn(p, slot);
        }
    }

    /** Pose (ou retire) les trims du loadout {@code slot} sur l'armure portee. */
    public static void applyWorn(ServerPlayer p, int slot) {
        RegistryAccess ra = p.server.registryAccess();
        for (int i = 0; i < PIECES.length; i++) {
            ItemStack stack = p.getItemBySlot(SLOTS[i]);
            if (stack.isEmpty() || !stack.is(ItemTags.TRIMMABLE_ARMOR)) {
                continue;
            }
            Choice c = choice(p.getUUID(), slot, PIECES[i]);
            ArmorTrim trim = c == null ? null : trim(ra, c.pattern, c.material);
            if (trim == null) {
                stack.removeTagKey("Trim");
            } else {
                ArmorTrim.setTrim(ra, stack, trim);
            }
        }
    }

    /** Trim vanilla depuis des ids ("dune", "gold" ou ids complets), ou null si inconnu. */
    public static ArmorTrim trim(RegistryAccess ra, String pattern, String material) {
        if (pattern == null || material == null) {
            return null;
        }
        ResourceLocation pr = ResourceLocation.tryParse(pattern.contains(":") ? pattern : "minecraft:" + pattern);
        ResourceLocation mr = ResourceLocation.tryParse(material.contains(":") ? material : "minecraft:" + material);
        if (pr == null || mr == null) {
            return null;
        }
        Optional<Holder.Reference<TrimPattern>> ph = ra.registryOrThrow(Registries.TRIM_PATTERN)
                .getHolder(ResourceKey.create(Registries.TRIM_PATTERN, pr));
        Optional<Holder.Reference<TrimMaterial>> mh = ra.registryOrThrow(Registries.TRIM_MATERIAL)
                .getHolder(ResourceKey.create(Registries.TRIM_MATERIAL, mr));
        if (ph.isEmpty() || mh.isEmpty()) {
            return null;
        }
        return new ArmorTrim(mh.get(), ph.get());
    }

    // ------------------------------------------------------------------ client

    public static void sync(ServerPlayer p) {
        if (!FlNetwork.hasMod(p)) {
            return;
        }
        List<S2CTrims.Row> rows = new ArrayList<>();
        for (Entry e : cfg.patterns) {
            rows.add(new S2CTrims.Row(true, e.id, e.label, source(e), unlocked(p.getUUID(), "pattern", e)));
        }
        for (Entry e : cfg.materials) {
            rows.add(new S2CTrims.Row(false, e.id, e.label, source(e), unlocked(p.getUUID(), "material", e)));
        }
        Map<Integer, Map<String, Choice>> sel = new HashMap<>();
        for (Map.Entry<String, Map<String, Choice>> e : choices(p.getUUID()).entrySet()) {
            try {
                sel.put(Integer.parseInt(e.getKey()), e.getValue());
            } catch (NumberFormatException ignored) {
            }
        }
        FlNetwork.sendTo(p, new S2CTrims(cfg.enabled, rows, sel));
    }

    /** Ids de debloquage connus (pour l'autocompletion de /fltrim give). */
    public static Set<String> keys() {
        Set<String> s = new LinkedHashSet<>();
        cfg.patterns.forEach(e -> s.add("pattern:" + e.id));
        cfg.materials.forEach(e -> s.add("material:" + e.id));
        return s;
    }
}
