package fr.fallenlegion.net;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** Annonce a l'ecran (remplace le chat pour les messages du mod). */
public class S2CNotice {
    public final Component text;
    public final int color;

    public S2CNotice(Component text, int color) {
        this.text = text;
        this.color = color;
    }

    public void encode(FriendlyByteBuf b) {
        b.writeComponent(text);
        b.writeInt(color);
    }

    public static S2CNotice decode(FriendlyByteBuf b) {
        return new S2CNotice(b.readComponent(), b.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.NoticeHud.add(text, color));
        ctx.get().setPacketHandled(true);
    }
}
