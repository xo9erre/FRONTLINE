package fr.fallenlegion.core;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Pont vers LR Tactical, en reflexion (aucune dependance de compilation).
 * LR Tactical fabrique ses couteaux/grenades a partir de ses "index" : on lui demande
 * directement l'objet correct (lrtactical:melee / lrtactical:throwable + bon tag NBT).
 */
public final class LrBridge {
    public static final Logger LOGGER = LogManager.getLogger("fallenlegion");

    private static boolean inited;
    private static boolean failed;
    private static Method getProvider;
    private static Method getMelee;
    private static Method getThrowable;
    private static Method getConsumable;
    private static Method createStack;
    private static Method getId;
    private static Method getDescriptionId;
    private static Method getMeleeIndexes;
    private static Method getThrowableIndexes;
    private static boolean warned;
    private static final java.util.Set<String> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private LrBridge() {}

    private static synchronized boolean init() {
        if (inited) {
            return !failed;
        }
        inited = true;
        try {
            ClassLoader cl = LrBridge.class.getClassLoader();
            Class<?> mgr = Class.forName("me.xjqsh.lrtactical.resource.CommonAssetsManager", true, cl);
            Class<?> prov = Class.forName("me.xjqsh.lrtactical.resource.ICommonResourceProvider", true, cl);
            Class<?> idx = Class.forName("me.xjqsh.lrtactical.api.index.ICustomItemIndex", true, cl);
            Class<?> api = Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI", true, cl);
            getProvider = mgr.getMethod("get");
            getMelee = prov.getMethod("getMeleeIndex", ResourceLocation.class);
            getThrowable = prov.getMethod("getThrowableIndex", ResourceLocation.class);
            getConsumable = prov.getMethod("getConsumableIndex", ResourceLocation.class);
            createStack = idx.getMethod("createItemStack");
            getId = idx.getMethod("getId");
            getDescriptionId = idx.getMethod("getDescriptionId");
            getMeleeIndexes = api.getMethod("getMeleeIndexes");
            getThrowableIndexes = api.getMethod("getThrowableIndexes");
            return true;
        } catch (Throwable t) {
            failed = true;
            LOGGER.warn("[FallenLegion] LR Tactical introuvable ou incompatible : {}", String.valueOf(t));
            return false;
        }
    }

