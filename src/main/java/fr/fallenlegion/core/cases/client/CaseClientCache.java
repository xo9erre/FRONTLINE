package fr.fallenlegion.core.cases.client;

import fr.fallenlegion.core.cases.S2CCaseOpenPacket;

/** Ouverture de caisse en cours d'affichage cote client. */
public final class CaseClientCache {
    /** Temps d'affichage du resultat apres la fin de la roulette. */
    public static final int RESULT_MS = 4000;

    private static S2CCaseOpenPacket current;
    private static long startMs;

    private CaseClientCache() {}

    public static void start(S2CCaseOpenPacket packet) {
        current = packet;
        startMs = System.currentTimeMillis();
    }

    public static S2CCaseOpenPacket get() {
        S2CCaseOpenPacket p = current;
        if (p == null || System.currentTimeMillis() - startMs > p.durationMs + RESULT_MS) {
            return null;
        }
        return p;
    }

    public static long elapsedMs() {
        return System.currentTimeMillis() - startMs;
    }
}
