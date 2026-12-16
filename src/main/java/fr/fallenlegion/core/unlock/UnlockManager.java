package fr.fallenlegion.core.unlock;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.xp.XpConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Armes debloquees "a part" (hors niveau) : par commande, ou en butin de monstre.
 * Stockage : config/fallenlegion-unlocks.properties (uuid=arme1,arme2,...).
 * - Le client voit ces armes comme debloquees (registre personnalise envoye au joueur).
 * - Le serveur les accepte quand le joueur enregistre son loadout.
 */
public final class UnlockManager {

    /** Joueur dont le serveur traite en ce moment l'enregistrement d'un loadout (pose par le mixin). */
    public static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private static final Map<UUID, Set<String>> UNLOCKS = new HashMap<>();
    private static final Random RANDOM = new Random();
    private static boolean loaded;
    private static final Set<String> REWARDS = new java.util.LinkedHashSet<>();
    private static boolean rewardsLoaded;

    private UnlockManager() {}

    // ------------------------------------------------------------------ stockage

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = fr.fallenlegion.Legacy.config("unlocks.properties");
        try {
            if (Files.exists(file)) {
                Properties p = new Properties();
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
                for (String key : p.stringPropertyNames()) {
                    Set<String> ids = new HashSet<>();
                    for (String id : p.getProperty(key).split(",")) {
                        if (!id.isBlank()) {
                            ids.add(id.trim());
                        }
                    }
                    UNLOCKS.put(UUID.fromString(key), ids);
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-unlocks.properties impossible : {}", String.valueOf(e));
        }
    }

    private static synchronized void save() {
        Path file = fr.fallenlegion.Legacy.config("unlocks.properties");
        try {
            Properties p = new Properties();
            for (Map.Entry<UUID, Set<String>> e : UNLOCKS.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    p.setProperty(e.getKey().toString(), String.join(",", e.getValue()));
                }
            }
            Files.createDirectories(file.getParent());
            try (OutputStream os = Files.newOutputStream(file)) {
                p.store(os, "Core - armes debloquees hors niveau (uuid=ids separes par des virgules)");
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-unlocks.properties impossible : {}", String.valueOf(e));
        }
    }

    // ------------------------------------------------------------------ armes "recompense" (hors niveaux)

    private static Path rewardFile() {
        return fr.fallenlegion.Legacy.config("rewards.txt");
    }

    private static synchronized void loadRewards() {
        if (rewardsLoaded) {
            return;
        }
        rewardsLoaded = true;
        try {
            if (Files.exists(rewardFile())) {
                for (String line : Files.readAllLines(rewardFile())) {
                    if (!line.isBlank() && !line.startsWith("#")) {
                        REWARDS.add(line.trim());
                    }
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-rewards.txt impossible : {}", String.valueOf(e));
        }
    }

    private static synchronized void saveRewards() {
        try {
            Files.createDirectories(rewardFile().getParent());
            List<String> lines = new ArrayList<>();
            lines.add("# Core - armes recompense (hors niveaux), une par ligne");
            lines.addAll(REWARDS);
            Files.write(rewardFile(), lines);
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-rewards.txt impossible : {}", String.valueOf(e));
        }
    }

    public static synchronized boolean isRewardOnly(String weaponId) {
        loadRewards();
        return weaponId != null && REWARDS.contains(weaponId);
    }

    public static synchronized List<String> listRewards() {
        loadRewards();
        return new ArrayList<>(REWARDS);
    }

    /** Marque une arme comme "recompense" : le niveau ne suffit plus, il faut /tdmweapon give. */
    public static boolean addReward(String weaponId) {
        if (weaponDef(weaponId) == null) {
            return false;
        }
        synchronized (UnlockManager.class) {
            loadRewards();
            REWARDS.add(weaponId);
            saveRewards();
        }
        resyncAll();
        return true;
    }

    public static boolean removeReward(String weaponId) {
        boolean removed;
        synchronized (UnlockManager.class) {
            loadRewards();
            removed = REWARDS.remove(weaponId);
            if (removed) {
                saveRewards();
            }
        }
        if (removed) {
            resyncAll();
        }
        return removed;
    }

    /** Renvoie le registre d'armes a tous les joueurs connectes (apres un changement de recompenses). */
    public static void resyncAll() {
        try {
            net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    resync(p);
                }
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Resynchronisation generale impossible : {}", String.valueOf(t));
        }
    }

    public static synchronized boolean has(UUID player, String weaponId) {
        if (player == null || weaponId == null) {
            return false;
        }
        load();
        Set<String> s = UNLOCKS.get(player);
        return s != null && s.contains(weaponId);
    }

    public static synchronized List<String> list(UUID player) {
        load();
        Set<String> s = UNLOCKS.get(player);
        return s == null ? new ArrayList<>() : new ArrayList<>(s);
    }

    // ------------------------------------------------------------------ registre d'armes (reflexion)

    private static Object registry() throws Exception {
        Class<?> c = Class.forName("com.codmatchmaking.weapon.WeaponRegistry", true, UnlockManager.class.getClassLoader());
        return c.getMethod("getInstance").invoke(null);
    }

    /** Renvoie la definition d'arme (objet COD Matchmaking) ou null. */
    public static Object weaponDef(String id) {
        try {
            Object reg = registry();
            return reg.getClass().getMethod("getWeapon", String.class).invoke(reg, id);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String displayName(String id) {
        try {
            Object def = weaponDef(id);
            return def == null ? id : String.valueOf(def.getClass().getMethod("getDisplayName").invoke(def));
        } catch (Throwable t) {
            return id;
        }
    }

    public static List<String> allWeaponIds() {
        List<String> ids = new ArrayList<>();
        try {
            Object reg = registry();
            for (Object def : (List<?>) reg.getClass().getMethod("getAllWeapons").invoke(reg)) {
                ids.add(String.valueOf(def.getClass().getMethod("getId").invoke(def)));
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Liste des armes indisponible : {}", String.valueOf(t));
        }
        return ids;
    }

    private static void resync(ServerPlayer player) {
        try {
            Object reg = registry();
            reg.getClass().getMethod("syncToPlayer", ServerPlayer.class).invoke(reg, player);
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Resynchronisation du registre impossible : {}", String.valueOf(t));
        }
    }

    // ------------------------------------------------------------------ attribution

    /** Debloque une arme pour un joueur. Renvoie false si l'arme n'est pas dans le registre COD Matchmaking. */
    public static boolean grant(ServerPlayer player, String weaponId, boolean notify) {
        if (player == null || weaponId == null || weaponDef(weaponId) == null) {
            return false;
        }
        synchronized (UnlockManager.class) {
            load();
            UNLOCKS.computeIfAbsent(player.getUUID(), k -> new HashSet<>()).add(weaponId);
            save();
        }
        resync(player);
        if (notify) {
            fr.fallenlegion.Chat.send(player, fr.fallenlegion.Chat.Tag.DEBLOCAGE, fr.fallenlegion.Chat.text("Débloqué : ").append(fr.fallenlegion.Chat.hl(fr.fallenlegion.Chat.Tag.DEBLOCAGE, displayName(weaponId))));
        }
        return true;
    }

    /** Comme grant, mais sans exiger que l'arme soit deja dans le registre (skins charges plus tard). */
    public static boolean grantForced(ServerPlayer player, String weaponId) {
        if (player == null || weaponId == null) {
            return false;
        }
        synchronized (UnlockManager.class) {
            load();
            UNLOCKS.computeIfAbsent(player.getUUID(), k -> new HashSet<>()).add(weaponId);
            save();
        }
        resync(player);
        return true;
    }

    /** Marque plusieurs armes comme "recompense" d'un coup, meme si elles ne sont pas encore dans le registre. */
    public static void addRewardsForced(java.util.Collection<String> ids) {
        boolean changed = false;
        synchronized (UnlockManager.class) {
            loadRewards();
            for (String id : ids) {
                changed |= REWARDS.add(id);
            }
            if (changed) {
                saveRewards();
            }
        }
        if (changed) {
            resyncAll();
        }
    }

    public static boolean revoke(ServerPlayer player, String weaponId) {
        boolean removed;
        synchronized (UnlockManager.class) {
            load();
            Set<String> s = UNLOCKS.get(player.getUUID());
            removed = s != null && s.remove(weaponId);
            if (removed) {
                save();
            }
        }
        if (removed) {
            resync(player);
        }
        return removed;
    }

    /** Butin de monstre : petite chance de debloquer une arme encore verrouillee pour ce joueur. */
    public static void rollMobDrop(ServerPlayer player) {
        try {
            double chance = XpConfig.weaponDropChance;
            if (chance <= 0 || RANDOM.nextDouble() * 100.0 >= chance) {
                return;
            }
            ClassLoader cl = UnlockManager.class.getClassLoader();
            Class<?> pmClass = Class.forName("com.codmatchmaking.progression.ProgressionManager", true, cl);
            Object pm = pmClass.getMethod("getInstance").invoke(null);
            Object prog = pmClass.getMethod("getOrCreate", UUID.class).invoke(pm, player.getUUID());
            int level = ((Number) prog.getClass().getMethod("getLevel").invoke(prog)).intValue();
            Object reg = registry();
            List<String> candidates = new ArrayList<>();
            for (Object def : (List<?>) reg.getClass().getMethod("getAllWeapons").invoke(reg)) {
                Object cat = def.getClass().getMethod("getCategory").invoke(def);
                String catName = cat instanceof Enum<?> e ? e.name() : "";
                if (!catName.equals("PRIMARY") && !catName.equals("SECONDARY") && !catName.equals("GRENADE")) {
                    continue;
                }
                int req = ((Number) def.getClass().getMethod("getUnlockLevel").invoke(def)).intValue();
                String id = String.valueOf(def.getClass().getMethod("getId").invoke(def));
                if (req > level && !has(player.getUUID(), id) && !isRewardOnly(id)) {
                    candidates.add(id);
                }
            }
            if (!candidates.isEmpty()) {
                grant(player, candidates.get(RANDOM.nextInt(candidates.size())), true);
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Butin d'arme : {}", String.valueOf(t));
        }
    }

    // ------------------------------------------------------------------ hooks (appeles par les mixins)

    /**
     * Envoie au joueur un registre d'armes ou ses armes debloquees apparaissent sans niveau requis.
     * Renvoie true si c'est fait (le mixin annule alors l'envoi normal).
     */
    public static boolean syncPersonalized(Object registry, ServerPlayer player) {
        try {
            Set<String> mine;
            Set<String> rewards;
            synchronized (UnlockManager.class) {
                load();
                loadRewards();
                Set<String> s = UNLOCKS.get(player.getUUID());
                mine = s == null ? new HashSet<>() : new HashSet<>(s);
                rewards = new HashSet<>(REWARDS);
            }
            if (mine.isEmpty() && rewards.isEmpty()) {
                return false;
            }
            XpConfig.load();
            ClassLoader cl = UnlockManager.class.getClassLoader();
            Class<?> defClass = Class.forName("com.codmatchmaking.weapon.WeaponDefinition", true, cl);
            Class<?> catClass = Class.forName("com.codmatchmaking.weapon.WeaponCategory", true, cl);
            Constructor<?> ctor = defClass.getConstructor(String.class, String.class, int.class, catClass);
            List<Object> weapons = new ArrayList<>();
            for (Object w : (List<?>) registry.getClass().getMethod("getAllWeapons").invoke(registry)) {
                String id = String.valueOf(defClass.getMethod("getId").invoke(w));
                boolean owned = mine.contains(id);
                if (rewards.contains(id) && !owned) {
                    if (XpConfig.rewardHideUntilOwned) {
                        continue; // arme recompense : invisible tant que le joueur ne l'a pas gagnee
                    }
                    weapons.add(ctor.newInstance(id, defClass.getMethod("getDisplayName").invoke(w), 9999,
                            defClass.getMethod("getCategory").invoke(w)));
                } else if (owned) {
                    weapons.add(ctor.newInstance(id, defClass.getMethod("getDisplayName").invoke(w), 0,
                            defClass.getMethod("getCategory").invoke(w)));
                } else {
                    weapons.add(w);
                }
            }
            List<?> attachments = new ArrayList<>((List<?>) registry.getClass().getMethod("getAllAttachments").invoke(registry));
            Class<?> packetClass = Class.forName("com.codmatchmaking.network.server.S2CWeaponRegistryPacket", true, cl);
            Object packet = packetClass.getConstructor(List.class, List.class).newInstance(weapons, attachments);
            Class<?> handler = Class.forName("com.codmatchmaking.network.PacketHandler", true, cl);
            for (Method m : handler.getMethods()) {
                if (m.getName().equals("sendToPlayer") && m.getParameterCount() == 2) {
                    m.invoke(null, packet, player);
                    return true;
                }
            }
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] Registre personnalise impossible, envoi normal : {}", String.valueOf(t));
        }
        return false;
    }
}