    /** Renvoie l'objet LR Tactical correspondant a cet id (couteau, grenade, consommable) ou ItemStack.EMPTY. */
    public static ItemStack buildStack(String id) {
        if (id == null || id.isEmpty() || !init()) {
            return ItemStack.EMPTY;
        }
        try {
            ResourceLocation rl = new ResourceLocation(id);
            Object provider = getProvider.invoke(null);
            if (provider == null) {
                return ItemStack.EMPTY;
            }
            Method[] lookups = {getMelee, getThrowable, getConsumable};
            for (Method lookup : lookups) {
                Object index = lookup.invoke(provider, rl);
                if (index == null) {
                    continue;
                }
                Object stack = createStack.invoke(index);
                if (stack instanceof ItemStack s && !s.isEmpty()) {
                    if (LOGGED.add(id)) {
                        LOGGER.info("[FallenLegion] Objet LR fabrique pour {} -> {}", id, s);
                    }
                    return s;
                }
            }
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[FallenLegion] Impossible de fabriquer l'objet LR pour {} : {}", id, String.valueOf(t));
            }
        }
        return ItemStack.EMPTY;
    }

    /** Ids de tous les couteaux (melee) connus de LR Tactical, pour la completion des commandes. */
    public static List<String> meleeIds() {
        List<String> ids = new java.util.ArrayList<>();
        if (!init()) {
            return ids;
        }
        try {
            Object result = getMeleeIndexes.invoke(null);
            if (result instanceof Collection<?> indexes) {
                for (Object index : indexes) {
                    ids.add(String.valueOf(getId.invoke(index)));
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[FallenLegion] Liste des couteaux LR indisponible : {}", String.valueOf(t));
        }
        return ids;
    }

    /** Diagnostic : quels index LR Tactical connaissent cet id ? */
    public static String describe(String id) {
        if (id == null || id.isEmpty() || !init()) {
            return "LR Tactical indisponible";
        }
        try {
            ResourceLocation rl = new ResourceLocation(id);
            Object provider = getProvider.invoke(null);
            if (provider == null) {
                return "aucune donnee LR chargee";
            }
            return "couteau(melee)=" + (getMelee.invoke(provider, rl) != null)
                    + ", grenade(throwable)=" + (getThrowable.invoke(provider, rl) != null)
                    + ", consommable=" + (getConsumable.invoke(provider, rl) != null);
        } catch (Throwable t) {
            return "erreur : " + t;
        }
    }

    /**
     * Enregistre tous les couteaux et grenades LR Tactical dans le registre de COD Matchmaking
     * (couteaux -> ITEMS, grenades -> GRENADE, niveau 0) s'ils n'y sont pas deja. Renvoie le nombre d'ajouts.
     */
    public static int registerAll(Object registry) {
        if (registry == null || !init()) {
            return 0;
        }
        int added = 0;
        try {
            Class<?> catClass = Class.forName("com.codmatchmaking.weapon.WeaponCategory", true, registry.getClass().getClassLoader());
            Object grenade = catClass.getField("GRENADE").get(null);
            Object items = catClass.getField("ITEMS").get(null);
            Method getWeapon = registry.getClass().getMethod("getWeapon", String.class);
            Method register = registry.getClass().getMethod("registerWeapon", String.class, String.class, int.class, catClass);
            Method[] sources = {getMeleeIndexes, getThrowableIndexes};
            for (Method source : sources) {
                Object category = (source == getMeleeIndexes) ? items : grenade;
                Object result = source.invoke(null);
                if (!(result instanceof Collection<?> indexes)) {
                    continue;
                }
                for (Object index : indexes) {
                    String id = String.valueOf(getId.invoke(index));
                    Object existing = getWeapon.invoke(registry, id);
                    if (existing != null) {
                        // Entree creee par le scan TACZ en primaire/secondaire alors que c'est un couteau/une grenade LR : on la corrige.
                        Object oldCat = existing.getClass().getMethod("getCategory").invoke(existing);
                        String oldCatName = oldCat instanceof Enum<?> e ? e.name() : "";
                        if (oldCatName.equals("PRIMARY") || oldCatName.equals("SECONDARY")) {
                            Object level = existing.getClass().getMethod("getUnlockLevel").invoke(existing);
                            Object shown = existing.getClass().getMethod("getDisplayName").invoke(existing);
                            register.invoke(registry, id, shown, ((Number) level).intValue(), category);
                            added++;
                            LOGGER.info("[FallenLegion] Recategorise : {} ({} -> {})", id, oldCatName, category);
                        }
                        continue;
                    }
                    String name = String.valueOf(getDescriptionId.invoke(index));
                    if (name.isEmpty() || "null".equals(name)) {
                        name = id;
                    }
                    register.invoke(registry, id, name, 0, category);
                    added++;
                    LOGGER.info("[FallenLegion] Enregistre : {} ({})", name, id);
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[FallenLegion] Scan LR Tactical interrompu : {}", String.valueOf(t));
        }
        return added;
    }

    /**
     * Apres le loadout perso : pour chacun des 5 slots "items" (slots 4 a 8 de la barre),
     * si l'id est un objet LR Tactical, on place le vrai objet.
     */
    public static void giveItemSlots(Object player, Object loadout) {
        if (player == null || loadout == null || !init()) {
            return;
        }
        try {
            Method getItemId = loadout.getClass().getMethod("getItemId", int.class);
            Object inventory = null;
            Method setItem = null;
            boolean changed = false;
            for (int i = 0; i < 5; i++) {
                Object id = getItemId.invoke(loadout, i);
                if (!(id instanceof String itemId) || itemId.isEmpty()) {
                    continue;
                }
                ItemStack stack = buildStack(itemId);
                if (stack.isEmpty()) {
                    continue;
                }
                if (inventory == null) {
                    inventory = player.getClass().getMethod("m_150109_").invoke(player);
                    setItem = inventory.getClass().getMethod("m_6836_", int.class, ItemStack.class);
                }
                setItem.invoke(inventory, 4 + i, stack);
                changed = true;
            }
            if (changed) {
                Object menu = player.getClass().getField("f_36095_").get(player);
                menu.getClass().getMethod("m_182423_").invoke(menu);
            }
        } catch (Throwable t) {
            LOGGER.warn("[FallenLegion] Impossible de donner les objets LR dans les slots items : {}", String.valueOf(t));
        }
    }
}
