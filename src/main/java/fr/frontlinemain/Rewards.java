package fr.frontlinemain;

import com.codmatchmaking.loadout.CustomLoadout;
import com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket;
import com.codmatchmaking.weapon.AttachmentDefinition;
import com.codmatchmaking.weapon.WeaponCategory;
import com.codmatchmaking.weapon.WeaponDefinition;
import com.codmatchmaking.weapon.WeaponRegistry;
import fr.frontlinemain.mixin.SaveLoadoutPacketAccessor;
import fr.frontlinemain.net.FlNetwork;
import fr.frontlinemain.net.S2CRankInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.util.thread.EffectiveSide;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Recompenses ranked : armes, grenades / couteaux, objets, armures et accessoires de
 * codmatchmaking reserves a un palier ou au top N du classement.
 *
 * <p>La condition est stockee dans le "unlockLevel" de codmatchmaking (que les niveaux normaux,
 * 200 max, n'atteignent jamais) :
 * <ul>
 *   <li>10000 + palier : palier tenu >= palier (cumulatif : Or III donne aussi les recompenses Or II...) ;</li>
 *   <li>20000 + N : etre dans le top N du classement.</li>
 * </ul>
 * Ainsi l'objet reste dans le catalogue synchronise a tous les joueurs (visible par tous), trie
 * apres les deblocages par niveau, et les mixins remplacent "Lvl 10011" par "Or III".
 * Le droit est verifie a la sauvegarde de la classe ET a chaque apparition : rang perdu =
 * objet retire du loadout.
 */
public final class Rewards {
    public static final int RANK_BASE = 10000;
    public static final int TOP_BASE = 20000;
    private static final int MAX = 30000;

    /** Mis a true pendant l'appel d'origine (evite la recursion des mixins). */
    public static boolean bypassSave;
    public static boolean bypassApply;

    private Rewards() {
    }

    // ------------------------------------------------------------------ regle

    public static boolean isReward(int level) {
        return level >= RANK_BASE && level < MAX;
    }

    public static boolean meets(int level, int held, int top) {
        if (level >= TOP_BASE) {
            return top > 0 && top <= level - TOP_BASE;
        }
        return held >= level - RANK_BASE;
    }

    public static String label(int level, List<String> paliers) {
        if (level >= TOP_BASE) {
            return "TOP " + (level - TOP_BASE);
        }
        int i = level - RANK_BASE;
        return paliers != null && i >= 0 && i < paliers.size() ? paliers.get(i) : "Rang " + (i + 1);
    }

    public static String label(int level) {
        BrConfig cfg = BrConfig.get();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < cfg.rankThresholds().length; i++) {
            names.add(cfg.rankName(i));
        }
        return label(level, names);
    }

    /** Appele par WeaponDefinition/AttachmentDefinition.isUnlocked pour un niveau de recompense. */
    public static boolean unlockedHere(int level) {
        if (EffectiveSide.get().isClient()) {
            return RankView.meets(level);
        }
        // Serveur : le controle se fait a la sauvegarde (handleSave) et au spawn (filter), avec le joueur.
        return true;
    }

    public static boolean meets(ServerPlayer player, int level) {
        return meets(level, Ranks.held(player.getUUID()), Ranks.topPosition(player.getUUID()));
    }

    /** Couleur chat (codes legacy, utilisables dans les textes des ecrans codmatchmaking). */
    public static String legacyColor(int level, int divisions) {
        if (level >= TOP_BASE) {
            return "§d";
        }
        String[] c = {"§6", "§7", "§e", "§b", "§9", "§c"};
        int tier = (level - RANK_BASE) / Math.max(1, divisions);
        return c[Math.max(0, Math.min(c.length - 1, tier))];
    }

    /** "Lvl 10011" / "Lv.10011" -> "§eOr III" (cote client), sinon le texte d'origine. */
    public static String displayText(String s) {
        if (s == null) {
            return null;
        }
        String num;
        if (s.startsWith("Lvl ")) {
            num = s.substring(4);
        } else if (s.startsWith("Lv.")) {
            num = s.substring(3);
        } else {
            return s;
        }
        try {
            int level = Integer.parseInt(num.trim());
            if (isReward(level)) {
                return legacyColor(level, RankView.divisions) + RankView.label(level);
            }
        } catch (NumberFormatException ignored) {
        }
        return s;
    }

    // ------------------------------------------------------------------ stockage

    /** Niveau d'origine de chaque objet devenu recompense (restaure par /fl reward remove). */
    public static class Store {
        public Map<String, Integer> previousLevels = new LinkedHashMap<>();
    }

    private static Store store() {
        Store s = Json.load("rewards.json", Store.class, Store::new);
        if (s.previousLevels == null) {
            s.previousLevels = new LinkedHashMap<>();
        }
        return s;
    }

    // ------------------------------------------------------------------ objet en main

    /** Identifiant precis de l'objet tenu, au format attendu par codmatchmaking. */
    public record HandItem(String id, boolean attachment, WeaponCategory category, String name) {
    }

    public static HandItem identify(ItemStack held) {
        if (held.isEmpty()) {
            return null;
        }
        String name = held.getHoverName().getString();
        CompoundTag tag = held.getTag();
        if (tag != null) {
            if (tag.contains("AttachmentId", Tag.TAG_STRING)) {
                return new HandItem(tag.getString("AttachmentId"), true, null, name);
            }
            if (tag.contains("GunId", Tag.TAG_STRING)) {
                String id = tag.getString("GunId");
                return new HandItem(id, false, guessGunCategory(id), name);
            }
            // Grenades et couteaux des addons TaCZ : objet de base + identifiant en NBT.
            // codmatchmaking ne les recree correctement que dans l'emplacement grenade.
            for (String key : new String[]{"ThrowableId", "MeleeWeaponId"}) {
                if (tag.contains(key, Tag.TAG_STRING)) {
                    return new HandItem(tag.getString(key), false, WeaponCategory.GRENADE, name);
                }
            }
        }
        ResourceLocation rl = ForgeRegistries.ITEMS.getKey(held.getItem());
        if (rl == null) {
            return null;
        }
        WeaponCategory cat = held.getItem() instanceof ArmorItem ? WeaponCategory.ARMOR : WeaponCategory.ITEMS;
        return new HandItem(rl.toString(), false, cat, name);
    }

    private static WeaponCategory guessGunCategory(String id) {
        WeaponRegistry reg = WeaponRegistry.getInstance();
        if (reg.getWeapon(id) == null) {
            // Les armes TaCZ pas encore declarees : le scan de codmatchmaking les ajoute avec leur categorie.
            reg.scanTaczWeapons();
        }
        WeaponDefinition def = reg.getWeapon(id);
        return def != null ? def.getCategory() : WeaponCategory.PRIMARY;
    }

    // ------------------------------------------------------------------ commandes

    /** Rend l'objet recompense ; renvoie le message de resultat. */
    public static String register(MinecraftServer server, HandItem item, int level, WeaponCategory override) {
        WeaponRegistry reg = WeaponRegistry.getInstance();
        Store st = store();
        if (item.attachment()) {
            AttachmentDefinition def = reg.getAttachment(item.id());
            if (def == null) {
                reg.scanTaczWeapons();
                def = reg.getAttachment(item.id());
            }
            if (def == null) {
                return null;
            }
            if (!isReward(def.getUnlockLevel())) {
                st.previousLevels.put("attachment:" + item.id(), def.getUnlockLevel());
            }
            def.setUnlockLevel(level);
        } else {
            WeaponDefinition def = reg.getWeapon(item.id());
            WeaponCategory cat = override != null ? override : def != null ? def.getCategory() : item.category();
            if (def != null && !isReward(def.getUnlockLevel())) {
                st.previousLevels.put("weapon:" + item.id(), def.getUnlockLevel());
            }
            if (def == null || def.getCategory() != cat) {
                String display = def != null ? def.getDisplayName() : item.name();
                reg.registerWeapon(item.id(), display, level, cat);
            } else {
                def.setUnlockLevel(level);
            }
        }
        reg.save();
        Json.save("rewards.json", st);
        syncAll(server);
        return item.id();
    }

    /** Remet le niveau d'origine. false si l'objet n'etait pas une recompense. */
    public static boolean unregister(MinecraftServer server, String id) {
        WeaponRegistry reg = WeaponRegistry.getInstance();
        Store st = store();
        boolean done = false;
        WeaponDefinition w = reg.getWeapon(id);
        if (w != null && isReward(w.getUnlockLevel())) {
            Integer prev = st.previousLevels.remove("weapon:" + id);
            w.setUnlockLevel(prev == null ? 0 : prev);
            done = true;
        }
        AttachmentDefinition a = reg.getAttachment(id);
        if (a != null && isReward(a.getUnlockLevel())) {
            Integer prev = st.previousLevels.remove("attachment:" + id);
            a.setUnlockLevel(prev == null ? 0 : prev);
            done = true;
        }
        if (done) {
            reg.save();
            Json.save("rewards.json", st);
            syncAll(server);
        }
        return done;
    }

    /** Toutes les recompenses, triees par condition : id -> {niveau, nom, type}. */
    public static List<String[]> list() {
        List<Object[]> raw = new ArrayList<>();
        for (WeaponDefinition w : WeaponRegistry.getInstance().getAllWeapons()) {
            if (isReward(w.getUnlockLevel())) {
                raw.add(new Object[]{w.getUnlockLevel(), w.getId(), w.getDisplayName(), w.getCategory().name()});
            }
        }
        for (AttachmentDefinition a : WeaponRegistry.getInstance().getAllAttachments()) {
            if (isReward(a.getUnlockLevel())) {
                raw.add(new Object[]{a.getUnlockLevel(), a.getId(), a.getDisplayName(), "ACCESSOIRE " + a.getAttachmentType()});
            }
        }
        raw.sort((x, y) -> Integer.compare((Integer) x[0], (Integer) y[0]));
        List<String[]> out = new ArrayList<>();
        for (Object[] r : raw) {
            out.add(new String[]{label((Integer) r[0]), (String) r[1], (String) r[2], (String) r[3]});
        }
        return out;
    }

    /** Annonce les recompenses gagnees entre deux paliers. */
    public static void announceUnlocked(ServerPlayer player, int before, int after) {
        for (WeaponDefinition w : WeaponRegistry.getInstance().getAllWeapons()) {
            int l = w.getUnlockLevel();
            if (l >= RANK_BASE && l < TOP_BASE && l - RANK_BASE > before && l - RANK_BASE <= after) {
                player.sendSystemMessage(Component.literal("Nouvelle recompense : " + w.getDisplayName())
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
        for (AttachmentDefinition a : WeaponRegistry.getInstance().getAllAttachments()) {
            int l = a.getUnlockLevel();
            if (l >= RANK_BASE && l < TOP_BASE && l - RANK_BASE > before && l - RANK_BASE <= after) {
                player.sendSystemMessage(Component.literal("Nouvel accessoire : " + a.getDisplayName())
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
        }
    }

    // ------------------------------------------------------------------ synchro

    public static void syncRank(ServerPlayer player) {
        FlNetwork.sendTo(player, S2CRankInfo.build(player));
    }

    public static void syncRankAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            syncRank(p);
        }
    }

    /** Catalogue codmatchmaking + rangs, a tout le monde (apres un changement de recompense). */
    public static void syncAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            WeaponRegistry.getInstance().syncToPlayer(p);
            syncRank(p);
        }
    }

    // ------------------------------------------------------------------ controle des classes

    private static int weaponLevel(String id) {
        if (id == null || id.isEmpty()) {
            return 0;
        }
        WeaponDefinition d = WeaponRegistry.getInstance().getWeapon(id);
        return d == null ? 0 : d.getUnlockLevel();
    }

    private static int attachmentLevel(String id) {
        if (id == null || id.isEmpty()) {
            return 0;
        }
        AttachmentDefinition d = WeaponRegistry.getInstance().getAttachment(id);
        return d == null ? 0 : d.getUnlockLevel();
    }

    private static String displayName(String id, boolean attachment) {
        if (attachment) {
            AttachmentDefinition d = WeaponRegistry.getInstance().getAttachment(id);
            return d == null ? id : d.getDisplayName();
        }
        WeaponDefinition d = WeaponRegistry.getInstance().getWeapon(id);
        return d == null ? id : d.getDisplayName();
    }

    private static boolean locked(int level, int held, int top) {
        return isReward(level) && !meets(level, held, top);
    }

    /** Arme donnee a ce joueur par codlrfix (/tdmweapon give) : prioritaire sur la condition de rang. */
    private static boolean codlrfixOwned(java.util.UUID uuid, String id) {
        try {
            Class<?> c = Class.forName("fr.codlrfix.unlock.UnlockManager", true, Rewards.class.getClassLoader());
            return Boolean.TRUE.equals(c.getMethod("has", java.util.UUID.class, String.class).invoke(null, uuid, id));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Objets de la classe que le joueur n'a pas le droit d'equiper : "nom (Or III)". */
    public static List<String> lockedIn(CustomLoadout l, ServerPlayer player) {
        int held = Ranks.held(player.getUUID());
        int top = Ranks.topPosition(player.getUUID());
        List<String> out = new ArrayList<>();
        List<String> weapons = new ArrayList<>();
        weapons.add(l.getPrimaryWeaponId());
        weapons.add(l.getSecondaryWeaponId());
        weapons.add(l.getGrenadeId());
        weapons.add(l.getHeadArmorId());
        weapons.add(l.getChestArmorId());
        weapons.add(l.getLegsArmorId());
        weapons.add(l.getFeetArmorId());
        for (int i = 0; i < CustomLoadout.MAX_ITEMS; i++) {
            weapons.add(l.getItemId(i));
        }
        for (String id : weapons) {
            int lv = weaponLevel(id);
            if (locked(lv, held, top) && !codlrfixOwned(player.getUUID(), id)) {
                out.add(displayName(id, false) + " (" + label(lv) + ")");
            }
        }
        List<String> atts = new ArrayList<>();
        if (l.getPrimaryAttachments() != null) {
            atts.addAll(l.getPrimaryAttachments().values());
        }
        if (l.getSecondaryAttachments() != null) {
            atts.addAll(l.getSecondaryAttachments().values());
        }
        for (String id : atts) {
            int lv = attachmentLevel(id);
            if (locked(lv, held, top)) {
                out.add(displayName(id, true) + " (" + label(lv) + ")");
            }
        }
        return out;
    }

    /** Copie de la classe sans les recompenses non meritees (ou la classe elle-meme si rien a retirer). */
    public static CustomLoadout filter(CustomLoadout l, ServerPlayer player) {
        if (lockedIn(l, player).isEmpty()) {
            return l;
        }
        int held = Ranks.held(player.getUUID());
        int top = Ranks.topPosition(player.getUUID());
        CustomLoadout c = CustomLoadout.fromJson(l.toJson());
        if ((locked(weaponLevel(c.getPrimaryWeaponId()), held, top) && !codlrfixOwned(player.getUUID(), c.getPrimaryWeaponId()))) {
            c.setPrimaryWeaponId(null);
            c.setPrimaryAttachments(new LinkedHashMap<>());
        }
        if ((locked(weaponLevel(c.getSecondaryWeaponId()), held, top) && !codlrfixOwned(player.getUUID(), c.getSecondaryWeaponId()))) {
            c.setSecondaryWeaponId(null);
            c.setSecondaryAttachments(new LinkedHashMap<>());
        }
        if ((locked(weaponLevel(c.getGrenadeId()), held, top) && !codlrfixOwned(player.getUUID(), c.getGrenadeId()))) {
            c.setGrenadeId(null);
        }
        if ((locked(weaponLevel(c.getHeadArmorId()), held, top) && !codlrfixOwned(player.getUUID(), c.getHeadArmorId()))) {
            c.setHeadArmorId(null);
        }
        if ((locked(weaponLevel(c.getChestArmorId()), held, top) && !codlrfixOwned(player.getUUID(), c.getChestArmorId()))) {
            c.setChestArmorId(null);
        }
        if ((locked(weaponLevel(c.getLegsArmorId()), held, top) && !codlrfixOwned(player.getUUID(), c.getLegsArmorId()))) {
            c.setLegsArmorId(null);
        }
        if ((locked(weaponLevel(c.getFeetArmorId()), held, top) && !codlrfixOwned(player.getUUID(), c.getFeetArmorId()))) {
            c.setFeetArmorId(null);
        }
        for (int i = 0; i < CustomLoadout.MAX_ITEMS; i++) {
            if ((locked(weaponLevel(c.getItemId(i)), held, top) && !codlrfixOwned(player.getUUID(), c.getItemId(i)))) {
                c.setItemId(i, null);
            }
        }
        c.setPrimaryAttachments(keepAllowed(c.getPrimaryAttachments(), held, top));
        c.setSecondaryAttachments(keepAllowed(c.getSecondaryAttachments(), held, top));
        return c;
    }

    private static Map<String, String> keepAllowed(Map<String, String> atts, int held, int top) {
        Map<String, String> out = new LinkedHashMap<>();
        if (atts != null) {
            for (Map.Entry<String, String> e : atts.entrySet()) {
                if (!locked(attachmentLevel(e.getValue()), held, top)) {
                    out.put(e.getKey(), e.getValue());
                }
            }
        }
        return out;
    }

    /** Spawn : classe filtree + message au joueur de ce qui a ete retire. */
    public static CustomLoadout filterAndWarn(ServerPlayer player, CustomLoadout loadout) {
        List<String> locked = lockedIn(loadout, player);
        if (locked.isEmpty()) {
            return loadout;
        }
        player.displayClientMessage(Component.literal("Rang insuffisant, retire : " + String.join(", ", locked))
                .withStyle(ChatFormatting.RED), true);
        return filter(loadout, player);
    }

    /** Sauvegarde d'une classe : refus si elle contient une recompense non meritee. */
    public static void handleSave(C2SSaveCustomLoadoutPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        CustomLoadout l = ((SaveLoadoutPacketAccessor) msg).frontline$getLoadout();
        if (player != null && l != null) {
            List<String> locked = lockedIn(l, player);
            if (!locked.isEmpty()) {
                player.sendSystemMessage(Component.literal("Classe non sauvegardee, rang ranked insuffisant : "
                        + String.join(", ", locked)).withStyle(ChatFormatting.RED));
                return;
            }
        }
        bypassSave = true;
        try {
            // Deja sur le thread serveur : l'enqueueWork d'origine s'execute tout de suite.
            C2SSaveCustomLoadoutPacket.handle(msg, ctx);
        } finally {
            bypassSave = false;
        }
    }

    /** "or" + "3" -> palier ; -1 si inconnu. Accepte 1/2/3 ou I/II/III, sans accents ni casse. */
    public static int parsePalier(String rank, String division) {
        BrConfig cfg = BrConfig.get();
        int tier = -1;
        for (int i = 0; i < cfg.rankNames.size(); i++) {
            if (norm(cfg.rankNames.get(i)).equals(norm(rank))) {
                tier = i;
            }
        }
        if (tier < 0) {
            return -1;
        }
        int div;
        String d = division.trim().toUpperCase(Locale.ROOT);
        try {
            div = Integer.parseInt(d);
        } catch (NumberFormatException e) {
            div = 0;
            for (int i = 1; i <= 10; i++) {
                if (BrConfig.roman(i).equals(d)) {
                    div = i;
                }
            }
        }
        if (div < 1 || div > cfg.divisions()) {
            return -1;
        }
        return tier * cfg.divisions() + div - 1;
    }

    private static String norm(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).trim();
    }
}
