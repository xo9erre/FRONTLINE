package fr.fallenlegion.core.xp;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import fr.fallenlegion.core.LrBridge;

/** Reglages des sources d'XP externes : config/fallenlegion-xp.properties (cree automatiquement, 0 = desactive). */
public final class XpConfig {
    public static int playtimeAmount = 50;
    public static int playtimeEveryMinutes = 10;
    public static int mobAmount = 5;
    public static int mobMaxPerHour = 300;
    public static int dailyAmount = 300;
    public static double weaponDropChance = 0.0;
    public static boolean rewardHideUntilOwned = true;
    public static String caseDailyCase = "";
    public static int caseDailyAmount = 1;

    private static boolean loaded;

    private XpConfig() {}

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = fr.fallenlegion.Legacy.config("xp.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
            }
            playtimeAmount = parse(p.getProperty("xp.playtime.amount"), playtimeAmount, 0, 1000000);
            playtimeEveryMinutes = parse(p.getProperty("xp.playtime.everyMinutes"), playtimeEveryMinutes, 1, 1440);
            mobAmount = parse(p.getProperty("xp.mob.amount"), mobAmount, 0, 100000);
            mobMaxPerHour = parse(p.getProperty("xp.mob.maxPerHour"), mobMaxPerHour, 0, 10000000);
            dailyAmount = parse(p.getProperty("xp.daily.amount"), dailyAmount, 0, 1000000);
            rewardHideUntilOwned = !"false".equalsIgnoreCase(String.valueOf(p.getProperty("reward.hideUntilOwned", "true")).trim());
            caseDailyCase = p.getProperty("cases.daily.case", "").trim();
            caseDailyAmount = parse(p.getProperty("cases.daily.amount"), caseDailyAmount, 1, 100);
            weaponDropChance = parseD(p.getProperty("weapon.mob.dropChancePercent"), weaponDropChance, 0.0, 100.0);
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Properties out = new Properties();
                out.setProperty("xp.playtime.amount", String.valueOf(playtimeAmount));
                out.setProperty("xp.playtime.everyMinutes", String.valueOf(playtimeEveryMinutes));
                out.setProperty("xp.mob.amount", String.valueOf(mobAmount));
                out.setProperty("xp.mob.maxPerHour", String.valueOf(mobMaxPerHour));
                out.setProperty("xp.daily.amount", String.valueOf(dailyAmount));
                out.setProperty("weapon.mob.dropChancePercent", String.valueOf(weaponDropChance));
                out.setProperty("reward.hideUntilOwned", String.valueOf(rewardHideUntilOwned));
                out.setProperty("cases.daily.case", caseDailyCase);
                out.setProperty("cases.daily.amount", String.valueOf(caseDailyAmount));
                try (OutputStream os = Files.newOutputStream(file)) {
                    out.store(os, "Core - XP externe (0 = desactive). playtime : XP toutes les N minutes de connexion (match compris) ; "
                            + "mob : XP par monstre tue (plafond par heure) ; daily : XP a la 1re connexion du jour ; "
                            + "weapon.mob.dropChancePercent : % de chance qu'un monstre tue debloque une arme (0 = desactive) ; "
                            + "reward.hideUntilOwned : cache les armes recompense aux joueurs qui ne les ont pas (true/false) ; "
                            + "cases.daily.case / cases.daily.amount : caisse offerte a la 1re connexion du jour (vide = aucune)");
                }
            }
        } catch (Exception e) {
            LrBridge.LOGGER.warn("[FallenLegion] Lecture de fallenlegion-xp.properties impossible, valeurs par defaut : {}", String.valueOf(e));
        }
    }

    private static double parseD(String s, double def, double min, double max) {
        try {
            return s == null ? def : Math.max(min, Math.min(max, Double.parseDouble(s.trim())));
        } catch (NumberFormatException e) {
            return def;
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
