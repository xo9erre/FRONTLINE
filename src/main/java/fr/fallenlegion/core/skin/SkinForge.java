package fr.fallenlegion.core.skin;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * Fabrique de skins de couteaux LR Tactical.
 * A partir d'un couteau existant (dans un pack de tacz/ ou dans un jar de mods/), cree de NOUVEAUX objets qui reutilisent
 * le meme modele, la meme animation et les memes stats, avec une texture recoloree et/ou un contour.
 * Les skins sont ecrits dans un pack zip (tacz/knife_skins.zip) a installer comme les autres packs.
 */
public final class SkinForge {

    public static final String PACK_NS = "knife_skins";
    public static final String PACK_FILE = PACK_NS + ".zip";

    /** Erreur lisible par le joueur. */
    public static final class SkinException extends Exception {
        public SkinException(String message) {
            super(message);
        }
    }

    public record Result(String id, String zipPath, String label) {}

    /** Style d'une partie : preset de couleur (null = inchange) et contour facultatif. */
    private record Style(Preset preset, Patterns.Pattern pattern, Integer outlineRgb) {}

    /** Options d'une creation de skin. */
    private record Options(Style blade, Style handle, String name, double coupe, boolean inverse, String keyLabel) {}

    /** Un preset de coloration. mode : "hue" (remplace la teinte), "gray" (niveaux de gris), "keep" (garde les couleurs). */
    private record Preset(String label, String mode, float hue, float minSat, float satMul, float briMul) {}

