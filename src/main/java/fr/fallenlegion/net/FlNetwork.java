package fr.fallenlegion.net;

import fr.fallenlegion.FallenLegion;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Canal reseau du mod. Accepte les clients sans le mod (ils n'ont simplement pas le menu de stats). */
public final class FlNetwork {
    private static final String VERSION = "21";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(FallenLegion.MOD_ID, "main"),
            () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION));

    private FlNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(C2SRequestStats.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SRequestStats::encode).decoder(C2SRequestStats::decode)
                .consumerMainThread(C2SRequestStats::handle).add();
        CHANNEL.messageBuilder(C2SJoinRanked.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SJoinRanked::encode).decoder(C2SJoinRanked::decode)
                .consumerMainThread(C2SJoinRanked::handle).add();
        CHANNEL.messageBuilder(S2CStats.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CStats::encode).decoder(S2CStats::decode)
                .consumerMainThread(S2CStats::handle).add();
        CHANNEL.messageBuilder(S2CRankInfo.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CRankInfo::encode).decoder(S2CRankInfo::decode)
                .consumerMainThread(S2CRankInfo::handle).add();
        CHANNEL.messageBuilder(C2SCrates.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SCrates::encode).decoder(C2SCrates::decode)
                .consumerMainThread(C2SCrates::handle).add();
        CHANNEL.messageBuilder(S2CCrates.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCrates::encode).decoder(S2CCrates::decode)
                .consumerMainThread(S2CCrates::handle).add();
        CHANNEL.messageBuilder(S2CCrateRoll.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCrateRoll::encode).decoder(S2CCrateRoll::decode)
                .consumerMainThread(S2CCrateRoll::handle).add();
        CHANNEL.messageBuilder(S2CStreak.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CStreak::encode).decoder(S2CStreak::decode)
                .consumerMainThread(S2CStreak::handle).add();
        CHANNEL.messageBuilder(S2CGlow.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CGlow::encode).decoder(S2CGlow::decode)
                .consumerMainThread(S2CGlow::handle).add();
        CHANNEL.messageBuilder(S2CMedal.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CMedal::encode).decoder(S2CMedal::decode)
                .consumerMainThread(S2CMedal::handle).add();
        CHANNEL.messageBuilder(C2SStreaks.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SStreaks::encode).decoder(C2SStreaks::decode)
                .consumerMainThread(C2SStreaks::handle).add();
        CHANNEL.messageBuilder(S2CStreakMenu.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CStreakMenu::encode).decoder(S2CStreakMenu::decode)
                .consumerMainThread(S2CStreakMenu::handle).add();
        CHANNEL.messageBuilder(S2CNotice.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CNotice::encode).decoder(S2CNotice::decode)
                .consumerMainThread(S2CNotice::handle).add();
        CHANNEL.messageBuilder(S2CCosmetics.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCosmetics::encode).decoder(S2CCosmetics::decode)
                .consumerMainThread(S2CCosmetics::handle).add();
        CHANNEL.messageBuilder(C2SReferral.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SReferral::encode).decoder(C2SReferral::decode)
                .consumerMainThread(C2SReferral::handle).add();
        CHANNEL.messageBuilder(S2CReferral.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CReferral::encode).decoder(S2CReferral::decode)
                .consumerMainThread(S2CReferral::handle).add();
        CHANNEL.messageBuilder(C2STrims.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2STrims::encode).decoder(C2STrims::decode)
                .consumerMainThread(C2STrims::handle).add();
        CHANNEL.messageBuilder(S2CTrims.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CTrims::encode).decoder(S2CTrims::decode)
                .consumerMainThread(S2CTrims::handle).add();
        CHANNEL.messageBuilder(C2SNoel.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SNoel::encode).decoder(C2SNoel::decode)
                .consumerMainThread(C2SNoel::handle).add();
        CHANNEL.messageBuilder(S2CNoel.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CNoel::encode).decoder(S2CNoel::decode)
                .consumerMainThread(S2CNoel::handle).add();
        CHANNEL.messageBuilder(S2CRadarPulse.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CRadarPulse::encode).decoder(S2CRadarPulse::decode)
                .consumerMainThread(S2CRadarPulse::handle).add();
        CHANNEL.messageBuilder(S2CEvent.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CEvent::encode).decoder(S2CEvent::decode)
                .consumerMainThread(S2CEvent::handle).add();
        CHANNEL.messageBuilder(C2SPass.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SPass::encode).decoder(C2SPass::decode)
                .consumerMainThread(C2SPass::handle).add();
        CHANNEL.messageBuilder(S2CPass.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CPass::encode).decoder(S2CPass::decode)
                .consumerMainThread(S2CPass::handle).add();
        CHANNEL.messageBuilder(C2SClan.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SClan::encode).decoder(C2SClan::decode)
                .consumerMainThread(C2SClan::handle).add();
        CHANNEL.messageBuilder(S2CClan.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CClan::encode).decoder(S2CClan::decode)
                .consumerMainThread(S2CClan::handle).add();
        CHANNEL.messageBuilder(C2SParcours.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SParcours::encode).decoder(C2SParcours::decode)
                .consumerMainThread(C2SParcours::handle).add();
        CHANNEL.messageBuilder(S2CParcours.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CParcours::encode).decoder(S2CParcours::decode)
                .consumerMainThread(S2CParcours::handle).add();
        CHANNEL.messageBuilder(C2SPlay.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SPlay::encode).decoder(C2SPlay::decode)
                .consumerMainThread(C2SPlay::handle).add();
        CHANNEL.messageBuilder(S2CPlay.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CPlay::encode).decoder(S2CPlay::decode)
                .consumerMainThread(S2CPlay::handle).add();
        CHANNEL.messageBuilder(S2CBotVote.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CBotVote::encode).decoder(S2CBotVote::decode)
                .consumerMainThread(S2CBotVote::handle).add();
        CHANNEL.messageBuilder(S2CDeathRecap.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CDeathRecap::encode).decoder(S2CDeathRecap::decode)
                .consumerMainThread(S2CDeathRecap::handle).add();
        CHANNEL.messageBuilder(C2SSurvie.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SSurvie::encode).decoder(C2SSurvie::decode)
                .consumerMainThread(C2SSurvie::handle).add();
        CHANNEL.messageBuilder(S2CSurvie.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CSurvie::encode).decoder(S2CSurvie::decode)
                .consumerMainThread(S2CSurvie::handle).add();
        CHANNEL.messageBuilder(C2SCoopBonus.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SCoopBonus::encode).decoder(C2SCoopBonus::decode)
                .consumerMainThread(C2SCoopBonus::handle).add();
        CHANNEL.messageBuilder(S2CCoopBonus.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CCoopBonus::encode).decoder(S2CCoopBonus::decode)
                .consumerMainThread(S2CCoopBonus::handle).add();
    }

    public static void sendTo(ServerPlayer player, Object msg) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    /** Le client a-t-il Fallen Legion (meme version reseau) ? */
    public static boolean hasMod(ServerPlayer player) {
        try {
            return CHANNEL.isRemotePresent(player.connection.connection);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void sendToServer(Object msg) {
        CHANNEL.sendToServer(msg);
    }
}
