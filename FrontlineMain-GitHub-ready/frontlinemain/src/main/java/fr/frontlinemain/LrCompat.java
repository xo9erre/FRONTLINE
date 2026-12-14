package fr.frontlinemain;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Acces optionnel a LR Tactical par reflexion (meme approche que codlrfix.LrBridge).
 * Si LR Tactical est absent ou a change d'API, tout renvoie vide sans planter.
 */
public final class LrCompat {
    private static boolean inited;
    private static boolean available;
    private static Method getProvider;
    private static Method getThrowable;
    private static Method getConsumable;
    private static Method getMelee;
    private static Method createStack;
    private static Method getId;
    private static Method throwableIndexes;
    private static Method consumableIndexes;

    private LrCompat() {
    }

    private static synchronized boolean init() {
        if (inited) {
            return available;
        }
        inited = true;
        try {
            ClassLoader cl = LrCompat.class.getClassLoader();
            Class<?> manager = Class.forName("me.xjqsh.lrtactical.resource.CommonAssetsManager", true, cl);
            Class<?> provider = Class.forName("me.xjqsh.lrtactical.resource.ICommonResourceProvider", true, cl);
            Class<?> index = Class.forName("me.xjqsh.lrtactical.api.index.ICustomItemIndex", true, cl);
            Class<?> api = Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI", true, cl);
            getProvider = manager.getMethod("get");
            getThrowable = provider.getMethod("getThrowableIndex", ResourceLocation.class);
            getConsumable = provider.getMethod("getConsumableIndex", ResourceLocation.class);
            getMelee = provider.getMethod("getMeleeIndex", ResourceLocation.class);
            createStack = index.getMethod("createItemStack");
            getId = index.getMethod("getId");
            throwableIndexes = api.getMethod("getThrowableIndexes");
            try {
                consumableIndexes = api.getMethod("getConsumableIndexes");
            } catch (NoSuchMethodException e) {
                consumableIndexes = null;
            }
            available = true;
        } catch (Throwable t) {
            FrontlineMain.LOGGER.warn("[frontlinemain] LR Tactical indisponible pour le loot : {}", String.valueOf(t));
            available = false;
        }
        return available;
    }

    /** Fabrique l'objet LR (grenade, consommable ou arme blanche) d'id donne. */
    public static ItemStack build(String id) {
        if (id == null || id.isEmpty() || !init()) {
            return ItemStack.EMPTY;
        }
        try {
            ResourceLocation rl = new ResourceLocation(id);
            Object provider = getProvider.invoke(null);
            if (provider == null) {
                return ItemStack.EMPTY;
            }
            for (Method m : new Method[]{getThrowable, getConsumable, getMelee}) {
                Object idx = m.invoke(provider, rl);
                if (idx != null && createStack.invoke(idx) instanceof ItemStack stack && !stack.isEmpty()) {
                    return stack;
                }
            }
        } catch (Throwable t) {
            FrontlineMain.LOGGER.warn("[frontlinemain] objet LR {} impossible : {}", id, String.valueOf(t));
        }
        return ItemStack.EMPTY;
    }

    public static List<String> throwableIds() {
        return ids(init() ? throwableIndexes : null);
    }

    /** Vide si cette version de LR Tactical n'expose pas la liste des consommables. */
    public static List<String> consumableIds() {
        return ids(init() ? consumableIndexes : null);
    }

    private static List<String> ids(Method lister) {
        List<String> out = new ArrayList<>();
        if (lister == null) {
            return out;
        }
        try {
            if (lister.invoke(null) instanceof Collection<?> c) {
                for (Object idx : c) {
                    out.add(String.valueOf(getId.invoke(idx)));
                }
            }
        } catch (Throwable t) {
            FrontlineMain.LOGGER.warn("[frontlinemain] liste LR indisponible : {}", String.valueOf(t));
        }
        return out;
    }
}
