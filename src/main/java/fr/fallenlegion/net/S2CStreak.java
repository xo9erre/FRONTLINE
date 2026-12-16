package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Serie de kills en cours du joueur, et la recompense qu'il vient d'obtenir (-1 : aucune). */
public class S2CStreak {
    public final int streak;
    public final int earned;

    public S2CStreak(int streak, int earned) {
        this.streak = streak;
        this.earned = earned;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(streak);
        buf.writeVarInt(earned + 1);
    }

    public static S2CStreak decode(FriendlyByteBuf buf) {
        return new S2CStreak(buf.readVarInt(), buf.readVarInt() - 1);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.StreakHud.update(streak, earned));
        ctx.get().setPacketHandled(true);
    }
}
