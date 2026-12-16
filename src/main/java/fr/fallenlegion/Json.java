package fr.fallenlegion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;
import net.minecraftforge.fml.loading.FMLPaths;

/** Lecture / ecriture des fichiers JSON de config/fallenlegion/. */
public final class Json {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private Json() {
    }

    public static Path dir() {
        Path dir = Legacy.dir(FMLPaths.CONFIGDIR.get().resolve("fallenlegion"), FMLPaths.CONFIGDIR.get().resolve("frontlinemain"));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            FallenLegion.LOGGER.error("Impossible de creer {}", dir, e);
        }
        return dir;
    }

    /** Lit le fichier ; s'il manque ou est illisible, ecrit/retourne les valeurs par defaut. */
    public static <T> T load(String fileName, Class<T> type, Supplier<T> defaults) {
        Path file = dir().resolve(fileName);
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                T value = GSON.fromJson(r, type);
                if (value != null) {
                    return value;
                }
            } catch (Exception e) {
                FallenLegion.LOGGER.error("[FallenLegion] {} illisible, valeurs par defaut utilisees (fichier garde en .bad)", file, e);
                try {
                    Files.copy(file, file.resolveSibling(fileName + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                }
            }
        }
        T value = defaults.get();
        save(fileName, value);
        return value;
    }

    public static void save(String fileName, Object value) {
        Path file = dir().resolve(fileName);
        Path tmp = file.resolveSibling(fileName + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(value, w);
        } catch (IOException e) {
            FallenLegion.LOGGER.error("[FallenLegion] ecriture de {} impossible", file, e);
            return;
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                FallenLegion.LOGGER.error("[FallenLegion] ecriture de {} impossible", file, e2);
            }
        }
    }
}
