package fr.fallenlegion;

import com.codmatchmaking.loadout.TaczLoadoutBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * Accessoires TaCZ de la Survie (caisses de ravitaillement, boutique) : tires dans le catalogue de
 * codmatchmaking, ou a defaut dans tous les accessoires des gun packs (index TaCZ).
 */
public final class SurvieAttachments {
    private SurvieAttachments() {
    }

    /** Types TaCZ : SCOPE (viseurs et lunettes), MUZZLE, GRIP, STOCK, LASER, EXTENDED_MAG. */
    public static final String[] TYPES = {"SCOPE", "MUZZLE", "GRIP", "STOCK", "LASER", "EXTENDED_MAG"};

    private static List<String> ids(String type) {
        List<String> out = new ArrayList<>();
        try {
            for (com.codmatchmaking.weapon.AttachmentDefinition d : com.codmatchmaking.weapon.WeaponRegistry.getInstance().getAllAttachments()) {
                if (type == null || type.equalsIgnoreCase(d.getAttachmentType())) {
                    out.add(d.getId());
                }
            }
        } catch (Throwable ignored) {
        }
        if (!out.isEmpty()) {
            return out;
        }
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI");
            @SuppressWarnings("unchecked")
            Set<Map.Entry<?, ?>> all = (Set<Map.Entry<?, ?>>) api.getMethod("getAllCommonAttachmentIndex").invoke(null);
            for (Map.Entry<?, ?> e : all) {
                Object pojo = e.getValue().getClass().getMethod("getPojo").invoke(e.getValue());
                boolean hidden = (Boolean) pojo.getClass().getMethod("isHidden").invoke(pojo);
                String t = String.valueOf(pojo.getClass().getMethod("getType").invoke(pojo));
                if (!hidden && !t.equalsIgnoreCase("NONE") && (type == null || type.equalsIgnoreCase(t))) {
                    out.add(e.getKey().toString());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Accessoire au hasard (type null = n'importe lequel), ou EMPTY. */
    public static ItemStack random(String type, RandomSource random) {
        List<String> ids = ids(type);
        for (int tries = 0; tries < 5 && !ids.isEmpty(); tries++) {
            String id = ids.get(random.nextInt(ids.size()));
            try {
                ItemStack s = TaczLoadoutBuilder.buildAttachmentStack(id);
                if (s != null && !s.isEmpty()) {
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        return ItemStack.EMPTY;
    }
}
