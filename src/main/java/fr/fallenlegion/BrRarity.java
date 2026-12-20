package fr.fallenlegion;

import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/**
 * Raretes du loot BR : Commun (gris), Rare (bleu), Epique (violet), Legendaire (or).
 * La rarete d'une entree de loot.json vient de son champ "rarity", sinon de son poids
 * (6+ commun, 4-5 rare, 2-3 epique, 1 legendaire). L'objet tire prend le nom colore et une
 * ligne "★ Legendaire" ; un coffre qui contient encore un objet Rare ou mieux emet une colonne
 * de particules de la couleur de son meilleur objet, visible de loin.
 */
public enum BrRarity {
    COMMUN("Commun", ChatFormatting.GRAY, 0xB0B0B0),
    RARE("Rare", ChatFormatting.BLUE, 0x3C8CFF),
    EPIQUE("Epique", ChatFormatting.LIGHT_PURPLE, 0xB45AFF),
    LEGENDAIRE("Legendaire", ChatFormatting.GOLD, 0xFFB428);

    public static final String TAG = "FrontlineRarity";
    public final String label;
    public final ChatFormatting color;
    public final int rgb;

    BrRarity(String label, ChatFormatting color, int rgb) {
        this.label = label;
        this.color = color;
        this.rgb = rgb;
    }

    public static BrRarity of(BrLoot.Entry e) {
        if (e.rarity != null) {
            String r = e.rarity.toUpperCase(Locale.ROOT).replace("É", "E");
            for (BrRarity x : values()) {
                if (x.name().equals(r) || x.label.toUpperCase(Locale.ROOT).equals(r)) {
                    return x;
                }
            }
        }
        if (!"tacz_gun".equals(e.type) && !"stack".equals(e.type)) {
            return COMMUN;
        }
        return e.weight >= 6 ? COMMUN : e.weight >= 4 ? RARE : e.weight >= 2 ? EPIQUE : LEGENDAIRE;
    }

    /** Nom colore + ligne de rarete (rien pour Commun, pour ne pas surcharger). */
    public void apply(ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(TAG, ordinal());
        if (this == COMMUN) {
            return;
        }
        stack.setHoverName(fr.fallenlegion.WeaponNames.of(stack).copy().withStyle(s -> s.withColor(color).withItalic(false)));
        CompoundTag display = stack.getOrCreateTagElement("display");
        ListTag lore = display.contains("Lore", 9) ? display.getList("Lore", 8) : new ListTag();
        lore.add(0, StringTag.valueOf(Component.Serializer.toJson(
                Component.literal("★ " + label).withStyle(s -> s.withColor(color).withItalic(false).withBold(true)))));
        display.put("Lore", lore);
    }

    public static BrRarity read(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG)) {
            return null;
        }
        int i = tag.getInt(TAG);
        return i >= 0 && i < values().length ? values()[i] : null;
    }

    /** Colonne de particules au-dessus des coffres qui contiennent encore du Rare ou mieux. */
    public static void markChests(MinecraftServer server, BrMaps.MapData data) {
        if (data == null) {
            return;
        }
        for (BrMaps.ChestPos c : data.chests) {
            Container ct = BrChests.container(server, c);
            if (ct == null) {
                continue;
            }
            BrRarity best = null;
            for (int i = 0; i < ct.getContainerSize(); i++) {
                BrRarity r = read(ct.getItem(i));
                if (r != null && (best == null || r.ordinal() > best.ordinal())) {
                    best = r;
                }
            }
            if (best == null || best == COMMUN) {
                continue;
            }
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, new net.minecraft.resources.ResourceLocation(c.dim)));
            if (level == null) {
                continue;
            }
            Vector3f col = new Vector3f(((best.rgb >> 16) & 255) / 255F, ((best.rgb >> 8) & 255) / 255F, (best.rgb & 255) / 255F);
            DustParticleOptions dust = new DustParticleOptions(col, best == LEGENDAIRE ? 2.0F : 1.4F);
            int height = best == LEGENDAIRE ? 6 : best == EPIQUE ? 4 : 2;
            for (int h = 0; h < height; h++) {
                level.sendParticles(dust, c.x + 0.5, c.y + 1.2 + h * 0.6, c.z + 0.5, 2, 0.12, 0.2, 0.12, 0);
            }
        }
    }
}
