package fr.fallenlegion.core;

/** Garde le mode de la ligne du menu play en cours de dessin (rendu client, un seul thread). */
public final class ClientModeHolder {
    public static int current;

    private ClientModeHolder() {}
}