    private static final Map<String, Preset> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("or", new Preset("Or", "hue", 45, 0.75f, 1.0f, 1.10f));
        PRESETS.put("rouge", new Preset("Rouge", "hue", 0, 0.80f, 1.0f, 1.0f));
        PRESETS.put("orange", new Preset("Orange", "hue", 25, 0.80f, 1.0f, 1.05f));
        PRESETS.put("jaune", new Preset("Jaune", "hue", 58, 0.80f, 1.0f, 1.10f));
        PRESETS.put("vert", new Preset("Vert", "hue", 125, 0.70f, 1.0f, 1.0f));
        PRESETS.put("toxique", new Preset("Toxique", "hue", 95, 0.90f, 1.0f, 1.15f));
        PRESETS.put("cyan", new Preset("Cyan", "hue", 180, 0.70f, 1.0f, 1.05f));
        PRESETS.put("bleu", new Preset("Bleu", "hue", 220, 0.75f, 1.0f, 1.0f));
        PRESETS.put("violet", new Preset("Violet", "hue", 275, 0.70f, 1.0f, 1.0f));
        PRESETS.put("rose", new Preset("Rose", "hue", 320, 0.60f, 1.0f, 1.10f));
        PRESETS.put("sang", new Preset("Sang", "hue", 0, 0.90f, 1.0f, 0.65f));
        PRESETS.put("glace", new Preset("Glace", "hue", 195, 0.35f, 1.0f, 1.20f));
        PRESETS.put("noir", new Preset("Noir", "gray", 0, 0, 0, 0.35f));
        PRESETS.put("blanc", new Preset("Blanc", "gray", 0, 0, 0, 1.45f));
        PRESETS.put("chrome", new Preset("Chrome", "gray", 0, 0, 0, 1.15f));
        PRESETS.put("contour", new Preset("Contour", "keep", 0, 0, 1.0f, 1.0f));
    }

    private SkinForge() {}

    public static List<String> presetNames() {
        List<String> names = new ArrayList<>(PRESETS.keySet());
        names.addAll(Patterns.ALL.keySet());
        names.add("prestige");
        return names;
    }

    public static List<String> colorNames() {
        return new ArrayList<>(PRESETS.keySet());
    }

    public static List<String> patternNames() {
        List<String> names = new ArrayList<>(Patterns.ALL.keySet());
        names.add("prestige");
        names.add("camo:rrggbb:rrggbb:rrggbb");
        return names;
    }

    // ------------------------------------------------------------------ sources de ressources

    /** Un conteneur de fichiers : zip, jar ou dossier. */
    private interface Source {
        byte[] read(String path) throws IOException;

        String describe();
    }

    private static final class ZipSource implements Source {
        private final Path file;

        ZipSource(Path file) {
            this.file = file;
        }

        @Override
        public byte[] read(String path) throws IOException {
            try (ZipFile z = new ZipFile(file.toFile())) {
                ZipEntry e = z.getEntry(path);
                if (e == null) {
                    return null;
                }
                try (var in = z.getInputStream(e)) {
                    return in.readAllBytes();
                }
            }
        }

        @Override
        public String describe() {
            return file.getFileName().toString();
        }
    }

    private static final class DirSource implements Source {
        private final Path dir;

        DirSource(Path dir) {
            this.dir = dir;
        }

        @Override
        public byte[] read(String path) throws IOException {
            Path p = dir.resolve(path);
            return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
        }

        @Override
        public String describe() {
            return dir.getFileName().toString();
        }
    }

    private static List<Path> packDirs() {
        List<Path> dirs = new ArrayList<>();
        for (String d : new String[]{"tacz", "config/tacz"}) {
            Path p = Path.of(d);
            if (Files.isDirectory(p)) {
                dirs.add(p);
            }
        }
        return dirs;
    }

    private static List<Source> sources() {
        List<Source> out = new ArrayList<>();
        for (Path dir : packDirs()) {
            try (Stream<Path> s = Files.list(dir)) {
                s.sorted().forEach(p -> {
                    String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (Files.isDirectory(p)) {
                        out.add(new DirSource(p));
                    } else if (n.endsWith(".zip")) {
                        out.add(new ZipSource(p));
                    }
                });
            } catch (IOException ignored) {
                // dossier illisible : on passe
            }
        }
        Path mods = Path.of("mods");
        if (Files.isDirectory(mods)) {
            try (Stream<Path> s = Files.list(mods)) {
                s.sorted().forEach(p -> {
                    if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                        out.add(new ZipSource(p));
                    }
                });
            } catch (IOException ignored) {
                // dossier illisible : on passe
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ creation

    private static Style parseStyle(String spec) throws SkinException {
        String presetPart = spec;
        Integer outline = null;
        int plus = spec.indexOf('+');
        if (plus >= 0) {
            presetPart = spec.substring(0, plus);
            String hex = spec.substring(plus + 1).replace("#", "");
            if (!hex.matches("[0-9a-fA-F]{6}")) {
                throw new SkinException("Couleur de contour invalide : '" + hex + "' (attendu 6 chiffres hexa, ex. ff00ff).");
            }
            outline = Integer.parseInt(hex, 16) | 0xFF000000;
        }
        String key = presetPart.toLowerCase(Locale.ROOT);
        Patterns.Pattern pattern = Patterns.ALL.get(key);
        if (pattern == null && key.startsWith("camo:")) {
            pattern = Patterns.custom(presetPart);
            if (pattern == null) {
                throw new SkinException("Camo perso invalide. Format : camo:rrggbb:rrggbb[:rrggbb[:rrggbb]]  ex. camo:ff0000:00ff00:0000ff");
            }
        }
        if (pattern != null) {
            return new Style(null, pattern, outline);
        }
        Preset preset = PRESETS.get(key);
        if (preset == null && key.matches("h\\d{1,3}")) {
            int deg = Integer.parseInt(key.substring(1)) % 360;
            preset = new Preset("Teinte " + deg, "hue", deg, 0.75f, 1.0f, 1.0f);
        }
        if (preset == null) {
            throw new SkinException("Couleur ou motif inconnu : '" + presetPart + "'. Utilise /tdmskin presets.");
        }
        if (preset.mode().equals("keep") && outline == null) {
            throw new SkinException("Le preset 'contour' demande une couleur : par exemple contour+00ffff.");
        }
        return new Style(preset, null, outline);
    }

    /** Lit les mots apres l'id du couteau : lame=... manche=... nom=... coupe=NN inverse, ou un seul style pour tout le couteau. */
    private static Options parseOptions(String[] tokens) throws SkinException {
        Style both = null;
        Style blade = null;
        Style handle = null;
        String name = null;
        double coupe = Double.NaN;
        boolean inverse = false;
        String keyBoth = null;
        String keyBlade = null;
        String keyHandle = null;
        boolean bladeSet = false;
        boolean handleSet = false;
        for (String t : tokens) {
            String low = t.toLowerCase(Locale.ROOT);
            if (low.startsWith("lame=") || low.startsWith("blade=")) {
                keyBlade = t.substring(t.indexOf('=') + 1);
                blade = parseStyle(keyBlade);
                bladeSet = true;
            } else if (low.startsWith("manche=") || low.startsWith("handle=")) {
                keyHandle = t.substring(t.indexOf('=') + 1);
                handle = parseStyle(keyHandle);
                handleSet = true;
            } else if (low.startsWith("nom=") || low.startsWith("name=")) {
                name = t.substring(t.indexOf('=') + 1);
            } else if (low.startsWith("coupe=")) {
                try {
                    coupe = Math.max(10, Math.min(90, Double.parseDouble(t.substring(6)))) / 100.0;
                } catch (NumberFormatException e) {
                    throw new SkinException("coupe=NN attend un nombre entre 10 et 90 (pourcentage de lame).");
                }
            } else if (low.equals("inverse")) {
                inverse = true;
            } else if (both == null && low.equals("prestige")) {
                // lame doree + manche blanc avec une etoile doree
                if (!bladeSet) {
                    blade = parseStyle("or");
                    keyBlade = "prestige";
                    bladeSet = true;
                }
                if (!handleSet) {
                    handle = parseStyle("etoile");
                    keyHandle = "prestige";
                    handleSet = true;
                }
            } else if (both == null && !t.contains("=")) {
                keyBoth = t;
                both = parseStyle(t);
            } else {
                throw new SkinException("Option inconnue : '" + t + "'. Exemples : or  |  lame=or manche=noir  |  lame=rouge+ffffff coupe=55");
            }
        }
        if (both == null && !bladeSet && !handleSet) {
            throw new SkinException("Il manque la couleur. Exemples : /tdmskin create lrtactical:karambit or   ou   lame=or manche=noir");
        }
        if (both != null) {
            if (!bladeSet) {
                blade = both;
                keyBlade = keyBoth;
            }
            if (!handleSet) {
                handle = both;
                keyHandle = keyBoth;
            }
        }
        String keyLabel;
        if (blade != null && blade == handle) {
            keyLabel = keyBoth != null ? keyBoth : keyBlade;
        } else {
            keyLabel = "prestige".equals(keyBlade) && "prestige".equals(keyHandle) ? "prestige"
                    : (blade != null ? "lame_" + keyBlade : "") + (blade != null && handle != null ? "_" : "")
                    + (handle != null ? "manche_" + keyHandle : "");
        }
        return new Options(blade, handle, name, coupe, inverse, keyLabel);
    }

    private static String styleLabel(Style s) {
        boolean keep = s.preset() != null && s.preset().mode().equals("keep");
        String base = s.pattern() != null ? s.pattern().label() : s.preset().label();
        return base + (s.outlineRgb() != null && !keep ? " (contour)" : "");
    }

    private static String modelPath(String modelId) {
        int c = modelId.indexOf(':');
        return "assets/" + (c > 0 ? modelId.substring(0, c) : "minecraft") + "/geo_models/" + modelId.substring(c + 1) + ".json";
    }

    /** Infos trouvees sur un couteau source. */
    private static final class Found {
        Source container;
        String display;
        String index;
        String texId;
        String slotId;
        String modelId;
        List<Source> sources;
    }

    private static Found locate(String knifeId) throws SkinException {
        int colon = knifeId.indexOf(':');
        if (colon <= 0 || colon == knifeId.length() - 1) {
            throw new SkinException("Id de couteau invalide (attendu : namespace:nom, ex. lrtactical:karambit).");
        }
        String ns = knifeId.substring(0, colon).toLowerCase(Locale.ROOT);
        String base = knifeId.substring(colon + 1).toLowerCase(Locale.ROOT);
        Found f = new Found();
        f.sources = sources();
        String displayPath = "assets/" + ns + "/display/melee/" + base + ".json";
        String indexPath = "data/" + ns + "/index/melee/" + base + ".json";
        byte[] displayBytes = null;
        for (Source s : f.sources) {
            try {
                byte[] d = s.read(displayPath);
                if (d != null) {
                    f.container = s;
                    displayBytes = d;
                    break;
                }
            } catch (IOException ignored) {
                // source illisible : suivante
            }
        }
        if (f.container == null) {
            throw new SkinException("Couteau introuvable : " + knifeId + " (cherche dans tacz/ et mods/). Verifie l'id avec la completion.");
        }
        byte[] indexBytes = null;
        try {
            indexBytes = f.container.read(indexPath);
            for (int i = 0; indexBytes == null && i < f.sources.size(); i++) {
                indexBytes = f.sources.get(i).read(indexPath);
            }
        } catch (IOException e) {
            throw new SkinException("Lecture de l'index du couteau impossible : " + e.getMessage());
        }
        if (indexBytes == null) {
            throw new SkinException("Index du couteau introuvable : " + indexPath);
        }
        f.display = new String(displayBytes, StandardCharsets.UTF_8);
        f.index = new String(indexBytes, StandardCharsets.UTF_8);
        f.texId = jsonString(f.display, "texture");
        f.slotId = jsonString(f.display, "slot_texture");
        f.modelId = jsonString(f.display, "model");
        if (f.texId == null) {
            throw new SkinException("Le couteau n'a pas de texture declaree dans son display.");
        }
        return f;
    }

    private static String readGeo(Found f) throws SkinException {
        if (f.modelId == null) {
            throw new SkinException("Le couteau n'a pas de modele declare dans son display.");
        }
        String path = modelPath(f.modelId);
        List<Source> order = new ArrayList<>();
        order.add(f.container);
        order.addAll(f.sources);
        for (Source s : order) {
            try {
                byte[] b = s.read(path);
                if (b != null) {
                    return new String(b, StandardCharsets.UTF_8);
                }
            } catch (IOException ignored) {
                // source suivante
            }
        }
        throw new SkinException("Modele introuvable : " + path);
    }

    private static String skinNameFor(String base, Options o) {
        String n = o.name() != null && !o.name().isBlank() ? o.name().toLowerCase(Locale.ROOT) : base + "_" + o.keyLabel();
        return n.replaceAll("[^a-z0-9_]", "_").replaceAll("_+", "_");
    }

    /**
     * Cree un skin = un NOUVEL objet (nouvel id knife_skins:xxx) qui reutilise le modele du couteau d'origine
     * avec une texture recoloree par partie (lame / manche) et/ou un contour.
     *
     * @param knifeId id du couteau de base, ex. lrtactical:karambit
     * @param tokens  options : "or" | "lame=or manche=noir" | "lame=rouge+ffffff" | "nom=..." | "coupe=55" | "inverse"
     */
    public static Result create(String knifeId, String[] tokens) throws SkinException {
        Options o = parseOptions(tokens);
        String base = knifeId.substring(knifeId.indexOf(':') + 1).toLowerCase(Locale.ROOT);
        Found f = locate(knifeId);
        String skinName = skinNameFor(base, o);

        BufferedImage uv = loadTexture(f.sources, f.container, f.texId);
        BufferedImage slot = f.slotId == null ? null : loadTexture(f.sources, f.container, f.slotId);

        boolean plainUniform = o.blade() != null && o.blade() == o.handle() && o.blade().pattern() == null;
        ModelParts.Map2D uvMap = null;
        ModelParts.Map2D slotMap = null;
        if (!plainUniform) {
            ModelParts parts;
            try {
                double coupe = o.coupe();
                if (Double.isNaN(coupe) && slot != null) {
                    coupe = ModelParts.autoCoupeFromIcon(slot, o.inverse());
                }
                parts = ModelParts.analyze(readGeo(f), coupe, o.inverse());
            } catch (SkinException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new SkinException("Impossible d'analyser le modele pour separer lame et manche (" + e.getMessage() + ").");
            }
            if (hasPattern(o.blade()) || hasPattern(o.handle())) {
                uv = upscaleFor(uv, parts.texW);
            }
            uvMap = parts.textureMap(uv);
            slotMap = slot == null ? null : parts.iconMap(slot, o.inverse());
        }
        applyStyles(uv, uvMap, o.blade(), o.handle());
        applyOutlinesUv(uv, uvMap, o.blade(), o.handle());
        if (slot != null) {
            applyStyles(slot, slotMap, o.blade(), o.handle());
            slot = applyOutlinesIcon(slot, slotMap, o.blade(), o.handle(), Math.max(1, slot.getWidth() / 64));
        }

        String newTexId = PACK_NS + ":melee/" + skinName + "_uv";
        String newSlotId = PACK_NS + ":melee/slot/" + skinName;
        String newDisplay = replaceJsonString(f.display, "texture", newTexId);
        if (f.slotId != null) {
            newDisplay = replaceJsonString(newDisplay, "slot_texture", newSlotId);
        }
        String itemKey = "item." + PACK_NS + "." + skinName;
        String newIndex = replaceJsonString(f.index, "name", itemKey);
        newIndex = replaceJsonString(newIndex, "tooltip", itemKey + ".desc");

        String label;
        if ("prestige".equals(o.keyLabel())) {
            label = prettify(base) + " Prestige";
        } else if (o.blade() != null && o.blade() == o.handle()) {
            label = prettify(base) + " " + styleLabel(o.blade());
        } else {
            label = prettify(base) + " (" + (o.blade() != null ? "lame " + styleLabel(o.blade()) : "")
                    + (o.blade() != null && o.handle() != null ? ", " : "")
                    + (o.handle() != null ? "manche " + styleLabel(o.handle()) : "") + ")";
        }
        Map<String, byte[]> add = new LinkedHashMap<>();
        try {
            add.put("assets/" + PACK_NS + "/textures/melee/" + skinName + "_uv.png", png(uv));
            if (slot != null) {
                add.put("assets/" + PACK_NS + "/textures/melee/slot/" + skinName + ".png", png(slot));
            }
        } catch (IOException e) {
            throw new SkinException("Ecriture des images impossible : " + e.getMessage());
        }
        add.put("assets/" + PACK_NS + "/display/melee/" + skinName + ".json", newDisplay.getBytes(StandardCharsets.UTF_8));
        add.put("data/" + PACK_NS + "/index/melee/" + skinName + ".json", newIndex.getBytes(StandardCharsets.UTF_8));
        String zip = writeToPack(f, add, itemKey, label, "Skin de " + prettify(base) + ".");
        return new Result(PACK_NS + ":" + skinName, zip, label);
    }

    /**
     * Cree un NOUVEL objet avec une COPIE du modele (a retoucher dans Blockbench) : id knife_skins:nom.
     * Les fichiers a editer sont ecrits dans skin_atelier/nom/.
     */
    public static Result createModel(String knifeId, String name) throws SkinException {
        String skinName = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_").replaceAll("_+", "_");
        if (skinName.isBlank()) {
            throw new SkinException("Nom invalide.");
        }
        String base = knifeId.substring(knifeId.indexOf(':') + 1).toLowerCase(Locale.ROOT);
        Found f = locate(knifeId);
        String geo = readGeo(f);
        BufferedImage uv = loadTexture(f.sources, f.container, f.texId);
        BufferedImage slot = f.slotId == null ? null : loadTexture(f.sources, f.container, f.slotId);

        String newModelId = PACK_NS + ":melee/" + skinName + "_geo";
        String newTexId = PACK_NS + ":melee/" + skinName + "_uv";
        String newSlotId = PACK_NS + ":melee/slot/" + skinName;
        String newDisplay = replaceJsonString(f.display, "model", newModelId);
        newDisplay = replaceJsonString(newDisplay, "texture", newTexId);
        if (f.slotId != null) {
            newDisplay = replaceJsonString(newDisplay, "slot_texture", newSlotId);
        }
        String itemKey = "item." + PACK_NS + "." + skinName;
        String newIndex = replaceJsonString(f.index, "name", itemKey);
        newIndex = replaceJsonString(newIndex, "tooltip", itemKey + ".desc");
        String label = prettify(skinName) + " (modele)";

        Map<String, byte[]> add = new LinkedHashMap<>();
        try {
            add.put("assets/" + PACK_NS + "/geo_models/melee/" + skinName + "_geo.json", geo.getBytes(StandardCharsets.UTF_8));
            add.put("assets/" + PACK_NS + "/textures/melee/" + skinName + "_uv.png", png(uv));
            if (slot != null) {
                add.put("assets/" + PACK_NS + "/textures/melee/slot/" + skinName + ".png", png(slot));
            }
            add.put("assets/" + PACK_NS + "/display/melee/" + skinName + ".json", newDisplay.getBytes(StandardCharsets.UTF_8));
            add.put("data/" + PACK_NS + "/index/melee/" + skinName + ".json", newIndex.getBytes(StandardCharsets.UTF_8));

            Path dir = ATELIER.resolve(skinName);
            Files.createDirectories(dir);
            Files.write(dir.resolve(skinName + "_geo.json"), geo.getBytes(StandardCharsets.UTF_8));
            Files.write(dir.resolve(skinName + "_uv.png"), png(uv));
            if (slot != null) {
                Files.write(dir.resolve(skinName + "_icone.png"), png(slot));
            }
            Files.writeString(dir.resolve("LISEZMOI.txt"), readme(skinName, base));
        } catch (IOException e) {
            throw new SkinException("Ecriture impossible : " + e.getMessage());
        }
        String zip = writeToPack(f, add, itemKey, label, "Variante de modele de " + prettify(base) + ".");
        return new Result(PACK_NS + ":" + skinName, zip, label);
    }

    private static String readme(String name, String base) {
        return "ATELIER - " + name + " (copie du modele de " + base + ")\n"
                + "=====================================================\n\n"
                + "1) Ouvre https://web.blockbench.net (rien a installer).\n"
                + "2) File > Open Model : choisis " + name + "_geo.json (format Bedrock / GeckoLib).\n"
                + "3) Panneau Textures : Import Texture : choisis " + name + "_uv.png (tu peux aussi la peindre dans l'onglet Paint).\n"
                + "4) Modifie les cubes : deplacer, redimensionner, ajouter des cubes. Les modeles de LR sont faits de beaucoup de petits cubes.\n"
                + "   IMPORTANT : garde les noms des groupes (os) existants : 'weapon', 'root', etc. Les animations s'y accrochent.\n"
                + "   N'efface pas les groupes de main (righthand_pos / lefthand_pos) : ils placent les mains.\n"
                + "5) Sauvegarde : File > Export > Export Bedrock Geometry, nomme le fichier " + name + "_geo.json\n"
                + "   et la texture (clic droit sur la texture > Save As) " + name + "_uv.png.\n"
                + "6) Remplace les deux fichiers dans ce dossier (skin_atelier/" + name + "/) sur le serveur.\n"
                + "7) Dans le jeu : /tdmskin apply " + name + "\n"
                + "8) Redemarre le serveur et redistribue tacz/" + PACK_FILE + " aux joueurs.\n\n"
                + "Facultatif : " + name + "_icone.png est l'icone d'inventaire (256x256). Remplace-la pour changer l'icone.\n";
    }

    /**
     * Reprend les fichiers modifies dans skin_atelier/nom/ et les met dans le pack.
     * Renvoie la liste des avertissements (os manquants...).
     */
    public static List<String> applyModel(String name) throws SkinException {
        String skinName = name.toLowerCase(Locale.ROOT);
        Path dir = ATELIER.resolve(skinName);
        Path geoFile = dir.resolve(skinName + "_geo.json");
        if (!Files.isRegularFile(geoFile)) {
            throw new SkinException("Fichier introuvable : " + geoFile.toString().replace('\\', '/') + " (cree d'abord le modele avec /tdmskin model).");
        }
        List<String> warnings = new ArrayList<>();
        try {
            String geo = Files.readString(geoFile);
            if (!geo.contains("minecraft:geometry")) {
                throw new SkinException("Ce n'est pas un modele Bedrock valide (il manque 'minecraft:geometry'). Exporte avec File > Export > Export Bedrock Geometry.");
            }
            // os attendus = ceux du modele d'origine dans le pack
            Path zipPath = packZipPath();
            Map<String, byte[]> files = Files.exists(zipPath) ? readZip(zipPath) : new LinkedHashMap<>();
            String geoPath = "assets/" + PACK_NS + "/geo_models/melee/" + skinName + "_geo.json";
            byte[] old = files.get(geoPath);
            if (old == null) {
                throw new SkinException("Le modele '" + skinName + "' n'existe pas dans le pack : cree-le d'abord avec /tdmskin model.");
            }
            java.util.Set<String> oldBones = boneNames(new String(old, StandardCharsets.UTF_8));
            java.util.Set<String> newBones = boneNames(geo);
            for (String b : oldBones) {
                if (!newBones.contains(b)) {
                    warnings.add("Os manquant : '" + b + "' (les animations en ont besoin, le couteau peut mal s'animer).");
                }
            }
            files.put(geoPath, geo.getBytes(StandardCharsets.UTF_8));
            Path uvFile = dir.resolve(skinName + "_uv.png");
            if (Files.isRegularFile(uvFile)) {
                files.put("assets/" + PACK_NS + "/textures/melee/" + skinName + "_uv.png", Files.readAllBytes(uvFile));
            }
            Path iconFile = dir.resolve(skinName + "_icone.png");
            if (Files.isRegularFile(iconFile)) {
                files.put("assets/" + PACK_NS + "/textures/melee/slot/" + skinName + ".png", Files.readAllBytes(iconFile));
            }
            writeZip(zipPath, files);
        } catch (IOException e) {
            throw new SkinException("Lecture/ecriture impossible : " + e.getMessage());
        }
        return warnings;
    }

    private static java.util.Set<String> boneNames(String geo) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        Map<String, Object> root = MiniJson.obj(MiniJson.parse(geo));
        Map<String, Object> g = MiniJson.obj(MiniJson.list(root.get("minecraft:geometry")).get(0));
        for (Object bo : MiniJson.list(g.get("bones"))) {
            names.add(String.valueOf(MiniJson.obj(bo).get("name")));
        }
        return names;
    }

    /** Apercu : icone avec la lame en rouge et le manche en bleu, ecrite dans skin_atelier/. Renvoie le chemin et le pourcentage de lame. */
    public static String preview(String knifeId, String[] tokens) throws SkinException {
        Double coupe = Double.NaN;
        boolean inverse = false;
        for (String t : tokens) {
            String low = t.toLowerCase(Locale.ROOT);
            if (low.startsWith("coupe=")) {
                try {
                    coupe = Math.max(10, Math.min(90, Double.parseDouble(t.substring(6)))) / 100.0;
                } catch (NumberFormatException e) {
                    throw new SkinException("coupe=NN attend un nombre entre 10 et 90.");
                }
            } else if (low.equals("inverse")) {
                inverse = true;
            }
        }
        Found f = locate(knifeId);
        BufferedImage slot = f.slotId == null ? null : loadTexture(f.sources, f.container, f.slotId);
        if (slot == null) {
            throw new SkinException("Ce couteau n'a pas d'icone a previsualiser.");
        }
        if (Double.isNaN(coupe)) {
            coupe = ModelParts.autoCoupeFromIcon(slot, inverse);
        }
        ModelParts parts = ModelParts.analyze(readGeo(f), coupe, inverse);
        int[][] mask = parts.iconMap(slot, inverse).part;
        BufferedImage out = new BufferedImage(slot.getWidth(), slot.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < slot.getHeight(); y++) {
            for (int x = 0; x < slot.getWidth(); x++) {
                int p = mask[x][y];
                if (p == ModelParts.BLADE) {
                    out.setRGB(x, y, 0xFFE63C3C);
                } else if (p == ModelParts.HANDLE) {
                    out.setRGB(x, y, 0xFF3C6EE6);
                } else {
                    out.setRGB(x, y, 0xFF3C3C46);
                }
            }
        }
        try {
            Files.createDirectories(ATELIER);
            String file = "apercu_" + knifeId.replace(':', '_') + ".png";
            Files.write(ATELIER.resolve(file), png(out));
            return "skin_atelier/" + file + "|" + Math.round(parts.coupe * 100);
        } catch (IOException e) {
            throw new SkinException("Ecriture de l'apercu impossible : " + e.getMessage());
        }
    }

    private static Path packZipPath() {
        Path outDir = packDirs().isEmpty() ? Path.of("tacz") : packDirs().get(0);
        return outDir.resolve(PACK_FILE);
    }

    /** Ecrit les fichiers dans le pack (zip), avec meta et textes de langue. Renvoie le chemin du zip. */
    private static String writeToPack(Found f, Map<String, byte[]> add, String itemKey, String label, String desc) throws SkinException {
        Path zip = packZipPath();
        try {
            Files.createDirectories(zip.getParent());
            Map<String, byte[]> files = Files.exists(zip) ? readZip(zip) : new LinkedHashMap<>();
            if (!files.containsKey("gunpack.meta.json")) {
                files.put("gunpack.meta.json", metaFor(f.sources, f.container).getBytes(StandardCharsets.UTF_8));
            }
            files.putAll(add);
            for (String lang : new String[]{"en_us", "fr_fr"}) {
                String path = "assets/" + PACK_NS + "/lang/" + lang + ".json";
                Map<String, String> entries = files.containsKey(path) ? parseLang(new String(files.get(path), StandardCharsets.UTF_8))
                        : new LinkedHashMap<>();
                entries.put(itemKey, label);
                entries.put(itemKey + ".desc", desc);
                files.put(path, writeLang(entries).getBytes(StandardCharsets.UTF_8));
            }
            writeZip(zip, files);
        } catch (IOException e) {
            throw new SkinException("Ecriture du pack impossible : " + e.getMessage());
        }
        return zip.toString().replace('\\', '/');
    }

    // ------------------------------------------------------------------ application des styles par partie

    private static final Path ATELIER = Path.of("skin_atelier");

    private static Style styleFor(int part, Style blade, Style handle) {
        return part == ModelParts.HANDLE ? handle : blade;
    }

    /** Recolore / peint chaque pixel selon sa partie (carte null = tout le couteau avec le style de la lame). */
    private static void applyStyles(BufferedImage img, ModelParts.Map2D map, Style blade, Style handle) {
        Patterns.Ctx bladeCtx = ctxFor(img, map, ModelParts.BLADE);
        Patterns.Ctx handleCtx = ctxFor(img, map, ModelParts.HANDLE);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                int a = argb >>> 24;
                if (a == 0) {
                    continue;
                }
                int part = map == null ? ModelParts.BLADE : map.part[x][y];
                Style st = map == null ? blade : styleFor(part, blade, handle);
                if (st == null) {
                    continue;
                }
                if (st.pattern() != null) {
                    if (map == null) {
                        continue;
                    }
                    Patterns.Ctx c = part == ModelParts.HANDLE ? handleCtx : bladeCtx;
                    int rgb = st.pattern().fn().rgb(map.x[x][y], map.y[x][y], c);
                    img.setRGB(x, y, (a << 24) | shade(rgb, argb));
                } else if (!st.preset().mode().equals("keep")) {
                    img.setRGB(x, y, recolor(argb, st.preset()));
                }
            }
        }
    }

    /** Centre (x, y) et demi-longueur d'une partie, dans les coordonnees des motifs. */
    private static Patterns.Ctx ctxFor(BufferedImage img, ModelParts.Map2D map, int part) {
        if (map == null) {
            return new Patterns.Ctx(0, 0, 0.5);
        }
        double sy = 0;
        double n = 0;
        double minX = 1e9;
        double maxX = -1e9;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 0 && map.part[x][y] == part) {
                    sy += map.y[x][y];
                    n++;
                    minX = Math.min(minX, map.x[x][y]);
                    maxX = Math.max(maxX, map.x[x][y]);
                }
            }
        }
        if (n == 0) {
            return new Patterns.Ctx(0.5, 0, 0.25);
        }
        return new Patterns.Ctx((minX + maxX) / 2, sy / n, (maxX - minX) / 2);
    }

    /** Applique l'ombrage d'origine (reliefs, aretes) sur la couleur du motif. */
    private static int shade(int rgb, int originalArgb) {
        float lum = (0.299f * ((originalArgb >> 16) & 255) + 0.587f * ((originalArgb >> 8) & 255) + 0.114f * (originalArgb & 255)) / 255f;
        float k = 0.55f + 0.45f * Math.min(1f, lum * 1.6f);
        int r = Math.min(255, Math.round(((rgb >> 16) & 255) * k));
        int g = Math.min(255, Math.round(((rgb >> 8) & 255) * k));
        int b = Math.min(255, Math.round((rgb & 255) * k));
        return (r << 16) | (g << 8) | b;
    }

    private static int recolor(int argb, Preset p) {
        int a = argb >>> 24;
        float[] hsb = Color.RGBtoHSB((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, null);
        float h = hsb[0];
        float s = hsb[1];
        float v = hsb[2];
        if (p.mode().equals("gray")) {
            s = 0;
            v = clamp(v * p.briMul());
        } else {
            h = p.hue() / 360f;
            s = clamp(Math.max(s * p.satMul(), p.minSat()));
            // les zones sombres (ombres de la lame) gardent une vraie couleur au lieu de virer au noir
            v = clamp((0.30f + 0.70f * v) * p.briMul());
        }
        return (a << 24) | (Color.HSBtoRGB(h, s, v) & 0x00FFFFFF);
    }

    private static void applyOutlinesUv(BufferedImage img, ModelParts.Map2D map, Style blade, Style handle) {
        boolean any = (blade != null && blade.outlineRgb() != null) || (handle != null && handle.outlineRgb() != null);
        if (!any) {
            return;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[][] colors = new int[w][h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) == 0) {
                    continue;
                }
                boolean edge = alphaAt(img, x - 1, y) == 0 || alphaAt(img, x + 1, y) == 0 || alphaAt(img, x, y - 1) == 0 || alphaAt(img, x, y + 1) == 0;
                if (edge) {
                    Style st = map == null ? blade : styleFor(map.part[x][y], blade, handle);
                    if (st != null && st.outlineRgb() != null) {
                        colors[x][y] = st.outlineRgb();
                    }
                }
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (colors[x][y] != 0) {
                    img.setRGB(x, y, colors[x][y]);
                }
            }
        }
    }

    private static BufferedImage applyOutlinesIcon(BufferedImage img, ModelParts.Map2D map, Style blade, Style handle, int r) {
        boolean any = (blade != null && blade.outlineRgb() != null) || (handle != null && handle.outlineRgb() != null);
        if (!any) {
            return img;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                if ((argb >>> 24) > 0) {
                    out.setRGB(x, y, argb);
                    continue;
                }
                int bestD = Integer.MAX_VALUE;
                int bestPart = ModelParts.UNUSED;
                for (int dy = -r; dy <= r; dy++) {
                    for (int dx = -r; dx <= r; dx++) {
                        int d2 = dx * dx + dy * dy;
                        if (d2 <= r * r && d2 < bestD && alphaAt(img, x + dx, y + dy) > 0) {
                            bestD = d2;
                            bestPart = map == null ? ModelParts.BLADE : map.part[x + dx][y + dy];
                        }
                    }
                }
                if (bestD != Integer.MAX_VALUE) {
                    Style st = styleFor(bestPart, blade, handle);
                    if (st != null && st.outlineRgb() != null) {
                        out.setRGB(x, y, st.outlineRgb());
                    }
                }
            }
        }
        return out;
    }

    /** Enregistre les skins dans COD Matchmaking (categorie ITEMS) pour qu'ils apparaissent dans les loadouts. Renvoie le nombre d'ajouts. */
    public static int registerInMatchmaking() {
        int added = 0;
        try {
            Map<String, String> labels = new LinkedHashMap<>();
            for (Path dir : packDirs()) {
                Path zip = dir.resolve(PACK_FILE);
                if (!Files.exists(zip)) {
                    continue;
                }
                Map<String, byte[]> files = readZip(zip);
                String lang = "assets/" + PACK_NS + "/lang/en_us.json";
                Map<String, String> names = files.containsKey(lang) ? parseLang(new String(files.get(lang), StandardCharsets.UTF_8))
                        : new LinkedHashMap<>();
                for (String id : listSkins()) {
                    labels.put(id, names.getOrDefault("item." + PACK_NS + "." + id.substring(PACK_NS.length() + 1), id));
                }
            }
            // On n'ajoute que les skins que LR Tactical connait deja (pack charge au demarrage) : sinon l'icone serait "manquante".
            java.util.Set<String> known = new java.util.HashSet<>(fr.fallenlegion.core.LrBridge.meleeIds());
            labels.keySet().removeIf(id -> !known.contains(id));
            if (labels.isEmpty()) {
                return 0;
            }
            ClassLoader cl = SkinForge.class.getClassLoader();
            Class<?> regClass = Class.forName("com.codmatchmaking.weapon.WeaponRegistry", true, cl);
            Class<?> catClass = Class.forName("com.codmatchmaking.weapon.WeaponCategory", true, cl);
            Object reg = regClass.getMethod("getInstance").invoke(null);
            Object items = catClass.getField("ITEMS").get(null);
            java.lang.reflect.Method get = regClass.getMethod("getWeapon", String.class);
            java.lang.reflect.Method register = regClass.getMethod("registerWeapon", String.class, String.class, int.class, catClass);
            for (Map.Entry<String, String> e : labels.entrySet()) {
                if (get.invoke(reg, e.getKey()) == null) {
                    register.invoke(reg, e.getKey(), e.getValue(), 0, items);
                    added++;
                }
            }
        } catch (Throwable t) {
            fr.fallenlegion.core.LrBridge.LOGGER.warn("[FallenLegion] Enregistrement des skins dans COD Matchmaking impossible : {}", String.valueOf(t));
        }
        return added;
    }

    /** Liste les skins deja crees (ids). */
    public static List<String> listSkins() {
        List<String> ids = new ArrayList<>();
        for (Path dir : packDirs()) {
            Path zip = dir.resolve(PACK_FILE);
            if (Files.exists(zip)) {
                try {
                    for (String path : readZip(zip).keySet()) {
                        String prefix = "data/" + PACK_NS + "/index/melee/";
                        if (path.startsWith(prefix) && path.endsWith(".json")) {
                            ids.add(PACK_NS + ":" + path.substring(prefix.length(), path.length() - 5));
                        }
                    }
                } catch (IOException ignored) {
                    // zip illisible
                }
            }
        }
        return ids;
    }

    /** Supprime un skin du pack. Renvoie true s'il existait. */
    public static boolean remove(String skinId) throws SkinException {
        if (!skinId.startsWith(PACK_NS + ":")) {
            throw new SkinException("Seuls les skins " + PACK_NS + ":... peuvent etre supprimes.");
        }
        String name = skinId.substring(PACK_NS.length() + 1);
        boolean removed = false;
        for (Path dir : packDirs()) {
            Path zip = dir.resolve(PACK_FILE);
            if (!Files.exists(zip)) {
                continue;
            }
            try {
                Map<String, byte[]> files = readZip(zip);
                String[] paths = {
                        "assets/" + PACK_NS + "/geo_models/melee/" + name + "_geo.json",
                        "assets/" + PACK_NS + "/textures/melee/" + name + "_uv.png",
                        "assets/" + PACK_NS + "/textures/melee/slot/" + name + ".png",
                        "assets/" + PACK_NS + "/display/melee/" + name + ".json",
                        "data/" + PACK_NS + "/index/melee/" + name + ".json"};
                for (String p : paths) {
                    removed |= files.remove(p) != null;
                }
                String key = "item." + PACK_NS + "." + name;
                for (String lang : new String[]{"en_us", "fr_fr"}) {
                    String lp = "assets/" + PACK_NS + "/lang/" + lang + ".json";
                    if (files.containsKey(lp)) {
                        Map<String, String> e = parseLang(new String(files.get(lp), StandardCharsets.UTF_8));
                        e.remove(key);
                        e.remove(key + ".desc");
                        files.put(lp, writeLang(e).getBytes(StandardCharsets.UTF_8));
                    }
                }
                writeZip(zip, files);
            } catch (IOException e) {
                throw new SkinException("Mise a jour du pack impossible : " + e.getMessage());
            }
        }
        return removed;
    }

    // ------------------------------------------------------------------ textes JSON (avec commentaires : on ne parse pas)

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("(?m)^[^/\\n]*\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static String replaceJsonString(String json, String key, String value) {
        Pattern p = Pattern.compile("(?m)^([^/\\n]*\"" + Pattern.quote(key) + "\"\\s*:\\s*\")[^\"]*(\")");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            return json;
        }
        return m.replaceFirst(Matcher.quoteReplacement(m.group(1)) + Matcher.quoteReplacement(value) + Matcher.quoteReplacement(m.group(2)));
    }

    private static String prettify(String s) {
        StringBuilder sb = new StringBuilder();
        for (String w : s.split("_")) {
            if (!w.isEmpty()) {
                sb.append(sb.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    private static Map<String, String> parseLang(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    private static String writeLang(Map<String, String> entries) {
        StringBuilder sb = new StringBuilder("{\n");
        int i = 0;
        for (Map.Entry<String, String> e : entries.entrySet()) {
            sb.append("  \"").append(e.getKey()).append("\": \"").append(e.getValue().replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            sb.append(++i < entries.size() ? ",\n" : "\n");
        }
        return sb.append("}\n").toString();
    }

    /**
     * Prend un gunpack.meta.json deja valide pour TACZ (celui du pack du couteau, sinon n'importe quel pack de tacz/)
     * en changeant le namespace et le nom. Sans modele, utilise un meta minimal.
     */
    private static String metaFor(List<Source> sources, Source container) {
        List<Source> order = new ArrayList<>();
        order.add(container);
        order.addAll(sources);
        for (Source s : order) {
            try {
                byte[] raw = s.read("gunpack.meta.json");
                if (raw != null) {
                    String meta = new String(raw, StandardCharsets.UTF_8);
                    meta = meta.replaceFirst("\"namespace\"\\s*:\\s*\"[^\"]*\"", "\"namespace\": \"" + PACK_NS + "\"");
                    meta = meta.replaceFirst("\"name\"\\s*:\\s*\"[^\"]*\"", "\"name\": \"Knife Skins\"");
                    return meta;
                }
            } catch (IOException ignored) {
                // source suivante
            }
        }
        return "{\n  \"namespace\": \"" + PACK_NS + "\",\n  \"name\": \"Knife Skins\",\n  \"version\": \"1.0.0\"\n}\n";
    }

    // ------------------------------------------------------------------ images

    private static boolean hasPattern(Style s) {
        return s != null && s.pattern() != null;
    }

    /**
     * Agrandit la texture (plus proche voisin) pour qu'un motif ait assez de texels par unite du modele.
     * Les modeles lrtactical declarent une taille de texture et le rendu normalise par elle,
     * une texture plus grande reste donc correctement plaquee. Cible : ~12 texels par unite, 2048 max.
     */
    static BufferedImage upscaleFor(BufferedImage img, int declaredW) {
        int w = img.getWidth();
        int h = img.getHeight();
        int k = (int) Math.round(12.0 * declaredW / Math.max(1, w));
        k = Math.min(k, 2048 / Math.max(w, h));
        if (k <= 1) {
            return img;
        }
        BufferedImage out = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h * k; y++) {
            for (int x = 0; x < w * k; x++) {
                out.setRGB(x, y, img.getRGB(x / k, y / k));
            }
        }
        return out;
    }

    private static BufferedImage loadTexture(List<Source> sources, Source preferred, String id) throws SkinException {
        int c = id.indexOf(':');
        String path = "assets/" + (c > 0 ? id.substring(0, c) : "minecraft") + "/textures/" + id.substring(c + 1) + ".png";
        List<Source> order = new ArrayList<>();
        order.add(preferred);
        order.addAll(sources);
        for (Source s : order) {
            try {
                byte[] b = s.read(path);
                if (b != null) {
                    BufferedImage img = ImageIO.read(new ByteArrayInputStream(b));
                    if (img == null) {
                        continue;
                    }
                    BufferedImage argb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    argb.getGraphics().drawImage(img, 0, 0, null);
                    return argb;
                }
            } catch (IOException ignored) {
                // source suivante
            }
        }
        throw new SkinException("Texture introuvable : " + path);
    }

    private static float clamp(float f) {
        return Math.max(0f, Math.min(1f, f));
    }

    private static int alphaAt(BufferedImage img, int x, int y) {
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) {
            return 0;
        }
        return img.getRGB(x, y) >>> 24;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", bos);
        return bos.toByteArray();
    }

    // ------------------------------------------------------------------ zip

    private static Map<String, byte[]> readZip(Path zip) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            var entries = z.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (!e.isDirectory()) {
                    try (var in = z.getInputStream(e)) {
                        out.put(e.getName(), in.readAllBytes());
                    }
                }
            }
        }
        return out;
    }

    private static void writeZip(Path zip, Map<String, byte[]> files) throws IOException {
        Path tmp = zip.resolveSibling(zip.getFileName() + ".tmp");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmp))) {
            // entrees de dossiers d'abord (certains lecteurs de packs les attendent)
            java.util.Set<String> dirs = new java.util.TreeSet<>();
            for (String name : files.keySet()) {
                for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i + 1)) {
                    dirs.add(name.substring(0, i + 1));
                }
            }
            for (String d : dirs) {
                zos.putNextEntry(new ZipEntry(d));
                zos.closeEntry();
            }
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        Files.move(tmp, zip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
