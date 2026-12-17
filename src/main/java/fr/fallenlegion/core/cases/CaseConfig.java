package fr.fallenlegion.core.cases;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.fallenlegion.core.LrBridge;
import fr.fallenlegion.core.skin.MiniJson;

/** Configuration des caisses : config/fallenlegion-cases.json (creee avec des exemples, a modifier a la main). */
public final class CaseConfig {

    /** Un palier de rarete (comme les couleurs de CS:GO). */
    public record Tier(String id, String label, int rgb, double weight, boolean broadcast) {}

    /** Un lot possible dans une caisse. */
    public static final class Loot {
        public String type;      // xp | weapon | knife | streak (id = id de serie, ex. "helico")
        public String id;        // weapon / knife
        public int amount;       // xp fixe
        public double percent;   // xp : % de l'XP du prochain niveau
        public String tier;
        public String label;
        public double weight = 1.0;

        public String displayLabel() {
            if (label != null && !label.isBlank()) {
                return label;
            }
            return switch (type) {
                case "xp" -> percent > 0 ? "+" + trim(percent) + "% de niveau" : "+" + amount + " XP";
                case "trim" -> fr.fallenlegion.Trims.label(id);
                default -> id;
            };
        }

        private static String trim(double d) {
            return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
    }

    public static final class Case {
        public String id;
        public String name;
        public final List<Loot> loot = new ArrayList<>();
    }

    public static final Map<String, Tier> TIERS = new LinkedHashMap<>();
    public static final Map<String, Case> CASES = new LinkedHashMap<>();
    /** XP donnee a la place d'un doublon (arme/couteau deja possede), en % de l'XP du prochain niveau. */
    public static double duplicateXpPercent = 40;

    private static boolean loaded;

    private CaseConfig() {}

    private static Path file() {
        return fr.fallenlegion.Legacy.config("cases.json");
    }

    public static synchronized void ensureLoaded() {
        if (!loaded) {
            reload();
        }
    }

    /** Relit le fichier. Renvoie la liste des avertissements. */
    public static synchronized List<String> reload() {
        loaded = true;
        List<String> warnings = new ArrayList<>();
        TIERS.clear();
        CASES.clear();
        try {
            if (!Files.exists(file())) {
                Files.createDirectories(file().getParent());
                Files.writeString(file(), defaultText());
            }
            Map<String, Object> root = MiniJson.obj(MiniJson.parse(Files.readString(file())));
            Map<String, Object> settings = root == null ? null : MiniJson.obj(root.get("settings"));
            if (settings != null) {
                duplicateXpPercent = MiniJson.num(settings.get("duplicateXpPercent"), duplicateXpPercent);
            }
            Map<String, Object> tiers = MiniJson.obj(root.get("tiers"));
            if (tiers != null) {
                for (Map.Entry<String, Object> e : tiers.entrySet()) {
                    Map<String, Object> t = MiniJson.obj(e.getValue());
                    String color = String.valueOf(t.getOrDefault("color", "FFFFFF")).replace("#", "");
                    int rgb;
                    try {
                        rgb = Integer.parseInt(color, 16);
                    } catch (NumberFormatException ex) {
                        warnings.add("Palier " + e.getKey() + " : couleur invalide '" + color + "'.");
                        rgb = 0xFFFFFF;
                    }
                    TIERS.put(e.getKey(), new Tier(e.getKey(), String.valueOf(t.getOrDefault("label", e.getKey())), rgb,
                            MiniJson.num(t.get("weight"), 1), Boolean.TRUE.equals(t.get("broadcast"))));
                }
            }
            Map<String, Object> cases = MiniJson.obj(root.get("cases"));
            if (cases != null) {
                for (Map.Entry<String, Object> e : cases.entrySet()) {
                    Map<String, Object> cm = MiniJson.obj(e.getValue());
                    Case c = new Case();
                    c.id = e.getKey().toLowerCase();
                    c.name = String.valueOf(cm.getOrDefault("name", e.getKey()));
                    List<Object> loot = MiniJson.list(cm.get("loot"));
                    if (loot != null) {
                        for (Object lo : loot) {
                            Map<String, Object> lm = MiniJson.obj(lo);
                            Loot l = new Loot();
                            l.type = String.valueOf(lm.getOrDefault("type", "")).toLowerCase();
                            l.id = lm.get("id") == null ? null : String.valueOf(lm.get("id"));
                            l.amount = (int) MiniJson.num(lm.get("amount"), 0);
                            l.percent = MiniJson.num(lm.get("percent"), 0);
                            l.tier = String.valueOf(lm.getOrDefault("tier", ""));
                            l.label = lm.get("label") == null ? null : String.valueOf(lm.get("label"));
                            l.weight = MiniJson.num(lm.get("weight"), 1);
                            String problem = validate(l);
                            if (problem != null) {
                                warnings.add("Caisse " + c.id + " : " + problem);
                            } else {
                                c.loot.add(l);
                            }
                        }
                    }
                    CASES.put(c.id, c);
                }
            }
        } catch (Exception e) {
            warnings.add("Lecture de fallenlegion-cases.json impossible : " + e);
        }
        for (String w : warnings) {
            LrBridge.LOGGER.warn("[FallenLegion] Caisses : {}", w);
        }
        return warnings;
    }

