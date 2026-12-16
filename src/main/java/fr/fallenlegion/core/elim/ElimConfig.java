package fr.fallenlegion.core.elim;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import fr.fallenlegion.core.LrBridge;

/** Reglages du mode "manches a elimination" : config/codlrfix.properties (cree automatiquement). */
public final class ElimConfig {
    public static String mapPrefix = "elim";
    public static int roundsToWin = 2;
    public static int maxRounds = 3;
    public static int betweenRoundsSeconds = 5;

    private static boolean loaded;

    private ElimConfig() {}

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = fr.fallenlegion.Legacy.config("fallenlegion.properties", "codlrfix.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
            }
            mapPrefix = p.getProperty("elim.mapPrefix", mapPrefix).trim().toLowerCase();
            roundsToWin = parse(p.getProperty("elim.roundsToWin"), roundsToWin, 1, 20);
            maxRounds = parse(p.getProperty("elim.maxRounds"), maxRounds, 1, 40);
            betweenRoundsSeconds = parse(p.getProperty("elim.betweenRoundsSeconds"), betweenRoundsSeconds, 1, 60);
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Properties out = new Properties();
                out.setProperty("elim.mapPrefix", mapPrefix);
                out.setProperty("elim.roundsToWin", String.valueOf(roundsToWin));
                out.setProperty("elim.maxRounds", String.valueOf(maxRounds));
                out.setProperty("elim.betweenRoundsSeconds", String.valueOf(betweenRoundsSeconds));
                try (OutputStream os = Files.newOutputStream(file)) {
                    out.store(os, "Core - mode manches a elimination : toute map dont le nom commence par elim.mapPrefix utilise ce mode");
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de la config impossible, valeurs par defaut : {}", String.valueOf(e));
        }
    }

    private static int parse(String s, int def, int min, int max) {
        try {
            if (s == null) {
                return def;
            }
            return Math.max(min, Math.min(max, Integer.parseInt(s.trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
