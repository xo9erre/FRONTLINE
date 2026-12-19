package fr.fallenlegion.client;

import com.codmatchmaking.client.gui.CustomLoadoutScreen;
import com.codmatchmaking.network.PacketHandler;
import com.codmatchmaking.network.client.C2SOpenLoadoutPacket;
import com.codmatchmaking.network.client.C2SRequestCustomLoadoutsPacket;
import com.codmatchmaking.network.client.C2SRequestWeaponRegistryPacket;
import fr.fallenlegion.Npcs;
import fr.fallenlegion.net.C2SRequestStats;
import fr.fallenlegion.net.FlNetwork;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/** PNJ du lobby cote client : rendu et clic droit (ouvre le menu du role). */
@OnlyIn(Dist.CLIENT)
public final class NpcClient {
    private NpcClient() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(NpcClient::onRenderers);
    }

    private static void onRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(Npcs.NPC.get(), NpcRenderer::new);
        e.registerEntityRenderer(Npcs.BOT.get(), BotRenderer::new);
    }

    public static void interact(String role) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        switch (role) {
            case "caisses" -> mc.setScreen(new CratesScreen());
            case "stats", "ranked" -> {
                FlNetwork.sendToServer(new C2SRequestStats());
                mc.setScreen(new StatsScreen(role.equals("ranked") ? StatsScreen.TAB_RANKED : StatsScreen.TAB_WEAPONS));
            }
            case "parrainage" -> mc.setScreen(new ReferralScreen(null));
            case "loadouts" -> {
                PacketHandler.sendToServer(new C2SRequestCustomLoadoutsPacket());
                PacketHandler.sendToServer(new C2SRequestWeaponRegistryPacket());
                mc.setScreen(new CustomLoadoutScreen());
            }
            case "jouer" -> PacketHandler.sendToServer(new C2SOpenLoadoutPacket());
            case "noel" -> mc.player.connection.sendCommand("noel");
            default -> {
                if (role.startsWith("cmd:") && role.length() > 4) {
                    String cmd = role.substring(4);
                    mc.player.connection.sendCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
                }
            }
        }
    }
}
