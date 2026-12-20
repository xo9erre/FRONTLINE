package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du menu SURVIE : argent, boutique, parties en cours, classement. close = fermer l'ecran (partie rejointe). */
public class S2CSurvie {
    public record Shop(String id, String label, String desc, String icon, int price, int owned, int max) {
    }

    /** joinable : en attente (la difficulte se change encore) ; open : on peut encore y entrer (attente ou en cours). */
    public record Game(String map, String host, int diff, int players, String state, boolean joinable, boolean mine, boolean open) {
    }

    public record Row(int score, int wave, int diff, String players, String date) {
    }

    public int coins;
    public List<Shop> shop = new ArrayList<>();
    public List<Game> games = new ArrayList<>();
    public List<Row> board = new ArrayList<>();
    public String message = "";
    public boolean ok;
    public boolean close;

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(coins);
        b.writeVarInt(shop.size());
        for (Shop s : shop) {
            b.writeUtf(s.id(), 32);
            b.writeUtf(s.label(), 64);
            b.writeUtf(s.desc(), 160);
            b.writeUtf(s.icon(), 96);
            b.writeVarInt(s.price());
            b.writeVarInt(s.owned());
            b.writeVarInt(s.max());
        }
        b.writeVarInt(games.size());
        for (Game g : games) {
            b.writeUtf(g.map(), 64);
            b.writeUtf(g.host(), 32);
            b.writeVarInt(g.diff());
            b.writeVarInt(g.players());
            b.writeUtf(g.state(), 64);
            b.writeBoolean(g.joinable());
            b.writeBoolean(g.mine());
            b.writeBoolean(g.open());
        }
        b.writeVarInt(board.size());
        for (Row r : board) {
            b.writeVarInt(r.score());
            b.writeVarInt(r.wave());
            b.writeVarInt(r.diff());
            b.writeUtf(r.players(), 256);
            b.writeUtf(r.date() == null ? "" : r.date(), 16);
        }
        b.writeUtf(message, 256);
        b.writeBoolean(ok);
        b.writeBoolean(close);
    }

    public static S2CSurvie decode(FriendlyByteBuf b) {
        S2CSurvie s = new S2CSurvie();
        s.coins = b.readVarInt();
        int n = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < n; i++) {
            s.shop.add(new Shop(b.readUtf(32), b.readUtf(64), b.readUtf(160), b.readUtf(96), b.readVarInt(), b.readVarInt(), b.readVarInt()));
        }
        n = Math.min(b.readVarInt(), 32);
        for (int i = 0; i < n; i++) {
            s.games.add(new Game(b.readUtf(64), b.readUtf(32), b.readVarInt(), b.readVarInt(), b.readUtf(64), b.readBoolean(), b.readBoolean(), b.readBoolean()));
        }
        n = Math.min(b.readVarInt(), 32);
        for (int i = 0; i < n; i++) {
            s.board.add(new Row(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readUtf(256), b.readUtf(16)));
        }
        s.message = b.readUtf(256);
        s.ok = b.readBoolean();
        s.close = b.readBoolean();
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.SurvieScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
