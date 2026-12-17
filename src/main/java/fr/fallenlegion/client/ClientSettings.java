package fr.fallenlegion.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Reglages du joueur (cote client) : position des elements du HUD du mod et options.
 * Fichier config/fallenlegion-client.json. Positions en fraction de la place libre :
 * x = fx * (largeur ecran - largeur element), 0 = bord gauche/haut, 1 = bord droit/bas.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSettings {
    private ClientSettings() {
    }

    public static class Data {
        public Map<String, float[]> pos = new LinkedHashMap<>();
        public boolean notices = true;
        public int noticeSeconds = 6;
        public boolean medals = true;
        public boolean medalSound = true;
        public boolean streakHud = true;
        public boolean eventHud = true;
        public String pauseAnim = "relief";
    }

    /** Positions par defaut (fx, fy). */
    public static final Map<String, float[]> DEFAULTS = new LinkedHashMap<>();

    static {
        DEFAULTS.put("notices", new float[]{0.5f, 0.10f});
        DEFAULTS.put("medals", new float[]{0.5f, 0.60f});
        DEFAULTS.put("streaks", new float[]{0.985f, 0.82f});
        DEFAULTS.put("event", new float[]{0.01f, 0.32f});
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Data data;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("fallenlegion-client.json");
    }

    public static Data get() {
        if (data == null) {
            Data d = null;
            try {
                if (Files.exists(file())) {
                    try (Reader r = Files.newBufferedReader(file(), StandardCharsets.UTF_8)) {
                        d = GSON.fromJson(r, Data.class);
                    }
                }
            } catch (Exception ignored) {
                // fichier abime : valeurs par defaut
            }
            data = d == null ? new Data() : d;
            if (data.pos == null) {
                data.pos = new LinkedHashMap<>();
            }
        }
        return data;
    }

    public static void save() {
        try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
            GSON.toJson(get(), w);
        } catch (Exception ignored) {
            // lecture seule : tant pis
        }
    }

    public static float[] pos(String key) {
        float[] p = get().pos.get(key);
        return p != null && p.length == 2 ? p : DEFAULTS.get(key);
    }

    public static void setPos(String key, float fx, float fy) {
        get().pos.put(key, new float[]{clamp(fx), clamp(fy)});
    }

    public static void resetPositions() {
        get().pos.clear();
    }

    /** Coin haut-gauche d'un element de taille w x h sur un ecran sw x sh. */
    public static int[] place(String key, int w, int h, int sw, int sh) {
        float[] p = pos(key);
        return new int[]{Math.round(p[0] * Math.max(0, sw - w)), Math.round(p[1] * Math.max(0, sh - h))};
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
