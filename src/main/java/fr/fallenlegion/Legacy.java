package fr.fallenlegion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;

/**
 * Migration depuis les anciens noms (frontlinemain + codlrfix) vers Fallen Legion.
 * Les anciens fichiers sont COPIES (jamais supprimes) la premiere fois que le nouveau manque :
 * un retour en arriere reste possible.
 */
public final class Legacy {
    private Legacy() {}

    /** config/fallenlegion-&lt;name&gt;, repris de config/codlrfix-&lt;name&gt; s'il n'existe pas encore. */
    public static Path config(String name) {
        return config("fallenlegion-" + name, "codlrfix-" + name);
    }

    /** config/&lt;newName&gt;, repris de config/&lt;oldName&gt; s'il n'existe pas encore. */
    public static Path config(String newName, String oldName) {
        Path dst = Path.of("config", newName);
        copyIfMissing(Path.of("config", oldName), dst);
        return dst;
    }

    /** Dossier newDir, rempli avec le contenu de oldDir la premiere fois. */
    public static Path dir(Path newDir, Path oldDir) {
        if (!Files.exists(newDir) && Files.isDirectory(oldDir)) {
            try (Stream<Path> walk = Files.walk(oldDir)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    Path t = newDir.resolve(oldDir.relativize(p).toString());
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(t);
                    } else {
                        Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES);
                    }
                }
                FallenLegion.LOGGER.info("[FallenLegion] {} repris de {}", newDir, oldDir);
            } catch (IOException e) {
                FallenLegion.LOGGER.error("[FallenLegion] migration de {} impossible", oldDir, e);
            }
        }
        return newDir;
    }

    private static void copyIfMissing(Path src, Path dst) {
        if (!Files.exists(dst) && Files.exists(src)) {
            try {
                Files.copy(src, dst, StandardCopyOption.COPY_ATTRIBUTES);
                FallenLegion.LOGGER.info("[FallenLegion] {} repris de {}", dst, src);
            } catch (IOException e) {
                FallenLegion.LOGGER.error("[FallenLegion] migration de {} impossible", src, e);
            }
        }
    }
}
