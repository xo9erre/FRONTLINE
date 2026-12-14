package fr.frontlinemain;

import java.util.ArrayList;
import java.util.List;

/**
 * Ce que le client sait de son rang (recu du serveur par S2CRankInfo). Classe commune sans
 * dependance client : lue par les mixins de codmatchmaking cote client.
 */
public final class RankView {
    /** Nom de chaque palier (index 0 = Bronze I). */
    public static volatile List<String> paliers = new ArrayList<>();
    public static volatile int divisions = 3;
    /** Palier tenu, -1 = inconnu (serveur sans frontlinemain) : toutes les recompenses restent verrouillees. */
    public static volatile int held = -1;
    /** Position au classement, 0 = pas classe. */
    public static volatile int top;

    private RankView() {
    }

    public static boolean meets(int level) {
        return held >= 0 && Rewards.meets(level, held, top);
    }

    public static String label(int level) {
        return Rewards.label(level, paliers);
    }

    /** Rang (0 = Bronze ... ) d'un palier, pour la couleur. */
    public static int tierOf(int palier) {
        return palier / Math.max(1, divisions);
    }
}
