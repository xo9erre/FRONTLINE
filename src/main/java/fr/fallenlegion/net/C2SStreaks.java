package fr.fallenlegion.net;

import fr.fallenlegion.StreakDefs;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/** Menu des series : demande de l'etat (equip = false) ou nouveau choix d'emplacements. */
public class C2SStreaks {
    private final boolean equip;
    private final List<String> ids;

    public C2SStreaks(boolean equip, List<String> ids) {
        this.equip = equip;
        this.ids = ids == null ? List.of() : ids;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(equip);
        b.writeVarInt(Math.min(ids.size(), 8));
        for (int i = 0; i < Math.min(ids.size(), 8); i++) {
            b.writeUtf(ids.get(i), 32);
        }
    }

    public static C2SStreaks decode(FriendlyByteBuf b) {
        boolean equip = b.readBoolean();
        int n = Math.min(b.readVarInt(), 8);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ids.add(b.readUtf(32));
        }
        return new C2SStreaks(equip, ids);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            if (equip) {
                StreakDefs.equip(p, ids);
            } else {
                StreakDefs.sendMenu(p);
            }
        }
        ctx.get().setPacketHandled(true);
    }
}
