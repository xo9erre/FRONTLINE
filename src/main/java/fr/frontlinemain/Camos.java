package fr.frontlinemain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Camos gagnes aux kills, par arme (config/frontlinemain/camos.json).
 *
 * Chaque palier (Or a 100 kills, Diamant a 250...) :
 *  - colore le nom de l'arme dans la main et dans l'onglet STATS ARMES ;
 *  - lance ses commandes (communes a toutes les armes, plus celles propres a l'arme) : c'est la
 *    que se branche un vrai skin, ex. couteau : "tdmweapon give {player} knife_skins:karambit_or"
 *    (skin cree avec /tdmskin create de codlrfix puis passe en arme recompense).
 * Maitrise : quand {@code mastery.weapons} armes ont atteint le dernier palier.
 */
public final class Camos {
    private Camos() {
    }

    public static class Tier {
        public String name;
        public int kills;
        /** Couleur Minecraft : gold, aqua, light_purple, dark_purple, red... */
        public String color = "gold";
        public List<String> commands = new ArrayList<>();

        public Tier() {
        }

        Tier(String name, int kills, String color) {
            this.name = name;
            this.kills = kills;
            this.color = color;
        }
    }

    public static class Mastery {
        public String name = "Maitrise";
        public int weapons = 10;
        public List<String> commands = new ArrayList<>();
    }

    public static class Config {
        /** Types d'armes concernes (prefixe de la cle de stats : GunId = armes TaCZ, MeleeWeaponId = couteaux LR). */
        public List<String> weaponTypes = new ArrayList<>(List.of("GunId", "MeleeWeaponId"));
        public List<Tier> tiers = new ArrayList<>(List.of(
                new Tier("Or", 100, "gold"),
                new Tier("Diamant", 250, "aqua"),
                new Tier("Obsidienne", 500, "dark_purple")));
        /** Commandes en plus pour une arme precise : id de l'arme -> nom du palier -> commandes. */
        public Map<String, Map<String, List<String>>> weaponCommands = new LinkedHashMap<>();
        public Mastery mastery = new Mastery();
    }

    private static Config config = new Config();

    public static void load() {
        Config c = Json.load("camos.json", Config.class, Config::new);
        if (c.tiers == null) {
            c.tiers = new Config().tiers;
        }
        c.tiers.removeIf(t -> t == null || t.name == null);
        c.tiers.sort((a, b) -> Integer.compare(a.kills, b.kills));
        for (Tier t : c.tiers) {
            if (t.commands == null) {
                t.commands = new ArrayList<>();
            }
        }
        if (c.weaponTypes == null) {
            c.weaponTypes = new ArrayList<>(List.of("GunId", "MeleeWeaponId"));
        }
        if (c.weaponCommands == null) {
            c.weaponCommands = new LinkedHashMap<>();
        }
        if (c.mastery == null) {
            c.mastery = new Mastery();
        }
        if (c.mastery.commands == null) {
            c.mastery.commands = new ArrayList<>();
        }
        config = c;
        Json.save("camos.json", c);
    }

    public static Config get() {
        return config;
    }

    /** "GunId:tacz:ak47" -> "tacz:ak47" si le type est concerne, sinon null. */
    public static String weaponId(String statKey) {
        if (statKey == null) {
            return null;
        }
        int i = statKey.indexOf(':');
        if (i <= 0 || !config.weaponTypes.contains(statKey.substring(0, i))) {
            return null;
        }
        return statKey.substring(i + 1);
    }

    /** Palier atteint avec ce nombre de kills, ou null. */
    public static Tier tierFor(int kills) {
        Tier best = null;
        for (Tier t : config.tiers) {
            if (kills >= t.kills) {
                best = t;
            }
        }
        return best;
    }

    public static ChatFormatting color(Tier t) {
        ChatFormatting f = t == null ? null : ChatFormatting.getByName(t.color);
        return f == null || !f.isColor() ? ChatFormatting.GOLD : f;
    }

    /** Apres un kill compte : franchissement d'un palier et maitrise. */
    public static void onKill(ServerPlayer player, StatsStore.PlayerStats ps, String statKey, int kills) {
        String weapon = weaponId(statKey);
        if (weapon == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        for (Tier t : config.tiers) {
            if (kills != t.kills) {
                continue;
            }
            StatsStore.WeaponStat w = ps.weapons.get(statKey);
            player.sendSystemMessage(Component.literal("CAMO " + t.name.toUpperCase(java.util.Locale.ROOT) + " DEBLOQUE : ")
                    .withStyle(color(t), ChatFormatting.BOLD).append(weaponLabel(w, weapon)));
            Map<String, String> vars = Map.of("weapon", weapon, "tier", t.name);
            Grants.commands(server, t.commands, player.getName().getString(), vars);
            Map<String, List<String>> own = config.weaponCommands.get(weapon);
            if (own != null) {
                Grants.commands(server, own.get(t.name), player.getName().getString(), vars);
            }
            Challenges.progress(player, Challenges.Type.CAMOS, 1);
            if (t == config.tiers.get(config.tiers.size() - 1)) {
                checkMastery(player, ps);
            }
        }
    }

    private static void checkMastery(ServerPlayer player, StatsStore.PlayerStats ps) {
        if (config.tiers.isEmpty() || config.mastery.weapons <= 0) {
            return;
        }
        int top = config.tiers.get(config.tiers.size() - 1).kills;
        int count = 0;
        for (Map.Entry<String, StatsStore.WeaponStat> e : ps.weapons.entrySet()) {
            if (weaponId(e.getKey()) != null && e.getValue().kills >= top) {
                count++;
            }
        }
        if (count == config.mastery.weapons) {
            player.getServer().getPlayerList().broadcastSystemMessage(Component.literal(player.getName().getString()
                    + " obtient la " + config.mastery.name.toUpperCase(java.util.Locale.ROOT) + " !")
                    .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD), false);
            Grants.commands(player.getServer(), config.mastery.commands, player.getName().getString(), Map.of());
        }
    }

    /** Nom de l'arme (composant traduit cote client). */
    private static Component weaponLabel(StatsStore.WeaponStat w, String weapon) {
        if (w != null && w.name != null) {
            try {
                Component c = Component.Serializer.fromJson(w.name);
                if (c != null) {
                    return c;
                }
            } catch (Exception ignored) {
            }
        }
        return Component.literal(weapon);
    }

    /** Colore le nom des armes de l'inventaire selon leur camo (apres l'attribution d'une classe). */
    public static void decorate(ServerPlayer player) {
        StatsStore.PlayerStats ps = StatsStore.peek(player.getUUID());
        if (ps == null || config.tiers.isEmpty()) {
            return;
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            String key = StatsEvents.weaponKey(stack);
            if (weaponId(key) == null) {
                continue;
            }
            StatsStore.WeaponStat w = ps.weapons.get(key);
            Tier t = w == null ? null : tierFor(w.kills);
            if (t != null) {
                // Copie du composant (souvent une cle de traduction du gun pack, traduite cote client).
                stack.setHoverName(stack.getHoverName().copy().withStyle(s -> s.withColor(color(t)).withItalic(false)));
            }
        }
    }

    /** Nom du palier (ou "") pour l'onglet STATS ARMES. */
    public static String tierName(String statKey, int kills) {
        if (weaponId(statKey) == null) {
            return "";
        }
        Tier t = tierFor(kills);
        return t == null ? "" : t.name;
    }

    /** Couleur RGB du palier pour le client (0 = aucun). */
    public static int tierRgb(String statKey, int kills) {
        if (weaponId(statKey) == null) {
            return 0;
        }
        Tier t = tierFor(kills);
        Integer c = t == null ? null : color(t).getColor();
        return c == null ? 0 : c;
    }
}
