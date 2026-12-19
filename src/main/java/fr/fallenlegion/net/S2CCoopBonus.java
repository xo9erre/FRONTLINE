package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Survie : 3 bonus proposes (menu a cartes). Liste vide = fermer le menu. */
public class S2CCoopBonus {
    public record Card(String id, String label, String desc, String icon) {
    }

    public int seconds;
    public final List<Card> cards = new ArrayList<>();

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(seconds);
        b.writeVarInt(cards.size());
        for (Card c : cards) {
            b.writeUtf(c.id(), 32);
            b.writeUtf(c.label(), 64);
            b.writeUtf(c.desc(), 160);
            b.writeUtf(c.icon(), 128);
        }
    }

    public static S2CCoopBonus decode(FriendlyByteBuf b) {
        S2CCoopBonus s = new S2CCoopBonus();
        s.seconds = b.readVarInt();
        int n = Math.min(b.readVarInt(), 8);
        for (int i = 0; i < n; i++) {
            s.cards.add(new Card(b.readUtf(32), b.readUtf(64), b.readUtf(160), b.readUtf(128)));
        }
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.CoopBonusScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
