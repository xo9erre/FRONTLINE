package fr.fallenlegion;

import java.util.Locale;

/** Modes de jeu proposes au vote et en ranked. */
public enum FlMode {
    TDM("tdm", "team deathmatch", "Team Deathmatch"),
    FFA("ffa", "free for all", "Free For All"),
    GUNGAME_FFA("gungame_ffa", "gun game solo", "Gun Game (solo)"),
    GUNGAME_TEAM("gungame_team", "gun game equipe", "Gun Game (equipe)"),
    ELIMINATION("elimination", "elimination", "Elimination"),
    DOMINATION("domination", "domination", "Domination"),
    BR("ffa", "battle royale", "Battle Royale"),
    INFECTED("ffa", "infecte", "Infecte"),
    COOP("ffa", "survie", "Survie (co-op)");

    /** Mot-cle de /tdm setmode (codlrfix intercepte elimination/domination). */
    public final String setmodeKeyword;
    /** Texte du vote (en minuscules : codmatchmaking compare les votes en minuscules). */
    public final String voteLabel;
    public final String displayName;

    FlMode(String setmodeKeyword, String voteLabel, String displayName) {
        this.setmodeKeyword = setmodeKeyword;
        this.voteLabel = voteLabel;
        this.displayName = displayName;
    }

    /** Prefixe des entrees de vote de mode : sert aussi au client pour changer le titre de l'ecran. */
    public static final String VOTE_PREFIX = "mode : ";

    public String voteEntry() {
        return VOTE_PREFIX + voteLabel;
    }

    public static FlMode fromVoteEntry(String entry) {
        if (entry == null) {
            return null;
        }
        for (FlMode m : values()) {
            if (m.voteEntry().equalsIgnoreCase(entry)) {
                return m;
            }
        }
        return null;
    }

    public static FlMode parse(String s) {
        if (s == null) {
            return null;
        }
        String k = s.toLowerCase(Locale.ROOT).replace("-", "_");
        for (FlMode m : values()) {
            if (m.name().toLowerCase(Locale.ROOT).equals(k)) {
                return m;
            }
        }
        return switch (k) {
            case "br", "battle_royale", "battleroyale" -> BR;
            case "infecte", "infect", "inf", "infection" -> INFECTED;
            case "survie", "coop", "co_op", "zombies", "vagues" -> COOP;
            case "elim" -> ELIMINATION;
            case "dom" -> DOMINATION;
            case "gg", "gungame" -> GUNGAME_FFA;
            default -> null;
        };
    }
}
