package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CStreakMenu;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Catalogue des series et emplacements choisis par chaque joueur.
 * ACTIVES : compteur remis a zero a la mort. PASSIVES : compteur garde a la mort (jusqu'a la fin
 * de la partie), plus cheres ; il repart de zero apres la passive la plus chere equipee.
 * Debloquees d'office : Sprint et Radar. Les autres viennent des caisses (lot "streak", id = l'id ci-dessous),
 * stockees comme deblocage "streak:<id>".
 */
public final class StreakDefs {
    private StreakDefs() {
    }

    public static final int SLOTS = 3;

    public record Def(String id, String name, String desc, boolean passive, int cost, boolean free, String icon, String source) {
        // icon : "ns:objet" ou "ns:objet{NBT}" (ex. potion a effet).
    }

    public static final List<Def> ALL = List.of(
            new Def("sprint", "SPRINT", "Vitesse II pendant 30 s.", false, 3, true, "minecraft:splash_potion{Potion:\"minecraft:strong_swiftness\"}", ""),
            new Def("gilet", "GILET LOURD", "Absorption III 60 s et Résistance I 15 s.", false, 4, false, "minecraft:netherite_chestplate", "Caisse série 7 jours"),
            new Def("radar", "RADAR", "Ennemis à moins de 60 blocs en surbrillance 15 s, pour toi seul.", false, 5, true, "minecraft:spyglass", ""),
            new Def("frappe", "FRAPPE D'ARTILLERIE", "Désignateur (30 s) : marque un point, 6 obus y tombent après 2 s d'alerte.", false, 7, false, "minecraft:tnt", "Caisse Prototype"),
            new Def("helico", "HÉLICO DE COMBAT", "Mi-28 en orbite 3 min ; moniteur pour monter au poste du tireur : canon 30 mm et 4 missiles guidés.", false, 8, false, "superbwarfare:monitor", "Caisse série 30 jours"),
            new Def("soins", "SOINS D'ÉQUIPE", "Station à poser : régénère les alliés à 5 blocs pendant 20 s.", true, 6, false, "minecraft:splash_potion{Potion:\"minecraft:strong_healing\"}", "Caisse série 7 jours"),
            new Def("radar_equipe", "RADAR D'ÉQUIPE", "Toute ton équipe voit les ennemis pendant 20 s.", true, 8, false, "minecraft:recovery_compass", "Caisse série 30 jours"),
            new Def("iem", "IEM", "Ennemis : Obscurité et Lenteur pendant 8 s.", true, 10, false, "minecraft:echo_shard", "Caisse Prototype"),
            new Def("adrenaline", "ADRÉNALINE", "Toi et tes alliés : Vitesse I et Résistance I 30 s.", true, 12, false, "minecraft:totem_of_undying", "Caisse Prototype"),
            new Def("invisible", "INVISIBILITÉ TACTIQUE", "Invisible 10 s ; s'arrête dès que tu tires ou frappes.", false, 5, false, "minecraft:splash_potion{Potion:\"minecraft:long_invisibility\"}", "Caisse série 7 jours"),
            new Def("drone", "DRONE KAMIKAZE", "Drone Superb Warfare lié + moniteur + roquette à accrocher, 2 min.", false, 6, false, "superbwarfare:drone", "Caisse série 7 jours"),
            new Def("loups", "CHIENS D'ATTAQUE", "Chenil à poser : 3 chiens (faibles) en sortent et traquent les ennemis 40 s.", false, 9, false, "minecraft:bone", "Caisse série 30 jours"),
            new Def("bombardier", "BOMBARDIER", "Désignateur (30 s) : 10 explosions en ligne sur le point marqué.", false, 11, false, "minecraft:fire_charge", "Caisse Prototype"),
            new Def("fantome", "FANTÔME", "60 s invisible aux radars et à l'hélico ennemis.", true, 7, false, "minecraft:phantom_membrane", "Caisse série 30 jours"),
            new Def("balise", "BALISE DE RÉAPPARITION", "Balise lumineuse à poser (2 min) : tu réapparais dessus une fois. 3 coups ennemis la détruisent.",
                    false, 4, false, "minecraft:beacon", "Quête « Point de ralliement »"),
            new Def("ravito", "RAVITAILLEMENT", "Caisse à poser (60 s) : toi et tes alliés récupérez grenade et objets de classe.", true, 8, false, "minecraft:chest", "Caisse série 7 jours"),
            // Series de l'event de Noel : gagnees pendant l'event, gardees ensuite.
            new Def("cadeau", "CADEAU PIÉGÉ", "Pose un cadeau qui explose quand un ennemi s'approche (90 s).", false, 5, false,
                    "minecraft:red_shulker_box", "Event de Noël : caisse de Noël"),
            new Def("blizzard", "BLIZZARD", "Tous les ennemis gelés 8 s : ralentis, vue givrée.", false, 8, false,
                    "minecraft:powder_snow_bucket", "Event de Noël : caisse de Noël"),
            new Def("pere_noel", "LIVRAISON DU PÈRE NOËL", "Désignateur (30 s) : 8 cadeaux explosifs sur le point marqué, après 2 s de grelots.", false, 9, false,
                    "minecraft:bell", "Event de Noël : calendrier de l'Avent"),
            new Def("esprit", "ESPRIT DE NOËL", "Toi et tes alliés : Régénération I 20 s et 2 cœurs d'or.", true, 7, false,
                    "minecraft:spruce_sapling", "Event de Noël : caisse de Noël"));

