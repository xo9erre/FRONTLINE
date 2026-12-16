package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Cosmetiques debloques par le joueur (animations du menu Echap). */
public class S2CCosmetics {
    public final List<String> anims;

    public S2CCosmetics(List<String> anims) {
        this.anims = anims;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(anims.size());
        anims.forEach(a -> b.writeUtf(a, 32));
    }

    public static S2CCosmetics decode(FriendlyByteBuf b) {
        int n = Math.min(b.readVarInt(), 64);
        List<String> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            l.add(b.readUtf(32));
        }
        return new S2CCosmetics(l);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.PauseAnims.setUnlocked(anims));
        ctx.get().setPacketHandled(true);
    }
}