    private static String validate(Loot l) {
        if (!TIERS.containsKey(l.tier)) {
            return "palier inconnu '" + l.tier + "' (lot ignore)";
        }
        switch (l.type) {
            case "xp":
                if (l.amount <= 0 && l.percent <= 0) {
                    return "lot XP sans 'amount' ni 'percent' (ignore)";
                }
                return null;
            case "weapon":
            case "knife":
            case "streak":
            case "anim":
            case "trim":
                if (l.id == null || l.id.isBlank()) {
                    return "lot " + l.type + " sans 'id' (ignore)";
                }
                return null;
            default:
                return "type de lot inconnu '" + l.type + "' (xp, weapon, knife, streak, anim ou trim) (ignore)";
        }
    }

    private static String defaultText() {
        return """
                // Core - CAISSES. Fichier a modifier a la main, puis /tdmcase reload (pas besoin de redemarrer).
                //
                // "tiers" = les raretes (couleur de la roulette). "weight" = chance relative : plus c'est grand, plus c'est frequent.
                //   (valeurs par defaut = celles de CS:GO). "broadcast": true annonce le gain a tout le serveur.
                // "cases" = les caisses. Chaque lot ("loot") a un "type" :
                //   { "type": "xp",     "amount": 500,  "tier": "commun" }            -> 500 XP
                //   { "type": "xp",     "percent": 25,  "tier": "rare" }              -> 25% de l'XP du prochain niveau du joueur
                //   { "type": "weapon", "id": "tacz:ak47", "tier": "legendaire" }     -> debloque l'arme (id du registre COD Matchmaking)
                //   { "type": "knife",  "id": "knife_skins:dagger_prestige", "tier": "couteau" } -> skin de couteau (exclusif : cache aux autres)
                //   { "type": "trim",   "id": "pattern:dune", "tier": "rare" }      -> trim d'armure (motif "pattern:<id>" ou materiau "material:<id>", voir trims.json)
                //   facultatif sur chaque lot : "label": "nom affiche", "weight": 2 (chance relative dans son palier)
                // Niveaux : 450 XP du niveau 0 au 1, 50000 XP du niveau 99 au 100 -> utilise "percent" pour que les gains suivent le niveau.
                {
                  "settings": { "duplicateXpPercent": 40 },
                  "tiers": {
                    "commun":     { "label": "Commun",     "color": "B0C3D9", "weight": 7992, "broadcast": false },
                    "peucommun":  { "label": "Peu commun", "color": "5E98D9", "weight": 1598, "broadcast": false },
                    "rare":       { "label": "Rare",       "color": "4B69FF", "weight": 320,  "broadcast": false },
                    "epique":     { "label": "Epique",     "color": "8847FF", "weight": 64,   "broadcast": false },
                    "legendaire": { "label": "Legendaire", "color": "D32CE6", "weight": 26,   "broadcast": true },
                    "mythique":   { "label": "Mythique",   "color": "EB4B4B", "weight": 13,   "broadcast": true },
                    "couteau":    { "label": "Couteau",    "color": "FFD700", "weight": 26,   "broadcast": true }
                  },
                  "cases": {
                    "exemple": {
                      "name": "Caisse Exemple",
                      "loot": [
                        { "type": "xp", "amount": 100,  "tier": "commun" },
                        { "type": "xp", "percent": 10,  "tier": "commun" },
                        { "type": "xp", "percent": 20,  "tier": "peucommun" },
                        { "type": "xp", "percent": 40,  "tier": "rare" },
                        { "type": "xp", "percent": 100, "tier": "epique" },
                        { "type": "xp", "percent": 250, "tier": "legendaire" }
                      ]
                    }
                  }
                }
                """;
    }
}
