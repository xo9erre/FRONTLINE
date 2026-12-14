package fr.frontlinemain.mixin;

import com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket;
import fr.frontlinemain.Rewards;
import java.util.function.Supplier;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refuse la sauvegarde d'une classe contenant une recompense ranked non meritee. */
@Mixin(value = C2SSaveCustomLoadoutPacket.class, remap = false)
public abstract class SaveLoadoutPacketMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private static void frontline$handle(C2SSaveCustomLoadoutPacket msg, Supplier<NetworkEvent.Context> ctx, CallbackInfo ci) {
        if (Rewards.bypassSave) {
            return;
        }
        ci.cancel();
        NetworkEvent.Context c = ctx.get();
        c.enqueueWork(() -> Rewards.handleSave(msg, ctx));
        c.setPacketHandled(true);
    }
}
