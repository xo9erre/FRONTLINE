package fr.fallenlegion;

import com.codmatchmaking.game.GameManager;
import com.codmatchmaking.game.GameMode;
import com.codmatchmaking.game.GameSession;
import com.codmatchmaking.map.MapDefinition;
import com.codmatchmaking.map.MapRegistry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;

/**
 * Quels modes une carte peut accueillir, et changement du mode d'une carte.
 *
 * Detection automatique d'apres ce qui est configure sur la carte :
 *  TDM, Elimination : spawns rouges et bleus    Domination : idem + points codlrfix (/tdmdom add)
 *  FFA : spawns solo                            Battle Royale : spawns solo + coffres (/br chest)
 *  Gun Game : spawns du mode + au moins un loadout
 * L'admin peut ensuite interdire un mode sur une carte : /fl modes <carte> disable <mode>.
 */
public final class MapModes {
    private MapModes() {
    }

    public static boolean codlrfixLoaded() {
        return true; // coeur integre a Fallen Legion
    }

    /** Raison pour laquelle la carte ne peut pas accueillir le mode, ou null si elle le peut. */
    public static String whyNot(MapDefinition def, FlMode mode) {
        BrMaps.MapData data = BrMaps.get(def.getName());
        if (data != null && data.disabledModes.stream().anyMatch(m -> m.equalsIgnoreCase(mode.name()))) {
            return "interdit par l'admin";
        }
        boolean teams = !def.getRedSpawns().isEmpty() && !def.getBlueSpawns().isEmpty();
        boolean solo = !def.getSoloSpawns().isEmpty();
        boolean loadouts = !def.getLoadouts().isEmpty();
        return switch (mode) {
            case TDM -> teams ? null : "pas de spawns rouges ET bleus";
            case FFA -> solo ? null : "pas de spawns solo";
            case GUNGAME_FFA -> !solo ? "pas de spawns solo" : (loadouts ? null : "aucun loadout");
            case GUNGAME_TEAM -> !teams ? "pas de spawns rouges ET bleus" : (loadouts ? null : "aucun loadout");
            case ELIMINATION -> !codlrfixLoaded() ? "codlrfix absent" : (teams ? null : "pas de spawns rouges ET bleus");
            case DOMINATION -> !codlrfixLoaded() ? "codlrfix absent"
                    : !teams ? "pas de spawns rouges ET bleus"
                    : (dominationPoints(def.getName()) > 0 ? null : "aucun point de domination (/tdmdom add)");
            case INFECTED, COOP -> solo ? null : "pas de spawns solo";
            case BR -> !solo ? "pas de spawns solo"
                    : (data != null && !data.chests.isEmpty() ? null : "aucun coffre (/br chest ... scan)");
        };
    }

    public static boolean canHost(MapDefinition def, FlMode mode) {
        return whyNot(def, mode) == null;
    }

    private static int dominationPoints(String map) {
        try {
            Class<?> store = Class.forName("fr.fallenlegion.core.dom.DomStore", true, MapModes.class.getClassLoader());
            Method get = store.getMethod("get", String.class);
            return get.invoke(null, map) instanceof Collection<?> c ? c.size() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Mode actuel de la carte. */
    public static FlMode current(MapDefinition def) {
        if (def.getGameMode() == GameMode.FFA && BrMaps.isEnabled(def.getName())) {
            return FlMode.BR;
        }
        if (def.getGameMode() == GameMode.FFA && BrMaps.isInfected(def.getName())) {
            return FlMode.INFECTED;
        }
        if (def.getGameMode() == GameMode.FFA && BrMaps.isCoop(def.getName())) {
            return FlMode.COOP;
        }
        if (def.getGameMode() == GameMode.TDM && codlrfixLoaded()) {
            try {
                Class<?> store = Class.forName("fr.fallenlegion.core.ModeStore", true, MapModes.class.getClassLoader());
                Object mode = store.getMethod("effective", String.class).invoke(null, def.getName());
                if ("ELIMINATION".equals(mode)) {
                    return FlMode.ELIMINATION;
                }
                if ("DOMINATION".equals(mode)) {
                    return FlMode.DOMINATION;
                }
            } catch (Throwable ignored) {
            }
        }
        return switch (def.getGameMode()) {
            case FFA -> FlMode.FFA;
            case GUN_GAME_FFA -> FlMode.GUNGAME_FFA;
            case GUN_GAME_TEAM -> FlMode.GUNGAME_TEAM;
            default -> FlMode.TDM;
        };
    }

    /**
     * Carte libre = aucune session, ou session vide hors partie. {@code except} (la session qui vote)
     * compte comme libre : on peut rejouer la meme carte dans un autre mode.
     */
    public static boolean isFree(MapDefinition def, GameSession except) {
        GameSession s = GameManager.getInstance().getSession(def.getName());
        if (s == null || s == except) {
            return true;
        }
        return s.getPlayerCount() == 0 && s.getState() != com.codmatchmaking.game.MatchState.PLAYING;
    }

    public static List<MapDefinition> freeMapsFor(FlMode mode, GameSession except) {
        List<MapDefinition> out = new ArrayList<>();
        for (MapDefinition def : MapRegistry.getInstance().getAllMaps()) {
            if (canHost(def, mode) && isFree(def, except)) {
                out.add(def);
            }
        }
        return out;
    }

    /**
     * Passe la carte dans le mode voulu via /tdm setmode (ce qui laisse codlrfix gerer
     * elimination/domination et nettoyer son propre reglage), puis le drapeau BR.
     */
    public static boolean apply(MinecraftServer server, String map, FlMode mode) {
        MapDefinition def = MapRegistry.getInstance().getMap(map);
        if (def == null) {
            return false;
        }
        if (current(def) != mode) {
            String cmd = "tdm setmode " + def.getName() + " " + mode.setmodeKeyword;
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
        }
        boolean br = mode == FlMode.BR;
        boolean inf = mode == FlMode.INFECTED;
        boolean coop = mode == FlMode.COOP;
        BrMaps.MapData data = BrMaps.get(def.getName());
        if (br || inf || coop || (data != null && (data.enabled || data.infected || data.coop))) {
            BrMaps.MapData d = BrMaps.getOrCreate(def.getName());
            d.enabled = br;
            d.infected = inf;
            d.coop = coop;
            BrMaps.save();
        }
        FlMode now = current(def);
        if (now != mode) {
            FallenLegion.LOGGER.warn("[FallenLegion] {} : mode {} demande, {} obtenu", def.getName(), mode, now);
        }
        return now == mode;
    }

    public static String key(String map) {
        return map.toLowerCase(Locale.ROOT);
    }
}
