package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du menu PLAY : modes proposes et cartes (occupation, mode actuel, modes possibles). */
public class S2CPlay {
    public record Mode(String id, String label) {
    }

    /** lock : "ranked" ou "survie" quand la partie ne se rejoint pas d'ici. seconds : temps restant (-1 inconnu). */
    public record MapRow(String name, int players, int max, String state, String mode, List<String> modes, boolean free,
                         boolean joinable, String lock, int seconds) {
    }

    public List<Mode> modes = new ArrayList<>();
    public List<MapRow> maps = new ArrayList<>();
    public String message = "";
    public boolean close;

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(modes.size());
        for (Mode m : modes) {
            b.writeUtf(m.id(), 32);
            b.writeUtf(m.label(), 64);
        }
        b.writeVarInt(maps.size());
        for (MapRow r : maps) {
            b.writeUtf(r.name(), 64);
            b.writeVarInt(r.players());
            b.writeVarInt(r.max());
            b.writeUtf(r.state(), 32);
            b.writeUtf(r.mode(), 32);
            b.writeVarInt(r.modes().size());
            for (String s : r.modes()) {
                b.writeUtf(s, 32);
            }
            b.writeBoolean(r.free());
            b.writeBoolean(r.joinable());
            b.writeUtf(r.lock(), 16);
            b.writeVarInt(r.seconds() + 1);
        }
        b.writeUtf(message, 256);
        b.writeBoolean(close);
    }

    public static S2CPlay decode(FriendlyByteBuf b) {
        S2CPlay s = new S2CPlay();
        int n = Math.min(b.readVarInt(), 32);
        for (int i = 0; i < n; i++) {
            s.modes.add(new Mode(b.readUtf(32), b.readUtf(64)));
        }
        n = Math.min(b.readVarInt(), 128);
        for (int i = 0; i < n; i++) {
            String name = b.readUtf(64);
            int players = b.readVarInt();
            int max = b.readVarInt();
            String state = b.readUtf(32);
            String mode = b.readUtf(32);
            int k = Math.min(b.readVarInt(), 32);
            List<String> modes = new ArrayList<>();
            for (int j = 0; j < k; j++) {
                modes.add(b.readUtf(32));
            }
            s.maps.add(new MapRow(name, players, max, state, mode, modes, b.readBoolean(), b.readBoolean(), b.readUtf(16),
                    b.readVarInt() - 1));
        }
        s.message = b.readUtf(256);
        s.close = b.readBoolean();
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.PlayScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
