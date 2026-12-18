package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du passe de saison pour le menu PASSE. startLabel non vide = pas encore commence. */
public class S2CPass {
    public record Tier(String label, String icon) {
    }

    public final boolean active;
    public final int season;
    public final String startLabel;
    public final int points;
    public final int tierPoints;
    public final List<Tier> tiers;
    public final List<String> rules;

    public S2CPass(boolean active, int season, String startLabel, int points, int tierPoints, List<Tier> tiers, List<String> rules) {
        this.active = active;
        this.season = season;
        this.startLabel = startLabel;
        this.points = points;
        this.tierPoints = tierPoints;
        this.tiers = tiers;
        this.rules = rules;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeBoolean(active);
        b.writeVarInt(season);
        b.writeUtf(startLabel, 64);
        b.writeVarInt(points);
        b.writeVarInt(tierPoints);
        b.writeVarInt(tiers.size());
        for (Tier t : tiers) {
            b.writeUtf(t.label(), 128);
            b.writeUtf(t.icon(), 256);
        }
        b.writeVarInt(rules.size());
        for (String r : rules) {
            b.writeUtf(r, 128);
        }
    }

    public static S2CPass decode(FriendlyByteBuf b) {
        boolean active = b.readBoolean();
        int season = b.readVarInt();
        String start = b.readUtf(64);
        int points = b.readVarInt();
        int tierPoints = b.readVarInt();
        int n = Math.min(b.readVarInt(), 200);
        List<Tier> tiers = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            tiers.add(new Tier(b.readUtf(128), b.readUtf(256)));
        }
        int m = Math.min(b.readVarInt(), 16);
        List<String> rules = new ArrayList<>();
        for (int i = 0; i < m; i++) {
            rules.add(b.readUtf(128));
        }
        return new S2CPass(active, season, start, points, tierPoints, tiers, rules);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.PassScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
