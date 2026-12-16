package fr.fallenlegion.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;

/**
 * Chat deplace a droite, centre verticalement (place libre a gauche pour le panneau des
 * deblocages et la vie). Decalage applique au rendu ET aux clics (liens, survol).
 */
public final class ChatLayout {
    private ChatLayout() {}

    public static final boolean ENABLED = true;

    /** Decalage horizontal, en pixels d'interface. */
    public static double dx() {
        Minecraft mc = Minecraft.getInstance();
        ChatComponent chat = mc.gui.getChat();
        int w = mc.getWindow().getGuiScaledWidth();
        return Math.max(0, w - chat.getWidth() - 14);
    }

    /** Decalage vertical : bas du chat a mi-hauteur + moitie de sa hauteur. */
    public static double dy() {
        Minecraft mc = Minecraft.getInstance();
        ChatComponent chat = mc.gui.getChat();
        int h = mc.getWindow().getGuiScaledHeight();
        double bottom = h / 2.0 + chat.getHeight() / 2.0;
        return Math.min(0, bottom - (h - 40));
    }
}
