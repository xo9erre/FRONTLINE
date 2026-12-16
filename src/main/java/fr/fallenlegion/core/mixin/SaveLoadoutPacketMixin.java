package fr.fallenlegion.core.mixin;

import java.util.function.Supplier;

import com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket;
import fr.fallenlegion.core.unlock.UnlockManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pendant l'enregistrement d'un loadout, on memorise quel joueur l'envoie
 * pour que la verification "arme debloquee ?" tienne compte de ses deblocages externes.
 */
@Mixin(targets = "com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket")
public abstract class SaveLoadoutPacketMixin {

    @Inject(method = "lambda$handle$0", at = @At(value = "HEAD", remap = false), remap = false)
    private static void codlrfix$begin(Supplier<NetworkEvent.Context> ctx, C2SSaveCustomLoadoutPacket msg, CallbackInfo ci) {
        ServerPlayer sender = ctx.get().getSender();
        UnlockManager.CURRENT.set(sender == null ? null : sender.getUUID());
    }

    @Inject(method = "lambda$handle$0", at = @At(value = "RETURN", remap = false), remap = false)
    private static void codlrfix$end(Supplier<NetworkEvent.Context> ctx, C2SSaveCustomLoadoutPacket msg, CallbackInfo ci) {
        UnlockManager.CURRENT.remove();
    }
}
