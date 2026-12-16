package fr.fallenlegion.core.cases;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Animation d'ouverture d'une caisse (roulette) envoyee au joueur. Le resultat est deja decide par le serveur. */
public class S2CCaseOpenPacket {

    public static class Card {
        public final String label;
        public final int rgb;

        public Card(String label, int rgb) {
            this.label = label;
            this.rgb = rgb;
        }
    }

    public final String caseName;
    public final int durationMs;
    public final int winnerIndex;
    /** Ou la roulette s'arrete dans la carte gagnante (0..1000). */
    public final int offsetPermille;
    public final String resultLabel;
    public final String resultTier;
    public final int resultRgb;
    public final List<Card> cards;

    public S2CCaseOpenPacket(String caseName, int durationMs, int winnerIndex, int offsetPermille, String resultLabel,
                             String resultTier, int resultRgb, List<Card> cards) {
        this.caseName = caseName;
        this.durationMs = durationMs;
        this.winnerIndex = winnerIndex;
        this.offsetPermille = offsetPermille;
        this.resultLabel = resultLabel;
        this.resultTier = resultTier;
        this.resultRgb = resultRgb;
        this.cards = cards;
    }

    public static void encode(S2CCaseOpenPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.caseName);
        buf.writeInt(m.durationMs);
        buf.writeInt(m.winnerIndex);
        buf.writeInt(m.offsetPermille);
        buf.writeUtf(m.resultLabel);
        buf.writeUtf(m.resultTier);
        buf.writeInt(m.resultRgb);
        buf.writeInt(m.cards.size());
        for (Card c : m.cards) {
            buf.writeUtf(c.label);
            buf.writeInt(c.rgb);
        }
    }

    public static S2CCaseOpenPacket decode(FriendlyByteBuf buf) {
        String name = buf.readUtf();
        int dur = buf.readInt();
        int win = buf.readInt();
        int off = buf.readInt();
        String res = buf.readUtf();
        String tier = buf.readUtf();
        int rgb = buf.readInt();
        int n = buf.readInt();
        List<Card> cards = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String label = buf.readUtf();
            int c = buf.readInt();
            cards.add(new Card(label, c));
        }
        return new S2CCaseOpenPacket(name, dur, win, off, res, tier, rgb, cards);
    }

    public static void handle(S2CCaseOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.core.cases.client.CaseClientCache.start(msg)));
        ctx.get().setPacketHandled(true);
    }
}
