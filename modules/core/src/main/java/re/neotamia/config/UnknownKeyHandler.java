package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * Receives the unknown configuration keys that a write dropped.
 * <p>
 * A key is unknown when it exists in the configuration file but is absent from the tree rendered
 * from the model. NTConfig never keeps such keys: it reports them (through this handler), backs the
 * file up, and then writes the file without them.
 * <p>
 * The default handler logs a warning with {@link System.Logger}. Set a custom handler with
 * {@link NTConfig#setUnknownKeyHandler(UnknownKeyHandler)} to route the report to your own logging
 * framework.
 *
 * @see NTConfig#setUnknownKeyHandler(UnknownKeyHandler)
 * @see NTConfig#setStrictUnknownKeys(boolean)
 */
@FunctionalInterface
public interface UnknownKeyHandler {
    /**
     * Called once a file has been written without the unknown keys it contained. It is not called
     * when the write fails.
     *
     * @param configPath   the configuration file that was written
     * @param unknownPaths the unknown key paths, in JSONPath form (for example {@code $.server.prot}
     *                     or {@code $.servers[2].nmae}); never empty
     * @param backupPath   the backup holding the file as it was before the removal, or {@code null}
     *                     when backups are disabled (the removed values are then lost)
     */
    void onUnknownKeys(@NotNull Path configPath, @NotNull List<String> unknownPaths, @Nullable Path backupPath);
}
