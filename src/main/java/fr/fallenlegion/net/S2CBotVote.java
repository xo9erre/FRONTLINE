package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Vote des bots affiche en HUD. result : 0 en cours, 1 bots actives, 2 pas de bots. mine : -1 pas vote, 0 non, 1 oui. */
public class S2CBotVote {
    public final int seconds;
    public final int yes;
    public final int no;
    public final int mine;
    public final int result;

    public S2CBotVote(int seconds, int yes, int no, int mine, int result) {
        this.seconds = seconds;
        this.yes = yes;
        this.no = no;
        this.mine = mine;
        this.result = result;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(seconds);
        b.writeVarInt(yes);
        b.writeVarInt(no);
        b.writeByte(mine);
        b.writeByte(result);
    }

    public static S2CBotVote decode(FriendlyByteBuf b) {
        return new S2CBotVote(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readByte(), b.readByte());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.BotVoteHud.receive(this));
        ctx.get().setPacketHandled(true);
    }
}
