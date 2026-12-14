package fr.frontlinemain.mixin;

import com.codmatchmaking.loadout.CustomLoadout;
import com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = C2SSaveCustomLoadoutPacket.class, remap = false)
public interface SaveLoadoutPacketAccessor {
    @Accessor("loadout")
    CustomLoadout frontline$getLoadout();
}
