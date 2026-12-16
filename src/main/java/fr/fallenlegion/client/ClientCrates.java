package fr.fallenlegion.client;

import com.codmatchmaking.client.TaczItemCache;
import fr.fallenlegion.net.S2CCrateRoll;
import fr.fallenlegion.net.S2CCrates;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

/** Etat du menu des caisses recu du serveur, et icones des lots. */
@OnlyIn(Dist.CLIENT)
public final class ClientCrates {
    private static S2CCrates state;
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private ClientCrates() {
    }

    public static S2CCrates state() {
        return state;
    }

    /** Nombre total de caisses (badge du bouton CAISSES). */
    public static int total() {
        int n = 0;
        if (state != null) {
            for (S2CCrates.Case c : state.cases) {
                n += c.count();
            }
        }
        return n;
    }

    public static void onState(S2CCrates msg) {
        state = msg;
        Minecraft mc = Minecraft.getInstance();
        if (msg.open && !(mc.screen instanceof CratesScreen)) {
            mc.setScreen(new CratesScreen());
        }
    }

    public static void onRoll(S2CCrateRoll msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof CratesScreen s) {
            s.startRoll(msg);
        } else {
            CratesScreen s = new CratesScreen();
            mc.setScreen(s);
            s.startRoll(msg);
        }
    }

    public static ItemStack icon(S2CCrates.Loot l) {
        String key = l.kind() + "|" + l.id() + "|" + l.icon() + "|" + l.label();
        ItemStack cached = ICONS.get(key);
        if (cached != null) {
            return cached;
        }
        ItemStack s = parse(l.icon());
        if (s.isEmpty() && l.kind() == 2 && !l.id().isEmpty()) {
            // Skin de couteau = objet LR Tactical (lrtactical:melee + NBT), pas une arme TaCZ.
            s = fr.fallenlegion.core.LrBridge.buildStack(l.id());
        }
        if (s.isEmpty() && (l.kind() == 1 || l.kind() == 2) && !l.id().isEmpty()) {
            try {
                ItemStack w = TaczItemCache.getWeaponStack(l.id());
                if (w != null && !w.isEmpty()) {
                    s = w;
                }
            } catch (Throwable ignored) {
                // gun pack pas encore charge : on reessaiera
                return new ItemStack(l.kind() == 2 ? Items.IRON_SWORD : Items.CROSSBOW);
            }
        }
        if (s.isEmpty() && (l.kind() == 1 || l.kind() == 2)) {
            // Arme pas (encore) trouvee : icone generique, sans la garder en cache.
            return new ItemStack(l.kind() == 2 ? Items.IRON_SWORD : Items.CROSSBOW);
        }
        if (s.isEmpty()) {
            String lab = l.label().toUpperCase(Locale.ROOT);
            s = new ItemStack(lab.contains("XP") || lab.contains("NIVEAU") ? Items.EXPERIENCE_BOTTLE
                    : l.kind() == 2 ? Items.IRON_SWORD : l.kind() == 1 ? Items.CROSSBOW : Items.PAPER);
        }
        ICONS.put(key, s);
        return s;
    }

    /** "ns:objet" ou "ns:objet{NBT}". */
    private static ItemStack parse(String spec) {
        if (spec == null || spec.isBlank()) {
            return ItemStack.EMPTY;
        }
        String id = spec.trim();
        String nbt = null;
        int brace = id.indexOf('{');
        if (brace > 0) {
            nbt = id.substring(brace);
            id = id.substring(0, brace);
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        Item item = rl == null ? null : ForgeRegistries.ITEMS.getValue(rl);
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        ItemStack s = new ItemStack(item);
        if (nbt != null) {
            try {
                s.setTag(TagParser.parseTag(nbt));
            } catch (Exception ignored) {
            }
        }
        return s;
    }
}
