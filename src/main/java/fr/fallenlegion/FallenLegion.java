package fr.fallenlegion;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(FallenLegion.MOD_ID)
public class FallenLegion {
    public static final String MOD_ID = "fallenlegion";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public FallenLegion() {
        MinecraftForge.EVENT_BUS.register(BrManager.class);
        MinecraftForge.EVENT_BUS.register(StatsEvents.class);
        MinecraftForge.EVENT_BUS.register(InfectedManager.class);
        MinecraftForge.EVENT_BUS.register(CoopManager.class);
        MinecraftForge.EVENT_BUS.register(CoopBonuses.class);
        MinecraftForge.EVENT_BUS.register(TabRanks.class);
        MinecraftForge.EVENT_BUS.register(SeasonPass.class);
        MinecraftForge.EVENT_BUS.register(Clans.class);
        MinecraftForge.EVENT_BUS.register(Bots.class);
        MinecraftForge.EVENT_BUS.register(SurvieLobby.class);
        MinecraftForge.EVENT_BUS.register(Parcours.class);
        MinecraftForge.EVENT_BUS.register(DeathRecap.class);
        MinecraftForge.EVENT_BUS.register(Groups.class);
        Killstreaks.init();
        fr.fallenlegion.core.Core.init();
        fr.fallenlegion.net.FlNetwork.register();
        net.minecraftforge.eventbus.api.IEventBus modBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
        Npcs.init(modBus);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> fr.fallenlegion.client.NpcClient.init(modBus));
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> fr.fallenlegion.client.ClientHooks::init);
        MinecraftForge.EVENT_BUS.addListener(FallenLegion::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(FallenLegion::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, Armors::onAttributes);
    }

    public static void reloadAll() {
        BrConfig.load();
        BrMaps.load();
        BrLoot.load();
        Camos.load();
        Challenges.load();
        Noel.load();
        Armors.load();
        Trims.load();
        Quests.load();
        Crates.load();
        Medals.load();
        SeasonPass.load();
    }

    private static void onServerStarting(ServerStartingEvent event) {
        reloadAll();
        LOGGER.info("[FallenLegion] Battle Royale pret ({} entrees de loot)", BrLoot.get().entries.size());
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        fr.fallenlegion.core.CoreEvents.registerCommands(event.getDispatcher());
        BrCommand.register(event.getDispatcher());
        FlCommand.register(event.getDispatcher());
        Aliases.register(event.getDispatcher());
        Clans.register(event.getDispatcher());
        Bots.register(event.getDispatcher());
        Groups.register(event.getDispatcher());
        SurvieShop.register(event.getDispatcher());
        Parcours.register(event.getDispatcher());
        CoopContracts.register(event.getDispatcher());
    }
}
