package fr.fallenlegion.core.dom;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import fr.fallenlegion.core.LrBridge;

/** Reglages de la domination : config/fallenlegion-dom.properties (cree automatiquement). */
public final class DomConfig {
    /** Secondes pour qu'UN joueur capture un point neutre (plus de joueurs = plus vite, jusqu'a x3). */
    public static int captureSeconds = 10;
    /** Un point possede rapporte des points a son equipe toutes les N secondes. */
    public static int scoreIntervalSeconds = 3;
    /** Points gagnes par point possede a chaque intervalle. */
    public static int pointsPerHold = 1;
    /** Rayon par defaut d'un nouveau point (blocs). */
    public static double defaultRadius = 6.0;
    /** Interface (cote joueur) : hauteur de la boussole en pixels depuis le haut de l'ecran (la rangee de points se place juste dessous). */
    public static int hudCompassY = 66;

    private static boolean loaded;

    private DomConfig() {}

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = fr.fallenlegion.Legacy.config("dom.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
            }
            captureSeconds = parse(p.getProperty("dom.captureSeconds"), captureSeconds, 1, 300);
            scoreIntervalSeconds = parse(p.getProperty("dom.scoreIntervalSeconds"), scoreIntervalSeconds, 1, 120);
            pointsPerHold = parse(p.getProperty("dom.pointsPerHold"), pointsPerHold, 1, 100);
            defaultRadius = parse(p.getProperty("dom.defaultRadius"), (int) defaultRadius, 1, 100);
            hudCompassY = parse(p.getProperty("dom.hud.compassY"), hudCompassY, 0, 400);
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Properties out = new Properties();
                out.setProperty("dom.captureSeconds", String.valueOf(captureSeconds));
                out.setProperty("dom.scoreIntervalSeconds", String.valueOf(scoreIntervalSeconds));
                out.setProperty("dom.pointsPerHold", String.valueOf(pointsPerHold));
                out.setProperty("dom.defaultRadius", String.valueOf((int) defaultRadius));
                out.setProperty("dom.hud.compassY", String.valueOf(hudCompassY));
                try (OutputStream os = Files.newOutputStream(file)) {
                    out.store(os, "Core - domination : une map avec des points (/tdmdom add) devient une map domination");
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-dom.properties impossible, valeurs par defaut : {}", String.valueOf(e));
        }
    }

    private static int parse(String s, int def, int min, int max) {
        try {
            return s == null ? def : Math.max(min, Math.min(max, Integer.parseInt(s.trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
