package fr.fallenlegion.core;

/**
 * Partie "coeur" de Fallen Legion (ex-addon codlrfix) : couteaux et grenades LR Tactical dans
 * COD Matchmaking, manches a elimination, domination, XP externe, deblocages, skins, caisses.
 * Initialisee par {@link fr.fallenlegion.FallenLegion} ; la logique passe surtout par les mixins
 * du package fr.fallenlegion.core.mixin.
 */
public final class Core {
    private Core() {}

    public static void init() {
        fr.fallenlegion.core.dom.DomNet.init();
        LrBridge.LOGGER.info("[FallenLegion] coeur charge : couteaux et grenades LR Tactical pris en charge dans COD Matchmaking.");
    }
}
