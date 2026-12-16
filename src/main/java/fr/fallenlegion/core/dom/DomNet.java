package fr.fallenlegion.core.dom;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Canal reseau de l'addon (serveur -> client) pour l'interface de domination. */
public final class DomNet {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("fallenlegion", "core"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static boolean inited;

    private DomNet() {}

    public static synchronized void init() {
        if (inited) {
            return;
        }
        inited = true;
        CHANNEL.registerMessage(0, S2CDominationPacket.class, S2CDominationPacket::encode, S2CDominationPacket::decode,
                S2CDominationPacket::handle);
        CHANNEL.registerMessage(1, fr.fallenlegion.core.cases.S2CCaseOpenPacket.class, fr.fallenlegion.core.cases.S2CCaseOpenPacket::encode,
                fr.fallenlegion.core.cases.S2CCaseOpenPacket::decode, fr.fallenlegion.core.cases.S2CCaseOpenPacket::handle);
    }

    public static void sendCase(fr.fallenlegion.core.cases.S2CCaseOpenPacket message, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public static void sendToPlayer(S2CDominationPacket message, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
