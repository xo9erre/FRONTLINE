package fr.fallenlegion;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Nom d'une arme ou d'un accessoire TaCZ cote serveur. TaCZ ne donne le vrai nom que cote client : sur le
 * serveur, getHoverName() renvoie le nom generique de l'objet ("Modern Kinetic Gun"). On lit la cle de
 * traduction du gun pack dans l'index commun (charge sur le serveur) ; le client la traduit.
 */
public final class WeaponNames {
    private WeaponNames() {
    }

    private static Method gunIndex;
    private static Method attIndex;
    private static boolean tried;

    private static void load() {
        if (tried) {
            return;
        }
        tried = true;
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            gunIndex = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            attIndex = api.getMethod("getCommonAttachmentIndex", ResourceLocation.class);
        } catch (Throwable ignored) {
        }
    }

    private static String key(Method m, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (m == null || rl == null) {
            return null;
        }
        try {
            Optional<?> idx = (Optional<?>) m.invoke(null, rl);
            if (idx.isEmpty()) {
                return null;
            }
            Object pojo = idx.get().getClass().getMethod("getPojo").invoke(idx.get());
            Object name = pojo.getClass().getMethod("getName").invoke(pojo);
            return name == null || name.toString().isBlank() ? null : name.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Cle de traduction de l'arme / accessoire TaCZ, ou null si ce n'en est pas un. */
    public static String translationKey(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return null;
        }
        load();
        if (tag.contains("GunId", 8)) {
            return key(gunIndex, tag.getString("GunId"));
        }
        if (tag.contains("AttachmentId", 8)) {
            return key(attIndex, tag.getString("AttachmentId"));
        }
        return null;
    }

    /** Nom a envoyer au client (traduit la-bas). */
    public static Component of(ItemStack stack) {
        String k = translationKey(stack);
        return k != null ? Component.translatable(k) : stack.getHoverName();
    }

    /** Texte lisible cote serveur (commandes admin, journaux) : identifiant de l'arme pour TaCZ. */
    public static String plain(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            for (String k : new String[]{"GunId", "AttachmentId", "ThrowableId", "MeleeWeaponId"}) {
                if (tag.contains(k, 8)) {
                    String id = tag.getString(k);
                    return id.substring(id.indexOf(':') + 1).replace('_', ' ').toUpperCase();
                }
            }
        }
        return stack.getHoverName().getString();
    }
}
