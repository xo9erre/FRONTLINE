package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Survie : menu de preparation (avant la vague 1) ou d'entre-vagues (cartes bonus + boutique).
 * phase 0 = fermer le menu. open = ouvrir meme si le joueur l'avait ferme ; sinon simple mise a jour.
 */
public class S2CCoopBonus {
    public record Card(String id, String label, String desc, String icon) {
    }

    public record Item(String id, String label, String desc, String icon, int price, int bought, int max, boolean available) {
    }

    public int phase;
    public boolean open;
    public int wave;
    /** Temps restant en secondes, -1 = illimite. */
    public int seconds = -1;
    public final List<Card> cards = new ArrayList<>();
    public String picked = "";
    public int coins;
    public final List<Item> shop = new ArrayList<>();
    public int ready;
    public int total;
    public boolean meReady;
    public boolean chef;
    public String chefName = "";
    public String message = "";
    public boolean ok = true;

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(phase);
        b.writeBoolean(open);
        b.writeVarInt(wave);
        b.writeVarInt(seconds);
        b.writeVarInt(cards.size());
        for (Card c : cards) {
            b.writeUtf(c.id(), 32);
            b.writeUtf(c.label(), 64);
            b.writeUtf(c.desc(), 160);
            b.writeUtf(c.icon(), 128);
        }
        b.writeUtf(picked, 64);
        b.writeVarInt(coins);
        b.writeVarInt(shop.size());
        for (Item i : shop) {
            b.writeUtf(i.id(), 32);
            b.writeUtf(i.label(), 64);
            b.writeUtf(i.desc(), 160);
            b.writeUtf(i.icon(), 128);
            b.writeVarInt(i.price());
            b.writeVarInt(i.bought());
            b.writeVarInt(i.max());
            b.writeBoolean(i.available());
        }
        b.writeVarInt(ready);
        b.writeVarInt(total);
        b.writeBoolean(meReady);
        b.writeBoolean(chef);
        b.writeUtf(chefName, 32);
        b.writeUtf(message, 200);
        b.writeBoolean(ok);
    }

    public static S2CCoopBonus decode(FriendlyByteBuf b) {
        S2CCoopBonus s = new S2CCoopBonus();
        s.phase = b.readVarInt();
        s.open = b.readBoolean();
        s.wave = b.readVarInt();
        s.seconds = b.readVarInt();
        int n = Math.min(b.readVarInt(), 8);
        for (int i = 0; i < n; i++) {
            s.cards.add(new Card(b.readUtf(32), b.readUtf(64), b.readUtf(160), b.readUtf(128)));
        }
        s.picked = b.readUtf(64);
        s.coins = b.readVarInt();
        int k = Math.min(b.readVarInt(), 64);
        for (int i = 0; i < k; i++) {
            s.shop.add(new Item(b.readUtf(32), b.readUtf(64), b.readUtf(160), b.readUtf(128), b.readVarInt(), b.readVarInt(),
                    b.readVarInt(), b.readBoolean()));
        }
        s.ready = b.readVarInt();
        s.total = b.readVarInt();
        s.meReady = b.readBoolean();
        s.chef = b.readBoolean();
        s.chefName = b.readUtf(32);
        s.message = b.readUtf(200);
        s.ok = b.readBoolean();
        return s;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.CoopBonusScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