    public static Def get(String id) {
        for (Def d : ALL) {
            if (d.id.equals(id)) {
                return d;
            }
        }
        return null;
    }

    public static String unlockKey(String id) {
        return "streak:" + id;
    }

    public static boolean isUnlocked(UUID player, Def d) {
        return d.free || UnlockManager.has(player, unlockKey(d.id));
    }

    // ------------------------------------------------------------------ emplacements

    private static final List<String> DEFAULT = List.of("sprint", "radar");
    private static Map<String, List<String>> loadouts = new HashMap<>();
    private static Path file;

    public static void loadData(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("fallenlegion").resolve("streaks.json");
        loadouts = new HashMap<>();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, List<String>> raw = Json.GSON.fromJson(r, new com.google.gson.reflect.TypeToken<Map<String, List<String>>>() {
                }.getType());
                if (raw != null) {
                    loadouts.putAll(raw);
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] streaks.json illisible", e);
            }
        }
    }

    private static void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("streaks.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.GSON.toJson(loadouts, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            FallenLegion.LOGGER.error("[FallenLegion] streaks.json non sauvegarde", e);
        }
    }

    /** Series equipees et debloquees, dans l'ordre choisi par le joueur. */
    public static List<Def> equipped(UUID player) {
        List<String> ids = loadouts.getOrDefault(player.toString(), DEFAULT);
        List<Def> out = new ArrayList<>();
        for (String id : ids) {
            Def d = get(id);
            if (d != null && isUnlocked(player, d) && !out.contains(d) && out.size() < SLOTS) {
                out.add(d);
            }
        }
        return out;
    }

    /** Enregistre un choix (ids inconnus, verrouilles ou en trop ignores). */
    public static void equip(ServerPlayer p, List<String> ids) {
        LinkedHashSet<String> keep = new LinkedHashSet<>();
        for (String id : ids) {
            Def d = get(id);
            if (d != null && isUnlocked(p.getUUID(), d) && keep.size() < SLOTS) {
                keep.add(id);
            }
        }
        loadouts.put(p.getUUID().toString(), new ArrayList<>(keep));
        save();
        sendMenu(p);
        Killstreaks.resync(p);
    }

    public static void sendMenu(ServerPlayer p) {
        List<S2CStreakMenu.Row> rows = new ArrayList<>();
        for (Def d : ALL) {
            rows.add(new S2CStreakMenu.Row(d.id, d.name, d.desc, d.passive, d.cost, d.icon, isUnlocked(p.getUUID(), d), d.source));
        }
        List<String> eq = new ArrayList<>();
        for (Def d : equipped(p.getUUID())) {
            eq.add(d.id);
        }
        FlNetwork.sendTo(p, new S2CStreakMenu(rows, eq));
    }
}
