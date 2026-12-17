package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Impulsion de radar : le client joue l'onde et le bip, et chaque ennemi s'allume quand l'onde
 * l'atteint (distance en blocs), pendant {@code hold} ticks.
 */
public class S2CRadarPulse {
    public final int[] ids;
    public final float[] dists;
    public final float range;
    public final int hold;

    public S2CRadarPulse(int[] ids, float[] dists, float range, int hold) {
        this.ids = ids;
        this.dists = dists;
        this.range = range;
        this.hold = hold;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarIntArray(ids);
        for (float d : dists) {
            buf.writeFloat(d);
        }
        buf.writeFloat(range);
        buf.writeVarInt(hold);
    }

    public static S2CRadarPulse decode(FriendlyByteBuf buf) {
        int[] ids = buf.readVarIntArray(256);
        float[] dists = new float[ids.length];
        for (int i = 0; i < ids.length; i++) {
            dists[i] = buf.readFloat();
        }
        return new S2CRadarPulse(ids, dists, buf.readFloat(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.RadarFx.pulse(ids, dists, range, hold));
        ctx.get().setPacketHandled(true);
    }
}
