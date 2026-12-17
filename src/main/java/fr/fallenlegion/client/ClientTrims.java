package fr.fallenlegion.client;

import fr.fallenlegion.Trims;
import fr.fallenlegion.net.C2STrims;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CTrims;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterial;
import net.minecraft.world.item.armortrim.TrimPattern;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

/** Etat des trims d'armure cote client (recu du serveur) et petits utilitaires d'affichage. */
@OnlyIn(Dist.CLIENT)
public final class ClientTrims {
    private ClientTrims() {
    }

    private static S2CTrims data;
    private static long requestedAt;

    public static void set(S2CTrims d) {
        data = d;
    }

    public static boolean loaded() {
        return data != null;
    }

    public static boolean enabled() {
        return data == null || data.enabled;
    }

    /** Demande l'etat au serveur (au plus une fois toutes les 2 s). */
    public static void request() {
        long now = System.currentTimeMillis();
        if (now - requestedAt > 2000) {
            requestedAt = now;
            FlNetwork.sendToServer(C2STrims.request());
        }
    }

    public static List<S2CTrims.Row> rows(boolean patterns) {
        List<S2CTrims.Row> out = new ArrayList<>();
        if (data != null) {
            for (S2CTrims.Row r : data.rows) {
                if (r.pattern() == patterns) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    public static S2CTrims.Row row(boolean pattern, String id) {
        for (S2CTrims.Row r : rows(pattern)) {
            if (r.id().equalsIgnoreCase(id)) {
                return r;
            }
        }
        return null;
    }

    public static Trims.Choice choice(int slot, String piece) {
        if (data == null) {
            return null;
        }
        Map<String, Trims.Choice> m = data.choices.get(slot);
        Trims.Choice c = m == null ? null : m.get(piece);
        return c == null || c.pattern == null || c.pattern.isEmpty() ? null : c;
    }

    // ------------------------------------------------------------------ affichage

    private static ResourceLocation rl(String id) {
        return ResourceLocation.tryParse(id.contains(":") ? id : "minecraft:" + id);
    }

    private static RegistryAccess access() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null ? mc.level.registryAccess() : null;
    }

    public static TrimPattern pattern(String id) {
        RegistryAccess ra = access();
        ResourceLocation r = rl(id);
        return ra == null || r == null ? null : ra.registryOrThrow(Registries.TRIM_PATTERN).get(r);
    }

    public static TrimMaterial material(String id) {
        RegistryAccess ra = access();
        ResourceLocation r = rl(id);
        return ra == null || r == null ? null : ra.registryOrThrow(Registries.TRIM_MATERIAL).get(r);
    }

    /** Gabarit de forge du motif (icone). */
    public static ItemStack patternIcon(String id) {
        TrimPattern p = pattern(id);
        if (p != null) {
            return new ItemStack(p.templateItem().value());
        }
        Item it = ForgeRegistries.ITEMS.getValue(rl(id + "_armor_trim_smithing_template"));
        return new ItemStack(it == null ? Items.PAPER : it);
    }

    /** Objet du materiau (icone). */
    public static ItemStack materialIcon(String id) {
        TrimMaterial m = material(id);
        return m != null ? new ItemStack(m.ingredient().value()) : new ItemStack(Items.BARRIER);
    }

    /** Couleur du materiau (celle de son nom vanilla). */
    public static int materialColor(String id) {
        TrimMaterial m = material(id);
        if (m != null && m.description().getStyle().getColor() != null) {
            return 0xFF000000 | m.description().getStyle().getColor().getValue();
        }
        return 0xFFAAAAAA;
    }

    public static Component materialName(String id) {
        S2CTrims.Row r = row(false, id);
        return Component.literal(r != null ? r.label() : id).withStyle(s -> s.withColor(materialColor(id) & 0xFFFFFF));
    }

    public static String patternName(String id) {
        S2CTrims.Row r = row(true, id);
        return r != null ? r.label() : id;
    }

    /** Objet d'armure d'un loadout (id cmm), ou vide. */
    public static ItemStack armor(String id) {
        if (id == null || id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation r = ResourceLocation.tryParse(id);
        Item it = r == null ? null : ForgeRegistries.ITEMS.getValue(r);
        return it == null || it == Items.AIR ? ItemStack.EMPTY : new ItemStack(it);
    }

    public static boolean trimmable(ItemStack s) {
        return !s.isEmpty() && s.is(ItemTags.TRIMMABLE_ARMOR);
    }

    /** Copie de l'armure avec le trim choisi (pour l'apercu). */
    public static ItemStack withTrim(ItemStack s, Trims.Choice c) {
        ItemStack out = s.copy();
        RegistryAccess ra = access();
        if (c != null && ra != null && trimmable(out)) {
            ArmorTrim t = Trims.trim(ra, c.pattern, c.material);
            if (t != null) {
                ArmorTrim.setTrim(ra, out, t);
            }
        }
        return out;
    }
}
