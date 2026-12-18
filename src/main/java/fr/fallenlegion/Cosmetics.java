package fr.fallenlegion;

import fr.fallenlegion.core.unlock.UnlockManager;
import fr.fallenlegion.net.FlNetwork;
import fr.fallenlegion.net.S2CCosmetics;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

/** Cosmetiques (animations du menu Echap) : deblocages "anim:<id>", envoyes au client. */
public final class Cosmetics {
    private Cosmetics() {
    }

    /** Animations a debloquer (la "relief" et "aucune" sont offertes) ; meme liste que PauseAnims cote client. */
    public static final List<String> ANIMS = List.of("glitch", "radar", "braises", "douilles", "ravitaillement", "neige", "aurore", "cadeaux");

    public static void sync(ServerPlayer p) {
        List<String> anims = new ArrayList<>();
        for (String id : UnlockManager.list(p.getUUID())) {
            if (id.startsWith("anim:")) {
                anims.add(id.substring(5));
            }
        }
        FlNetwork.sendTo(p, new S2CCosmetics(anims));
    }
}
