package fr.fallenlegion;

import com.codmatchmaking.weapon.WeaponCategory;
import com.codmatchmaking.weapon.WeaponDefinition;
import com.codmatchmaking.weapon.WeaponRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Armures du catalogue codmatchmaking : valeurs d'armure / solidite fixees piece par piece
 * (remplacent celles du mod d'origine) et niveau de deblocage.
 *
 * <p>Regle de progression : une tenue tous les 10 niveaux, plastron + bottes au niveau rond,
 * casque + pantalon 5 niveaux plus tard (ex. fer : 20 et 25). La protection monte jusqu'au
 * Defender (niveau 70-75), les tenues suivantes sont des variantes de meme puissance (look et
 * effet de set du mod lrarmor).
 *
 * <p>Config : config/fallenlegion/armors.json. Les valeurs par defaut sont aussi celles du client
 * (infobulle) : si on change la config serveur, l'infobulle peut differer, pas les degats.
 */
public final class Armors {
    /** UUID des modificateurs d'armure vanilla par emplacement : on remplace, on n'empile pas. */
    private static final Map<EquipmentSlot, UUID> SLOT_UUID = Map.of(
            EquipmentSlot.HEAD, UUID.fromString("2AD3F246-FEE1-4E67-B886-69FD380BB150"),
            EquipmentSlot.CHEST, UUID.fromString("9F3D476D-C118-4544-8365-64846904B48E"),
            EquipmentSlot.LEGS, UUID.fromString("D8499B04-0E66-4726-AB29-64469D734E0D"),
            EquipmentSlot.FEET, UUID.fromString("845DB27C-C624-495F-8C9F-6020A9A58B6B"));

    public static class Piece {
        public double armor;
        public double toughness;
        /** Niveau de deblocage codmatchmaking ; -1 = ne pas toucher au catalogue. */
        public int level = -1;

        public Piece() {
        }

        Piece(double armor, double toughness, int level) {
            this.armor = armor;
            this.toughness = toughness;
            this.level = level;
        }
    }

    public static class Config {
        public boolean enabled = true;
        /** Ecrit les niveaux dans le catalogue codmatchmaking au demarrage / reload. */
        public boolean applyLevels = true;
        public Map<String, Piece> pieces = new LinkedHashMap<>();
    }

    private static Config config;
    private static boolean started;

    private Armors() {
    }

    // ------------------------------------------------------------------ valeurs par defaut

    /** {casque, plastron, pantalon, bottes}. */
    private static void set(Config c, String helmet, String chest, String legs, String boots,
                            int level, double[] armor, double toughness) {
        c.pieces.put(chest, new Piece(armor[1], toughness, level));
        c.pieces.put(boots, new Piece(armor[3], toughness, level));
        c.pieces.put(helmet, new Piece(armor[0], toughness, level + 5));
        c.pieces.put(legs, new Piece(armor[2], toughness, level + 5));
    }

    private static void vanilla(Config c, String mat, int level, double[] armor, double toughness) {
        set(c, "minecraft:" + mat + "_helmet", "minecraft:" + mat + "_chestplate",
                "minecraft:" + mat + "_leggings", "minecraft:" + mat + "_boots", level, armor, toughness);
    }

    private static void lr(Config c, String suit, int level, double[] armor, double toughness) {
        String p = "lrarmor:" + suit;
        set(c, p + "_helmet", p + "_chestplate", p + "_leggings", p + "_boots", level, armor, toughness);
    }

    static Config defaults() {
        Config c = new Config();
        double[] top = {4, 6, 5, 3};
        // Progression : 8 -> 18 points d'armure.
        lr(c, "scout", 0, new double[]{2, 3, 2, 1}, 0);
        vanilla(c, "chainmail", 10, new double[]{2, 4, 3, 2}, 0);
        vanilla(c, "iron", 20, new double[]{3, 4, 4, 2}, 0);
        lr(c, "attacker", 30, new double[]{3, 5, 4, 2}, 0.5);
        vanilla(c, "diamond", 40, new double[]{3, 5, 4, 3}, 1);
        lr(c, "sniper", 50, new double[]{3, 6, 4, 3}, 1);
        vanilla(c, "netherite", 60, new double[]{4, 6, 4, 3}, 1.5);
        lr(c, "defender", 70, top, 2);
        // Variantes de meme puissance (prestige).
        String[] prestige = {"atf_vest", "fbi_armed", "dea_armed", "joker_armed", "medical",
                "chemical_protective", "armored_chemical", "irs", "atf", "dea", "fbi", "joker"};
        int level = 80;
        for (String suit : prestige) {
            lr(c, suit, level, top, 2);
            level += 10;
        }
        return c;
    }

    // ------------------------------------------------------------------ chargement

    public static synchronized void load() {
        Config c = Json.load("armors.json", Config.class, Armors::defaults);
        if (c.pieces == null) {
            c.pieces = new LinkedHashMap<>();
        }
        config = c;
        if (started) {
            applyLevels(net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer());
        }
    }

    public static Config get() {
        if (config == null) {
            load();
        }
        return config;
    }

    /** Apres le chargement du catalogue codmatchmaking (ServerStarted). */
    public static void onServerStarted(MinecraftServer server) {
        started = true;
        applyLevels(server);
    }

    public static void onServerStopped() {
        started = false;
    }

    /** Ecrit les niveaux de deblocage ; ne touche pas aux recompenses de rang / top. */
    public static synchronized void applyLevels(MinecraftServer server) {
        Config c = get();
        if (server == null || !c.enabled || !c.applyLevels) {
            return;
        }
        WeaponRegistry reg = WeaponRegistry.getInstance();
        int changed = 0;
        for (Map.Entry<String, Piece> e : c.pieces.entrySet()) {
            int level = e.getValue().level;
            if (level < 0) {
                continue;
            }
            ResourceLocation rl = ResourceLocation.tryParse(e.getKey());
            if (rl == null || !ForgeRegistries.ITEMS.containsKey(rl)) {
                continue;
            }
            WeaponDefinition def = reg.getWeapon(e.getKey());
            if (def == null) {
                reg.registerWeapon(e.getKey(), e.getKey(), level, WeaponCategory.ARMOR);
                changed++;
            } else if (!Rewards.isReward(def.getUnlockLevel()) && def.getUnlockLevel() != level) {
                def.setUnlockLevel(level);
                changed++;
            }
        }
        if (changed > 0) {
            reg.save();
            Rewards.syncAll(server);
            FallenLegion.LOGGER.info("[FallenLegion] Armures : {} niveaux de deblocage mis a jour", changed);
        }
    }

    // ------------------------------------------------------------------ attributs

    public static void onAttributes(ItemAttributeModifierEvent event) {
        Config c = get();
        if (!c.enabled || event.getItemStack().isEmpty()) {
            return;
        }
        ResourceLocation rl = ForgeRegistries.ITEMS.getKey(event.getItemStack().getItem());
        if (rl == null) {
            return;
        }
        Piece p = c.pieces.get(rl.toString());
        if (p == null) {
            return;
        }
        EquipmentSlot slot = Mob.getEquipmentSlotForItem(event.getItemStack());
        if (event.getSlotType() != slot || !SLOT_UUID.containsKey(slot)) {
            return;
        }
        UUID id = SLOT_UUID.get(slot);
        event.removeAttribute(Attributes.ARMOR);
        event.removeAttribute(Attributes.ARMOR_TOUGHNESS);
        if (p.armor > 0) {
            event.addModifier(Attributes.ARMOR, new AttributeModifier(id, "Armor modifier", p.armor, AttributeModifier.Operation.ADDITION));
        }
        if (p.toughness > 0) {
            event.addModifier(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(id, "Armor toughness", p.toughness, AttributeModifier.Operation.ADDITION));
        }
    }
}
