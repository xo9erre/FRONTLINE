package fr.fallenlegion.net;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Etat du menu PARRAINAGE : code perso, parrain, filleuls, recompenses, resultat de la derniere saisie. */
public class S2CReferral {
    /** state : 0 en cours, 1 valide, 2 bloque. */
    public record Row(String name, int level, int state, long at) {
    }

    public final String code;
    public final String sponsor;
    public final int sponsorState;
    public final boolean canEnter;
    public final String hint;
    public final int level;
    public final int target;
    public final List<Row> rows;
    public final List<String> rewards;
    public final String message;
    public final boolean ok;

    public S2CReferral(String code, String sponsor, int sponsorState, boolean canEnter, String hint, int level, int target,
                       List<Row> rows, List<String> rewards, String message, boolean ok) {
        this.code = code;
        this.sponsor = sponsor;
        this.sponsorState = sponsorState;
        this.canEnter = canEnter;
        this.hint = hint;
        this.level = level;
        this.target = target;
        this.rows = rows;
        this.rewards = rewards;
        this.message = message;
        this.ok = ok;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeUtf(code, 16);
        b.writeUtf(sponsor, 32);
        b.writeVarInt(sponsorState + 1);
        b.writeBoolean(canEnter);
        b.writeUtf(hint, 128);
        b.writeVarInt(level);
        b.writeVarInt(target);
        b.writeVarInt(rows.size());
        for (Row r : rows) {
            b.writeUtf(r.name, 32);
            b.writeVarInt(r.level);
            b.writeVarInt(r.state);
            b.writeLong(r.at);
        }
        b.writeVarInt(rewards.size());
        for (String s : rewards) {
            b.writeUtf(s, 160);
        }
        b.writeUtf(message, 160);
        b.writeBoolean(ok);
    }

    public static S2CReferral decode(FriendlyByteBuf b) {
        String code = b.readUtf(16);
        String sponsor = b.readUtf(32);
        int st = b.readVarInt() - 1;
        boolean can = b.readBoolean();
        String hint = b.readUtf(128);
        int level = b.readVarInt();
        int target = b.readVarInt();
        int n = Math.min(b.readVarInt(), 64);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rows.add(new Row(b.readUtf(32), b.readVarInt(), b.readVarInt(), b.readLong()));
        }
        int m = Math.min(b.readVarInt(), 16);
        List<String> rewards = new ArrayList<>();
        for (int i = 0; i < m; i++) {
            rewards.add(b.readUtf(160));
        }
        return new S2CReferral(code, sponsor, st, can, hint, level, target, rows, rewards, b.readUtf(160), b.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.ReferralScreen.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
