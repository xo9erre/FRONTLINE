package fr.frontlinemain;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(FrontlineMain.MOD_ID)
public class FrontlineMain {
    public static final String MOD_ID = "frontlinemain";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public FrontlineMain() {
        MinecraftForge.EVENT_BUS.register(BrManager.class);
        MinecraftForge.EVENT_BUS.register(StatsEvents.class);
        MinecraftForge.EVENT_BUS.register(InfectedManager.class);
        fr.frontlinemain.net.FlNetwork.register();
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> fr.frontlinemain.client.ClientHooks::init);
        MinecraftForge.EVENT_BUS.addListener(FrontlineMain::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(FrontlineMain::onServerStarting);
    }

    public static void reloadAll() {
        BrConfig.load();
        BrMaps.load();
        BrLoot.load();
        Camos.load();
        Challenges.load();
        Crates.load();
    }

    private static void onServerStarting(ServerStartingEvent event) {
        reloadAll();
        LOGGER.info("[frontlinemain] Battle Royale pret ({} entrees de loot)", BrLoot.get().entries.size());
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        BrCommand.register(event.getDispatcher());
        FlCommand.register(event.getDispatcher());
    }
}
