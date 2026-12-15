package fr.frontlinemain;

import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * config/frontlinemain/loot.json : ce que contiennent les coffres.
 *
 * Types d'entree :
 *  - "tacz_gun"             : arme TaCZ, champ id (ex. gat:m4a1), chargeur plein
 *  - "tacz_attachment"      : accessoire TaCZ, champ id
 *  - "lr"                   : objet LR Tactical (grenade, soin, couteau), champ id
 *  - "lr_random_throwable"  : une grenade LR Tactical au hasard parmi celles installees
 *  - "lr_random_consumable" : un consommable LR Tactical au hasard (si la version de LR le permet)
 *  - "item"                 : objet quelconque, champs id, count, nbt (optionnel, format /give)
 *  - "stack"                : objet copie tel quel avec /br loot add hand (champ stack)
 */
public final class BrLoot {
    private static Table table = defaults();

    private BrLoot() {
    }

    public static class Table {
        public int minItemsPerChest = 2;
        public int maxItemsPerChest = 4;
        public List<Entry> entries = new ArrayList<>();
    }

    public static class Entry {
        public String type;
        public String id;
        public int count = 1;
        public String nbt;
        public String stack;
        public int weight = 1;
        /** commun, rare, epique, legendaire ; absent = deduit du poids (voir BrRarity). */
        public String rarity;
        /** Texte libre, ignore par le mod. */
        public String note;

        public Entry() {
        }

        static Entry of(String type, String id, int weight) {
            Entry e = new Entry();
            e.type = type;
            e.id = id;
            e.weight = weight;
            return e;
        }

        public String describe() {
            String what = switch (String.valueOf(type)) {
                case "stack" -> note != null ? note : "objet copie";
                case "lr_random_throwable" -> "grenade LR au hasard";
                case "lr_random_consumable" -> "consommable LR au hasard";
                default -> id + (count > 1 ? " x" + count : "") + (nbt != null ? " " + nbt : "");
            };
            return "[" + type + "] " + what + " (poids " + weight + ", " + BrRarity.of(this).label + ")";
        }
    }

    private static Table defaults() {
        Table t = new Table();
        // Armes : ids verifies dans les gun packs du modpack (tacz_default_gun, gunsandtargets).
        String[][] guns = {
            {"gat:m4a1", "6"}, {"gat:ak74", "6"}, {"gat:aks74u", "6"}, {"gat:hk_mp5sd", "6"},
            {"gat:m870", "5"}, {"gat:mk18", "5"}, {"gat:glock_18c", "5"},
            {"tacz:ak47", "6"}, {"tacz:hk_mp5a5", "6"}, {"tacz:ump45", "6"}, {"tacz:vector45", "5"},
            {"tacz:p90", "5"}, {"tacz:scar_l", "5"}, {"tacz:aug", "5"}, {"tacz:spas_12", "4"},
            {"tacz:m1014", "4"}, {"tacz:deagle", "4"}, {"tacz:svd", "3"}, {"tacz:m700", "3"},
            {"tacz:m249", "2"}, {"tacz:ai_awp", "1"}
        };
        for (String[] g : guns) {
            t.entries.add(Entry.of("tacz_gun", g[0], Integer.parseInt(g[1])));
        }
        t.entries.add(Entry.of("lr_random_throwable", null, 30));
        t.entries.add(Entry.of("lr_random_consumable", null, 15));
        Entry apple = Entry.of("item", "minecraft:golden_apple", 15);
        t.entries.add(apple);
        Entry heal = Entry.of("item", "minecraft:splash_potion", 15);
        heal.nbt = "{Potion:\"minecraft:strong_healing\"}";
        heal.note = "soin instantane II";
        t.entries.add(heal);
        Entry regen = Entry.of("item", "minecraft:potion", 8);
        regen.nbt = "{Potion:\"minecraft:regeneration\"}";
        regen.note = "regeneration";
        t.entries.add(regen);
        return t;
    }

    public static Table get() {
        return table;
    }

    public static void load() {
        Table t = Json.load("loot.json", Table.class, BrLoot::defaults);
        if (t.entries == null) {
            t.entries = new ArrayList<>();
        }
        t.minItemsPerChest = Math.max(0, t.minItemsPerChest);
        t.maxItemsPerChest = Math.max(t.minItemsPerChest, t.maxItemsPerChest);
        table = t;
    }

    public static void save() {
        Json.save("loot.json", table);
    }

    /** Tire un objet au hasard. Retourne EMPTY si l'entree tiree ne peut pas etre fabriquee. */
    public static ItemStack roll(RandomSource random) {
        int total = 0;
        for (Entry e : table.entries) {
            total += Math.max(0, e.weight);
        }
        if (total <= 0) {
            return ItemStack.EMPTY;
        }
        int r = random.nextInt(total);
        for (Entry e : table.entries) {
            r -= Math.max(0, e.weight);
            if (r < 0) {
                ItemStack stack = build(e, random);
                BrRarity.of(e).apply(stack);
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    public static ItemStack build(Entry e, RandomSource random) {
        try {
            switch (String.valueOf(e.type)) {
                case "tacz_gun":
                    return TaczLoadoutBuilder.buildGunStack(e.id, null);
                case "tacz_attachment":
                    return TaczLoadoutBuilder.buildAttachmentStack(e.id);
                case "lr":
                    return LrCompat.build(e.id);
                case "lr_random_throwable": {
                    List<String> ids = LrCompat.throwableIds();
                    return ids.isEmpty() ? ItemStack.EMPTY : LrCompat.build(ids.get(random.nextInt(ids.size())));
                }
                case "lr_random_consumable": {
                    List<String> ids = LrCompat.consumableIds();
                    if (ids.isEmpty()) {
                        // Version de LR sans liste de consommables : soin vanilla a la place.
                        return new ItemStack(Items.GOLDEN_APPLE);
                    }
                    return LrCompat.build(ids.get(random.nextInt(ids.size())));
                }
                case "item": {
                    Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(e.id));
                    if (item == null || item == Items.AIR) {
                        return ItemStack.EMPTY;
                    }
                    ItemStack stack = new ItemStack(item, Math.max(1, e.count));
                    if (e.nbt != null && !e.nbt.isBlank()) {
                        stack.setTag(TagParser.parseTag(e.nbt));
                    }
                    return stack;
                }
                case "stack": {
                    CompoundTag tag = TagParser.parseTag(e.stack);
                    return ItemStack.of(tag);
                }
                default:
                    FrontlineMain.LOGGER.warn("[frontlinemain] type de loot inconnu : {}", e.type);
                    return ItemStack.EMPTY;
            }
        } catch (Exception ex) {
            FrontlineMain.LOGGER.warn("[frontlinemain] entree de loot invalide {} : {}", e.describe(), String.valueOf(ex));
            return ItemStack.EMPTY;
        }
    }

    /** Ajoute l'objet tenu en main, NBT compris. */
    public static Entry addStack(ItemStack held, int weight) {
        Entry e = new Entry();
        e.type = "stack";
        e.weight = Math.max(1, weight);
        e.stack = held.save(new CompoundTag()).toString();
        e.note = held.getHoverName().getString() + (held.getCount() > 1 ? " x" + held.getCount() : "");
        table.entries.add(e);
        save();
        return e;
    }
}
