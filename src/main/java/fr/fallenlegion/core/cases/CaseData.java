package fr.fallenlegion.core.cases;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import fr.fallenlegion.core.LrBridge;

/** Caisses possedees par chaque joueur : config/fallenlegion-cases-data.properties (uuid.caisse=nombre). */
public final class CaseData {
    private static final Properties DATA = new Properties();
    private static boolean loaded;

    private CaseData() {}

    private static Path file() {
        return fr.fallenlegion.Legacy.config("cases-data.properties");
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
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-cases-data.properties impossible : {}", String.valueOf(e));
        }
    }

    private static synchronized void save() {
        try {
            Files.createDirectories(file().getParent());
            try (OutputStream os = Files.newOutputStream(file())) {
                DATA.store(os, "Core - caisses possedees (uuid.caisse=nombre)");
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Ecriture de fallenlegion-cases-data.properties impossible : {}", String.valueOf(e));
        }
    }

    public static synchronized int get(UUID player, String caseId) {
        load();
        try {
            return Integer.parseInt(DATA.getProperty(player + "." + caseId, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Ajoute (ou retire si negatif) des caisses ; ne descend jamais sous 0. Renvoie le nouveau total. */
    public static synchronized int add(UUID player, String caseId, int delta) {
        load();
        int now = Math.max(0, get(player, caseId) + delta);
        if (now == 0) {
            DATA.remove(player + "." + caseId);
        } else {
            DATA.setProperty(player + "." + caseId, String.valueOf(now));
        }
        save();
        return now;
    }

    public static synchronized Map<String, Integer> all(UUID player) {
        load();
        Map<String, Integer> out = new LinkedHashMap<>();
        String prefix = player + ".";
        for (String k : DATA.stringPropertyNames()) {
            if (k.startsWith(prefix)) {
                try {
                    int n = Integer.parseInt(DATA.getProperty(k));
                    if (n > 0) {
                        out.put(k.substring(prefix.length()), n);
                    }
                } catch (NumberFormatException ignored) {
                    // valeur invalide : ignoree
                }
            }
        }
        return out;
    }
}
