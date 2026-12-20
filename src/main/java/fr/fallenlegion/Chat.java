package fr.fallenlegion;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Style unique des messages du chat : etiquette coloree en gras, chevron gris, texte clair.
 * <pre>RANKED » Promotion : OR I</pre>
 * Les valeurs importantes passent par {@link #hl} (couleur de l'etiquette).
 */
public final class Chat {
    private Chat() {}

    public enum Tag {
        FL("FALLEN LEGION", 0xE8B04A),
        RANKED("RANKED", 0xF2C14E),
        BR("BATTLE ROYALE", 0xE4643C),
        INFECTE("INFECTÉ", 0x62D04F),
        SURVIE("SURVIE", 0x9BD24A),
        DEFI("DÉFI", 0x7FD88E),
        CAMO("CAMO", 0xB67CF2),
        CAISSE("CAISSE", 0xF0A030),
        SAISON("SAISON", 0xF2C14E),
        XP("XP", 0x6FD3FF),
        DEBLOCAGE("DÉBLOCAGE", 0xC98BF5),
        SERIE("SÉRIE", 0xFF6A3D),
        PARRAINAGE("PARRAINAGE", 0x5FD6C4),
        NOEL("NOËL", 0xE5484D),
        QUETE("QUÊTE", 0xE8C15A),
        GROUPE("GROUPE", 0x4FC3F7),
        ERREUR("✖", 0xE5484D);

        final String label;
        final int color;

        Tag(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private static final int TEXT = 0xDDDDDD;
    private static final int MUTED = 0x8A8A8A;
    private static final int ERROR_TEXT = 0xFF9A9A;

    public static MutableComponent of(Tag tag, Component body) {
        return Component.literal(tag.label).withStyle(Style.EMPTY.withBold(true).withColor(tag.color))
                .append(Component.literal(" » ").withStyle(Style.EMPTY.withBold(false).withColor(MUTED)))
                .append(Component.empty().withStyle(Style.EMPTY.withBold(false).withColor(tag == Tag.ERREUR ? ERROR_TEXT : TEXT)).append(body));
    }

    public static MutableComponent of(Tag tag, String body) {
        return of(tag, Component.literal(body));
    }

    /** Texte mis en valeur dans la couleur de l'etiquette. */
    public static MutableComponent hl(Tag tag, String s) {
        return Component.literal(s).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(tag.color)).withBold(true));
    }

    /** Texte discret (precisions entre parentheses). */
    public static MutableComponent muted(String s) {
        return Component.literal(s).withStyle(Style.EMPTY.withColor(MUTED).withBold(false));
    }

    public static MutableComponent text(String s) {
        return Component.literal(s);
    }

    /**
     * Annonce a l'ecran (NoticeHud) pour les joueurs qui ont le mod, chat sinon.
     * Les reponses aux commandes n'utilisent pas ceci : elles restent dans le chat.
     */
    public static void notify(ServerPlayer p, Component full, int color) {
        if (fr.fallenlegion.net.FlNetwork.hasMod(p)) {
            fr.fallenlegion.net.FlNetwork.sendTo(p, new fr.fallenlegion.net.S2CNotice(full, color));
        } else {
            p.sendSystemMessage(full);
        }
    }

    public static void send(ServerPlayer p, Tag tag, Component body) {
        notify(p, of(tag, body), tag.color);
    }

    public static void send(ServerPlayer p, Tag tag, String body) {
        notify(p, of(tag, body), tag.color);
    }

    public static void error(ServerPlayer p, String body) {
        notify(p, of(Tag.ERREUR, body), Tag.ERREUR.color);
    }

    public static void broadcast(MinecraftServer server, Tag tag, Component body) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            notify(p, of(tag, body), tag.color);
        }
    }

    public static int color(Tag tag) {
        return tag.color;
    }

    /** Barre d'action (au-dessus de la hotbar). */
    public static void bar(ServerPlayer p, Tag tag, Component body) {
        p.displayClientMessage(Component.empty().append(hl(tag, tag.label)).append(muted("  ")).append(body), true);
    }
}
