package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du calendrier de l'Avent. open = ouvrir le menu ; revealed = case qui vient d'etre ouverte (-1 sinon). */
public class S2CNoel {
    /** requireFrom : cases a avoir toutes ouvertes depuis ce numero pour avoir le cadeau (0 = aucune condition). */
    public record Row(String label, String icon, List<String> details, int requireFrom) {
    }

    public final boolean open;
    public final boolean active;
    public final int opened;
    public final boolean openedToday;
    public final String daysLeft;
    public final boolean parkourDone;
    public final int parkourXp;
    public final int revealed;
    public final List<Row> rows;
    /** Case du jour (-1 = aucune) et cases ouvertes. Une case passee non ouverte est ratee. */
    public int today = -1;
    public List<Integer> days = new ArrayList<>();

    public S2CNoel(boolean open, boolean active, int opened, boolean openedToday, String daysLeft, boolean parkourDone,
                   int parkourXp, int revealed, List<Row> rows) {
        this.open = open;
        this.active = active;
        this.opened = opened;
        this.openedToday = openedToday;
        this.daysLeft = daysLeft;
        this.parkourDone = parkourDone;
        this.parkourXp = parkourXp;
        this.revealed = revealed;
        this.rows = rows;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(open);
        b.writeBoolean(active);
        b.writeVarInt(opened);
        b.writeBoolean(openedToday);
        b.writeUtf(daysLeft, 32);
        b.writeBoolean(parkourDone);
        b.writeVarInt(parkourXp);
        b.writeVarInt(revealed + 1);
        b.writeVarInt(rows.size());
        for (Row r : rows) {
            b.writeUtf(r.label, 128);
            b.writeUtf(r.icon, 256);
            b.writeVarInt(r.details.size());
            for (String d : r.details) {
                b.writeUtf(d, 128);
            }
            b.writeVarInt(r.requireFrom);
        }
        b.writeVarInt(today + 1);
        b.writeVarInt(days.size());
        for (int d : days) {
            b.writeVarInt(d);
        }
    }

    public static S2CNoel decode(FriendlyByteBuf b) {
        boolean open = b.readBoolean();
        boolean active = b.readBoolean();
        int opened = b.readVarInt();
        boolean today = b.readBoolean();
        String left = b.readUtf(32);
        boolean pk = b.readBoolean();
        int pkXp = b.readVarInt();
        int revealed = b.readVarInt() - 1;
        int n = Math.min(b.readVarInt(), 64);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String label = b.readUtf(128);
            String icon = b.readUtf(256);
            int m = Math.min(b.readVarInt(), 8);
            List<String> d = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                d.add(b.readUtf(128));
            }
            rows.add(new Row(label, icon, d, b.readVarInt()));
        }
        S2CNoel m = new S2CNoel(open, active, opened, today, left, pk, pkXp, revealed, rows);
        m.today = b.readVarInt() - 1;
        int dn = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < dn; i++) {
            m.days.add(b.readVarInt());
        }
        return m;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.CalendarScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
