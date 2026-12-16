package fr.fallenlegion.core.mixin;

import com.codmatchmaking.network.server.S2CMapListPacket;
import fr.fallenlegion.core.ModeStore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Liste des maps envoyee au menu play : les maps en mode elimination / domination sont envoyees avec les codes
 * 5 (ELIM) et 6 (DOM) au lieu de 0 (TDM). Le client les affiche grace a MapBrowserMixin.
 */
@Mixin(targets = "com.codmatchmaking.network.client.C2SRequestMapListPacket")
public abstract class MapListMixin {

    @Redirect(method = "lambda$handle$0",
            at = @At(value = "NEW", target = "(Ljava/lang/String;IIIIII)Lcom/codmatchmaking/network/server/S2CMapListPacket$MapInfo;", remap = false),
            remap = false)
    private static S2CMapListPacket.MapInfo codlrfix$mapInfo(String name, int players, int maxPlayers, int state, int remainingTicks,
                                                             int killLimit, int gameMode) {
        int mode = gameMode;
        if (gameMode == 0) {
            String ours = ModeStore.effective(name);
            if (ModeStore.ELIMINATION.equals(ours)) {
                mode = 5;
            } else if (ModeStore.DOMINATION.equals(ours)) {
                mode = 6;
            }
        }
        return new S2CMapListPacket.MapInfo(name, players, maxPlayers, state, remainingTicks, killLimit, mode);
    }
}
