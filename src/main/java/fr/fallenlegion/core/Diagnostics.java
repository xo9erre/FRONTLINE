package fr.fallenlegion.core;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import fr.fallenlegion.core.dom.DomStore;
import fr.fallenlegion.core.elim.ElimConfig;

/** Etat de l'addon : est-il charge, et ses mixins sont-ils bien accroches au mod COD Matchmaking ? */
public final class Diagnostics {

    public static final String VERSION = "1.12.1";

    private static final String[][] TARGETS = {
            {"com.codmatchmaking.loadout.TaczLoadoutBuilder", "couteaux/grenades au spawn et slots items"},
            {"com.codmatchmaking.weapon.WeaponRegistry", "registre d'armes, deblocages, armes recompense"},
            {"com.codmatchmaking.game.GameSession", "modes elimination et domination"},
            {"com.codmatchmaking.command.TDMCommand", "/tdm setmode elimination|domination"},
            {"com.codmatchmaking.network.client.C2SRequestMapListPacket", "menu play : ELIM / DOM (cote serveur)"},
            {"com.codmatchmaking.event.ServerEventHandler", "XP externe (temps de jeu, monstres, connexion)"},
            {"com.codmatchmaking.network.client.C2SSaveCustomLoadoutPacket", "armes debloquees a l'enregistrement du loadout"},
    };

    private Diagnostics() {}

    /** Interroge directement Mixin : version, configs enregistrees, et ce qui est prevu pour notre config. */
    private static void mixinInfo(List<String> out) {
        ClassLoader cl = Diagnostics.class.getClassLoader();
        try {
            try {
                Class<?> boot = Class.forName("org.spongepowered.asm.launch.MixinBootstrap", false, cl);
                out.add("Mixin version : " + boot.getField("VERSION").get(null));
            } catch (Throwable t) {
                out.add("Mixin version : inconnue (" + t.getClass().getSimpleName() + ")");
            }
            Class<?> mixins = Class.forName("org.spongepowered.asm.mixin.Mixins", false, cl);
            Object configs = mixins.getMethod("getConfigs").invoke(null);
            Class<?> cfgClass = Class.forName("org.spongepowered.asm.mixin.transformer.Config", false, cl);
            Class<?> iCfg = Class.forName("org.spongepowered.asm.mixin.extensibility.IMixinConfig", false, cl);
            List<String> names = new ArrayList<>();
            boolean found = false;
            for (Object c : (java.util.Collection<?>) configs) {
                String name = String.valueOf(cfgClass.getMethod("getName").invoke(c));
                names.add(name);
                if (name.contains("fallenlegion-core")) {
                    found = true;
                    Object ic = cfgClass.getMethod("getConfig").invoke(c);
                    Object targets = iCfg.getMethod("getTargets").invoke(ic);
                    out.add("Mixin : config fallenlegion-core ENREGISTREE, cibles preparees : " + targets);
                }
            }
            out.add("Mixin : configs encore en attente = " + names + " (vide = toutes deja traitees, normal)");
        } catch (Throwable t) {
            out.add("Mixin : interrogation impossible : " + t);
        }
    }

    private static int applied(String className) {
        try {
            Class<?> c = Class.forName(className, false, Diagnostics.class.getClassLoader());
            int n = 0;
            for (Method m : c.getDeclaredMethods()) {
                // Mixin renomme les methodes fusionnees (ex. handler$zab000$codlrfix$grenade) : on cherche le nom d'origine dedans.
                if (m.getName().contains("codlrfix$")) {
                    n++;
                }
            }
            return n;
        } catch (Throwable t) {
            return -1;
        }
    }

    public static List<String> report(String mapNameForDom) {
        List<String> out = new ArrayList<>();
        out.add("Core " + VERSION + " charge (addon COD Matchmaking x LR Tactical).");
        mixinInfo(out);
        out.add("COD Matchmaking : " + (applied("com.codmatchmaking.game.GameSession") >= 0 ? "present" : "ABSENT"));
        try {
            Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI", false, Diagnostics.class.getClassLoader());
            out.add("LR Tactical : present");
        } catch (Throwable t) {
            out.add("LR Tactical : ABSENT");
        }
        int ok = 0;
        for (String[] t : TARGETS) {
            int n = applied(t[0]);
            String shortName = t[0].substring(t[0].lastIndexOf('.') + 1);
            if (n > 0) {
                ok++;
                out.add("[OK] " + shortName + " (" + n + " accroches) - " + t[1]);
            } else if (n == 0) {
                out.add("[NON APPLIQUE] " + shortName + " - " + t[1]);
            } else {
                out.add("[CLASSE INTROUVABLE] " + shortName);
            }
        }
        if (ok == TARGETS.length) {
            out.add("=> Tous les accroches sont actifs.");
        } else {
            out.add("=> PROBLEME : des accroches (mixins) ne sont pas appliques. Les fonctions concernees ne marcheront pas. "
                    + "Envoie ce rapport et le latest.log.");
        }
        out.add("Mode elimination : maps dont le nom commence par '" + ElimConfig.mapPrefix + "'");
        if (mapNameForDom != null && !mapNameForDom.isEmpty()) {
            String mode = ModeStore.get(mapNameForDom);
            out.add("Map " + mapNameForDom + " : mode addon = " + (mode == null ? "aucun (mode normal du mod)" : mode)
                    + ", " + DomStore.get(mapNameForDom).size() + " point(s) de domination");
        }
        return out;
    }
}
