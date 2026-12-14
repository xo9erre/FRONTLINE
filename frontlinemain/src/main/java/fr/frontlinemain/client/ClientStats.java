package fr.frontlinemain.client;

import fr.frontlinemain.net.S2CStats;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Dernieres stats recues du serveur (lues par StatsScreen). */
@OnlyIn(Dist.CLIENT)
public final class ClientStats {
    private static S2CStats data;

    private ClientStats() {
    }

    public static void receive(S2CStats msg) {
        data = msg;
    }

    public static S2CStats get() {
        return data;
    }

    public static void clear() {
        data = null;
    }
}
