package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du menu PARCOURS : construit ?, record absolu, temps perso, top 10 de la semaine. Temps en ms (0 = aucun). */
public class S2CParcours {
    public record Row(String name, int ms, boolean me) {
    }

    public boolean ready;
    public int targets;
    public String weapon = "";
    public String recordName = "";
    public int recordMs;
    public int bestMs;
    public int weekMs;
    public String weekLeft = "";
    public String busy = "";
    public List<Row> top = new ArrayList<>();
    public String message = "";
    public boolean ok;
    public boolean close;

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(ready);
        b.writeVarInt(targets);
        b.writeUtf(weapon, 96);
        b.writeUtf(recordName, 32);
        b.writeVarInt(recordMs);
        b.writeVarInt(bestMs);
        b.writeVarInt(weekMs);
        b.writeUtf(weekLeft, 32);
        b.writeUtf(busy, 32);
        b.writeVarInt(top.size());
        for (Row r : top) {
            b.writeUtf(r.name(), 32);
            b.writeVarInt(r.ms());
            b.writeBoolean(r.me());
        }
        b.writeUtf(message, 256);
        b.writeBoolean(ok);
        b.writeBoolean(close);
    }

    public static S2CParcours decode(FriendlyByteBuf b) {
        S2CParcours s = new S2CParcours();
        s.ready = b.readBoolean();
        s.targets = b.readVarInt();
        s.weapon = b.readUtf(96);
        s.recordName = b.readUtf(32);
        s.recordMs = b.readVarInt();
        s.bestMs = b.readVarInt();
        s.weekMs = b.readVarInt();
        s.weekLeft = b.readUtf(32);
        s.busy = b.readUtf(32);
        int n = Math.min(b.readVarInt(), 32);
        for (int i = 0; i < n; i++) {
            s.top.add(new Row(b.readUtf(32), b.readVarInt(), b.readBoolean()));
        }
        s.message = b.readUtf(256);
        s.ok = b.readBoolean();
        s.close = b.readBoolean();
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.ParcoursScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
