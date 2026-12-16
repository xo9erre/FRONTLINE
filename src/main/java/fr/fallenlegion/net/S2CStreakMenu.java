package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Catalogue des series pour le joueur (debloquees ou non) et ses emplacements. */
public class S2CStreakMenu {
    public record Row(String id, String name, String desc, boolean passive, int cost, String icon, boolean unlocked, String source) {
    }

    public final List<Row> rows;
    public final List<String> equipped;

    public S2CStreakMenu(List<Row> rows, List<String> equipped) {
        this.rows = rows;
        this.equipped = equipped;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(rows.size());
        for (Row r : rows) {
            b.writeUtf(r.id, 32);
            b.writeUtf(r.name, 64);
            b.writeUtf(r.desc, 256);
            b.writeBoolean(r.passive);
            b.writeVarInt(r.cost);
            b.writeUtf(r.icon, 128);
            b.writeBoolean(r.unlocked);
            b.writeUtf(r.source, 64);
        }
        b.writeVarInt(equipped.size());
        for (String s : equipped) {
            b.writeUtf(s, 32);
        }
    }

    public static S2CStreakMenu decode(FriendlyByteBuf b) {
        int n = b.readVarInt();
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rows.add(new Row(b.readUtf(32), b.readUtf(64), b.readUtf(256), b.readBoolean(), b.readVarInt(), b.readUtf(128), b.readBoolean(), b.readUtf(64)));
        }
        int m = b.readVarInt();
        List<String> eq = new ArrayList<>();
        for (int i = 0; i < m; i++) {
            eq.add(b.readUtf(32));
        }
        return new S2CStreakMenu(rows, eq);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.StreakScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
