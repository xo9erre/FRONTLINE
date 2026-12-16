package fr.fallenlegion.core;

import java.lang.reflect.Method;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import fr.fallenlegion.core.dom.DomStore;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

/** Ajoute les modes "elimination" et "domination" a la commande /tdm setmode <map> <mode> du mod. */
public final class ModeCommands {

    private ModeCommands() {}

    /**
     * Appele a la place de /tdm setmode.
     * Renvoie le resultat de la commande si c'est un de nos modes (l'original est alors annule),
     * ou null pour laisser le mod faire (tdm, ffa, gungame_ffa, gungame_team : on efface alors notre mode).
     */
    public static Integer handleSetMode(CommandContext<CommandSourceStack> ctx) {
        try {
            String mapName = StringArgumentType.getString(ctx, "mapName");
            String modeStr = StringArgumentType.getString(ctx, "mode").toLowerCase();
            String ours = null;
            if (modeStr.equals("elimination") || modeStr.equals("elim")) {
                ours = ModeStore.ELIMINATION;
            } else if (modeStr.equals("domination") || modeStr.equals("dom")) {
                ours = ModeStore.DOMINATION;
            }
            if (ours == null) {
                ModeStore.clear(mapName);
                return null;
            }

            ClassLoader cl = ModeCommands.class.getClassLoader();
            Class<?> registryClass = Class.forName("com.codmatchmaking.map.MapRegistry", true, cl);
            Object registry = registryClass.getMethod("getInstance").invoke(null);
            Object map = registryClass.getMethod("getMap", String.class).invoke(registry, mapName);
            if (map == null) {
                ctx.getSource().sendFailure(Component.literal("Map '" + mapName + "' not found!"));
                return 0;
            }
            // Ces modes sont des modes par equipes : on met le mode de base du mod sur TDM.
            Class<?> gameMode = Class.forName("com.codmatchmaking.game.GameMode", true, cl);
            Object tdm = null;
            for (Object c : gameMode.getEnumConstants()) {
                if (c instanceof Enum<?> e && e.name().equals("TDM")) {
                    tdm = c;
                }
            }
            Method setGameMode = map.getClass().getMethod("setGameMode", gameMode);
            setGameMode.invoke(map, tdm);
            registryClass.getMethod("save", String.class).invoke(registry, mapName);
            ModeStore.set(mapName, ours);

            boolean dom = ours.equals(ModeStore.DOMINATION);
            ctx.getSource().sendSuccess(() -> Component.literal("Mode " + (dom ? "DOMINATION" : "ELIMINATION")
                    + " active pour la map '" + mapName + "'.").withStyle(ChatFormatting.GREEN), true);
            if (dom && DomStore.get(mapName).isEmpty()) {
                ctx.getSource().sendSuccess(() -> Component.literal("Il n'y a encore aucun point : tiens-toi au centre d'un point et tape "
                        + "/tdmdom add " + mapName + " A").withStyle(ChatFormatting.YELLOW), false);
            } else if (!dom) {
                ctx.getSource().sendSuccess(() -> Component.literal("3 manches, une mort = hors jeu jusqu'a la fin de la manche. "
                        + "Regle le chrono d'une manche avec /tdm settimer.").withStyle(ChatFormatting.GRAY), false);
            }
            return 1;
        } catch (Throwable t) {
            LrBridge.LOGGER.warn("[FallenLegion] /tdm setmode : {}", String.valueOf(t));
            return null;
        }
    }
}
