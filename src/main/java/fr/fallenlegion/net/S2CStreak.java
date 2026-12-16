package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Etat des series du joueur : compteur actif (remis a 0 a la mort), compteur passif (garde a la mort),
 * emplacement qui vient d'etre obtenu (-1 : aucun) et emplacements equipes.
 */
public class S2CStreak {
    public record Slot(String name, int cost, boolean passive, String icon) {
    }

    public final int active;
    public final int support;
    public final int earned;
    public final List<Slot> slots;

    public S2CStreak(int active, int support, int earned, List<Slot> slots) {
        this.active = active;
        this.support = support;
        this.earned = earned;
        this.slots = slots;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(active);
        buf.writeVarInt(support);
        buf.writeVarInt(earned + 1);
        buf.writeVarInt(slots.size());
        for (Slot s : slots) {
            buf.writeUtf(s.name, 64);
            buf.writeVarInt(s.cost);
            buf.writeBoolean(s.passive);
            buf.writeUtf(s.icon, 128);
        }
    }

    public static S2CStreak decode(FriendlyByteBuf buf) {
        int a = buf.readVarInt();
        int s = buf.readVarInt();
        int e = buf.readVarInt() - 1;
        int n = Math.min(buf.readVarInt(), 8);
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            slots.add(new Slot(buf.readUtf(64), buf.readVarInt(), buf.readBoolean(), buf.readUtf(128)));
        }
        return new S2CStreak(a, s, e, slots);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.StreakHud.update(this));
        ctx.get().setPacketHandled(true);
    }
}
