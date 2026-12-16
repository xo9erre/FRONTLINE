package fr.fallenlegion.core.dom.client;

import fr.fallenlegion.core.dom.S2CDominationPacket;

/** Dernier etat de domination recu du serveur (expire s'il n'est plus mis a jour). */
public final class DomClientCache {
    private static S2CDominationPacket last;
    private static long lastTime;

    private DomClientCache() {}

    public static void update(S2CDominationPacket packet) {
        last = packet.active ? packet : null;
        lastTime = System.currentTimeMillis();
    }

    /** Renvoie l'etat courant, ou null s'il n'y a pas de domination en cours. */
    public static S2CDominationPacket get() {
        S2CDominationPacket p = last;
        if (p == null || System.currentTimeMillis() - lastTime > 2500L) {
            return null;
        }
        return p;
    }
}
