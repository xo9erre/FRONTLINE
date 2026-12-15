package fr.frontlinemain.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Roulette d'une caisse ouverte : cartes, index gagnant, gain (deja donne cote serveur). */
public class S2CCrateRoll {
    public final String caseName;
    public final int durationMs;
    public final int winIndex;
    /** Decalage dans la carte gagnante (0..1000) : l'aiguille ne tombe pas toujours au centre. */
    public final int offset;
    public final String result;
    public final String tierLabel;
    public final int tierRgb;
    public final List<S2CCrates.Loot> cards;

    public S2CCrateRoll(String caseName, int durationMs, int winIndex, int offset, String result, String tierLabel, int tierRgb,
                        List<S2CCrates.Loot> cards) {
        this.caseName = caseName;
        this.durationMs = durationMs;
        this.winIndex = winIndex;
        this.offset = offset;
        this.result = result;
        this.tierLabel = tierLabel;
        this.tierRgb = tierRgb;
        this.cards = cards;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(caseName);
        b.writeVarInt(durationMs);
        b.writeVarInt(winIndex);
        b.writeVarInt(offset);
        b.writeUtf(result);
        b.writeUtf(tierLabel);
        b.writeInt(tierRgb);
        b.writeVarInt(cards.size());
        for (S2CCrates.Loot l : cards) {
            l.write(b);
        }
    }

    public static S2CCrateRoll decode(FriendlyByteBuf b) {
        String name = b.readUtf();
        int d = b.readVarInt();
        int w = b.readVarInt();
        int o = b.readVarInt();
        String r = b.readUtf();
        String tl = b.readUtf();
        int rgb = b.readInt();
        int n = b.readVarInt();
        List<S2CCrates.Loot> cards = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            cards.add(S2CCrates.Loot.read(b));
        }
        return new S2CCrateRoll(name, d, w, o, r, tl, rgb, cards);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.frontlinemain.client.ClientCrates.onRoll(this));
        ctx.get().setPacketHandled(true);
    }
}
