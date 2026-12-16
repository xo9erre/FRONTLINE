package fr.fallenlegion.core;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Modes de jeu ajoutes par l'addon, choisis avec /tdm setmode <map> elimination|domination.
 * Stockage : config/fallenlegion-modes.properties (map=ELIMINATION ou DOMINATION).
 */
public final class ModeStore {
    public static final String ELIMINATION = "ELIMINATION";
    public static final String DOMINATION = "DOMINATION";

    private static final Properties DATA = new Properties();
    private static boolean loaded;

    private ModeStore() {}

    private static Path file() {
        return fr.fallenlegion.Legacy.config("modes.properties");
    }

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            if (Files.exists(file())) {
                try (InputStream in = Files.newInputStream(file())) {
                    DATA.load(in);
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-modes.properties impossible : {}", String.valueOf(e));
        }
    }

    private static synchronized void save() {
        try {
            Files.createDirectories(file().getParent());
            try (OutputStream os = Files.newOutputStream(file())) {
                DATA.store(os, "Core - mode de jeu ajoute par map (ELIMINATION ou DOMINATION)");
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-modes.properties impossible : {}", String.valueOf(e));
        }
    }

    /** Renvoie ELIMINATION, DOMINATION, ou null si la map n'a pas de mode ajoute par l'addon. */
    public static synchronized String get(String map) {
        load();
        return map == null ? null : DATA.getProperty(map.toLowerCase(Locale.ROOT));
    }

    public static synchronized void set(String map, String mode) {
        load();
        DATA.setProperty(map.toLowerCase(Locale.ROOT), mode);
        save();
    }

    public static synchronized void clear(String map) {
        load();
        if (DATA.remove(map.toLowerCase(Locale.ROOT)) != null) {
            save();
        }
    }

    /**
     * Mode effectif d'une map : le mode choisi avec /tdm setmode, sinon ELIMINATION si le nom commence par le prefixe
     * d'elimination (ancien comportement), sinon null.
     */
    public static String effective(String map) {
        String explicit = get(map);
        if (explicit != null) {
            return explicit;
        }
        fr.fallenlegion.core.elim.ElimConfig.load();
        if (map != null && map.toLowerCase(Locale.ROOT).startsWith(fr.fallenlegion.core.elim.ElimConfig.mapPrefix)) {
            return ELIMINATION;
        }
        return null;
    }
}
