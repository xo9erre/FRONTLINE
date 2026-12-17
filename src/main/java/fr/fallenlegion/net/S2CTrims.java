package fr.fallenlegion.net;

import fr.fallenlegion.Trims;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Trims d'armure : motifs et materiaux (debloques ou non, ou les obtenir) et choix du joueur par loadout. */
public class S2CTrims {
    public record Row(boolean pattern, String id, String label, String source, boolean unlocked) {}

    public final boolean enabled;
    public final List<Row> rows;
    /** index du loadout -> piece -> choix. */
    public final Map<Integer, Map<String, Trims.Choice>> choices;

    public S2CTrims(boolean enabled, List<Row> rows, Map<Integer, Map<String, Trims.Choice>> choices) {
        this.enabled = enabled;
        this.rows = rows;
        this.choices = choices;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(enabled);
        b.writeVarInt(rows.size());
        for (Row r : rows) {
            b.writeBoolean(r.pattern());
            b.writeUtf(r.id(), 64);
            b.writeUtf(r.label() == null ? r.id() : r.label(), 64);
            b.writeUtf(r.source() == null ? "" : r.source(), 160);
            b.writeBoolean(r.unlocked());
        }
        b.writeVarInt(choices.size());
        for (Map.Entry<Integer, Map<String, Trims.Choice>> e : choices.entrySet()) {
            b.writeVarInt(e.getKey());
            b.writeVarInt(e.getValue().size());
            for (Map.Entry<String, Trims.Choice> c : e.getValue().entrySet()) {
                b.writeUtf(c.getKey(), 8);
                b.writeUtf(c.getValue().pattern == null ? "" : c.getValue().pattern, 64);
                b.writeUtf(c.getValue().material == null ? "" : c.getValue().material, 64);
            }
        }
    }

    public static S2CTrims decode(FriendlyByteBuf b) {
        boolean enabled = b.readBoolean();
        int n = Math.min(b.readVarInt(), 128);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rows.add(new Row(b.readBoolean(), b.readUtf(64), b.readUtf(64), b.readUtf(160), b.readBoolean()));
        }
        int s = Math.min(b.readVarInt(), 16);
        Map<Integer, Map<String, Trims.Choice>> choices = new HashMap<>();
        for (int i = 0; i < s; i++) {
            int slot = b.readVarInt();
            int m = Math.min(b.readVarInt(), 8);
            Map<String, Trims.Choice> byPiece = new HashMap<>();
            for (int j = 0; j < m; j++) {
                byPiece.put(b.readUtf(8), new Trims.Choice(b.readUtf(64), b.readUtf(64)));
            }
            choices.put(slot, byPiece);
        }
        return new S2CTrims(enabled, rows, choices);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.ClientTrims.set(this));
        ctx.get().setPacketHandled(true);
    }
}
