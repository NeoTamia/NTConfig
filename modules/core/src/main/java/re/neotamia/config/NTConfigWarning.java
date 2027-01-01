package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * A warning that NTConfig reports about a configuration file, through the
 * {@link NTConfigWarningHandler} of the {@link NTConfig} instance.
 *
 * @param file        the configuration file concerned
 * @param kind        what happened
 * @param unknownKeys the unknown key paths, in JSONPath form ({@code $.server.prot},
 *                    {@code $.servers[2].nmae}, {@code $['my key']}); empty when the kind is not
 *                    {@link Kind#UNKNOWN_KEYS}
 * @param backupPath  the backup that holds the file as it was before the change, or {@code null}
 *                    when nothing is removed or the file did not exist
 * @param removing    {@code true} when the reported content is being removed from the file (unknown
 *                    keys dropped, an unreadable file overwritten), {@code false} when the file
 *                    loses nothing: keys only reported by a load, or unknown keys that only the
 *                    caller's {@code FileConfig} held in memory and that are not written
 * @param message     a human-readable description of the warning, with the file and every path
 * @param cause       the error behind the warning, the parsing error of an unreadable file or the
 *                    exception of a migration hook for instance; may be {@code null}
 */
public record NTConfigWarning(
        @NotNull Path file,
        @NotNull Kind kind,
        @NotNull List<String> unknownKeys,
        @Nullable Path backupPath,
        boolean removing,
        @NotNull String message,
        @Nullable Throwable cause) {
    /**
     * Checks the mandatory components and copies the key list, so that later changes of the given
     * list do not leak into the warning.
     */
    public NTConfigWarning {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");
        unknownKeys = unknownKeys != null ? List.copyOf(unknownKeys) : List.of();
    }

    /**
     * The kinds of warnings NTConfig reports. New kinds may be added: a {@code switch} over this enum needs
     * a {@code default} branch.
     */
    public enum Kind {
        /**
         * The file holds keys that the model does not know. They are removed by the save that
         * reports them, after a backup, or only reported by a load: the next save removes them.
         */
        UNKNOWN_KEYS,
        /**
         * The existing file cannot be parsed, and the save overwrites it after a backup.
         */
        UNREADABLE_FILE,
        /**
         * A {@link re.neotamia.config.migration.hook.MigrationHook} threw an exception. The
         * migration goes on.
         */
        MIGRATION_HOOK_FAILED,
        /**
         * The caller's configuration held in memory a root schema reference key (the key of the root-key
         * style of the format, {@code $schema} for JSON and TOML) that the save did not write, because the
         * model has no schema reference and the file holds another value, which the save keeps. Never raised
         * when a reference replaces the value. {@code unknownKeys} is empty and {@code removing} is false; the
         * message gives the JSONPath of the key ({@code $['$schema']}) and both values.
         */
        SCHEMA_REFERENCE_NOT_WRITTEN
    }
}
