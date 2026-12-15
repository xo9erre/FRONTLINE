package fr.frontlinemain.mixin;

import fr.frontlinemain.BrMaps;
import net.minecraftforge.fml.util.thread.EffectiveSide;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Liste des cartes du menu PLAY : une carte FFA marquee Battle Royale ou Infecte est envoyee avec
 * un code de mode a part (7 = BR, 8 = Infecte), comme codlrfix le fait pour Elimination (5) et
 * Domination (6). Seulement cote serveur ; les codes 0 (TDM, gere par codlrfix) ne sont pas touches.
 */
@Mixin(targets = "com.codmatchmaking.network.server.S2CMapListPacket$MapInfo", remap = false)
public abstract class MapInfoMixin {
    private static final int MODE_BR = 7;
    private static final int MODE_INFECTED = 8;

    @Shadow
    @Final
    @Mutable
    private int gameMode;

    @Shadow
    @Final
    private String mapName;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void frontline$mode(String name, int players, int max, int state, int ticks, int killLimit, int mode, CallbackInfo ci) {
        if (gameMode != 1 || mapName == null || !EffectiveSide.get().isServer()) {
            return;
        }
        if (BrMaps.isEnabled(mapName)) {
            gameMode = MODE_BR;
        } else if (BrMaps.isInfected(mapName)) {
            gameMode = MODE_INFECTED;
        }
    }
}
