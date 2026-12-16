package fr.fallenlegion.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import fr.fallenlegion.core.dom.DomCommand;
import fr.fallenlegion.core.elim.ElimConfig;
import fr.fallenlegion.core.unlock.UnlockCommand;
import fr.fallenlegion.core.xp.XpCommand;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Evenements propres a l'addon (independants des mixins) :
 * enregistre toutes les commandes et ecrit le rapport de diagnostic dans le log au demarrage du serveur.
 */
@Mod.EventBusSubscriber(modid = "fallenlegion")
public class CoreEvents {

    /** Appele par FallenLegion (avant /fl, pour que les alias /fl ... trouvent ces commandes). */
    public static void registerCommands(CommandDispatcher<CommandSourceStack> d) {
        XpCommand.register(d);
        UnlockCommand.register(d);
        LrCheckCommand.register(d);
        DomCommand.register(d);
        fr.fallenlegion.core.skin.SkinCommand.register(d);
        fr.fallenlegion.core.cases.CaseCommand.register(d);
        d.register(Commands.literal("flstatus")
                .executes(ctx -> status(ctx, null))
                .then(Commands.argument("map", StringArgumentType.word())
                        .executes(ctx -> status(ctx, StringArgumentType.getString(ctx, "map")))));
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        ElimConfig.load();
        for (String line : Diagnostics.report(null)) {
            LrBridge.LOGGER.info("[FallenLegion] {}", line);
        }
    }

    private static int startTicks;
    private static boolean skinsRegistered;

    /** Quelques secondes apres le demarrage, ajoute les skins crees (tacz/knife_skins.zip) a COD Matchmaking. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!"END".equals(String.valueOf(event.phase))) {
            return;
        }
        fr.fallenlegion.core.cases.CaseManager.onServerTick();
        if (skinsRegistered) {
            return;
        }
        if (++startTicks >= 200) {
            skinsRegistered = true;
            int n = fr.fallenlegion.core.skin.SkinForge.registerInMatchmaking();
            if (n > 0) {
                LrBridge.LOGGER.info("[FallenLegion] {} skin(s) de couteau ajoute(s) a COD Matchmaking.", n);
            }
        }
    }

    private static int status(CommandContext<CommandSourceStack> ctx, String map) {
        ElimConfig.load();
        for (String line : Diagnostics.report(map)) {
            ChatFormatting color = line.startsWith("[OK]") || line.startsWith("=> Tous") ? ChatFormatting.GREEN
                    : (line.startsWith("[") || line.startsWith("=> PROBL") || line.contains("ABSENT") ? ChatFormatting.RED : ChatFormatting.WHITE);
            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(color), false);
        }
        return 1;
    }
}
