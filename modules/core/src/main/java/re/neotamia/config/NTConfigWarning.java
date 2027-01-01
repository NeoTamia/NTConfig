package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.validate.ValidationReport;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * A warning that NTConfig reports about a configuration file, through the
 * {@link NTConfigWarningHandler} of the {@link NTConfig} instance.
 *
 * @param file        the configuration file concerned
 * @param kind        what happened
 * @param unknownKeys the unknown key paths, in the JSONPath notation of NTSchema ({@code $.server.prot},
 *                    {@code $.servers[2].nmae}, {@code $['my key']}, {@code $['server-port']}); for
 *                    {@link Kind#VALIDATION},
 *                    the paths of the {@code unknown-key} anomalies of its report; empty for the other
 *                    kinds
 * @param backupPath  the backup that holds the file as it was before the change, or {@code null}
 *                    when nothing is removed or the file did not exist
 * @param removing    {@code true} when the reported content is being removed from the file (unknown
 *                    keys dropped, an unreadable file overwritten), {@code false} when the file
 *                    loses nothing: keys only reported by a load, or unknown keys that only the
 *                    caller's {@code FileConfig} held in memory and that are not written
 * @param message     a human-readable description of the warning, with the file and every path
 * @param cause       the error behind the warning, the parsing error of an unreadable file or the
 *                    exception of a migration hook for instance; may be {@code null}
 * @param report      the warnings of a validation, for {@link Kind#VALIDATION}; the empty report
 *                    ({@link ValidationReport#empty()}) for the other kinds, never {@code null}
 */
public record NTConfigWarning(
        @NotNull Path file,
        @NotNull Kind kind,
        @NotNull List<String> unknownKeys,
        @Nullable Path backupPath,
        boolean removing,
        @NotNull String message,
        @Nullable Throwable cause,
        @NotNull ValidationReport report) {
    /**
     * Checks the mandatory components and copies the key list, so that later changes of the given
     * list do not leak into the warning. A null {@code report} becomes {@link ValidationReport#empty()},
     * so the component is never null.
     *
     * @param file        the configuration file concerned
     * @param kind        what happened
     * @param unknownKeys the unknown key paths, null for none
     * @param backupPath  the backup of the file, or null
     * @param removing    whether the reported content is being removed from the file
     * @param message     a human-readable description of the warning
     * @param cause       the error behind the warning, or null
     * @param report      the warnings of a validation, or null for the empty report
     */
    public NTConfigWarning(@NotNull Path file, @NotNull Kind kind, @Nullable List<String> unknownKeys, @Nullable Path backupPath,
                           boolean removing, @NotNull String message, @Nullable Throwable cause, @Nullable ValidationReport report) {
        this.file = Objects.requireNonNull(file, "file");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.unknownKeys = unknownKeys != null ? List.copyOf(unknownKeys) : List.of();
        this.backupPath = backupPath;
        this.removing = removing;
        this.message = Objects.requireNonNull(message, "message");
        this.cause = cause;
        this.report = report != null ? report : ValidationReport.empty();
    }

    /**
     * Returns the warnings of a validation: the report of a {@link Kind#VALIDATION} warning, the empty
     * report for the other kinds.
     *
     * @return the report, never null
     */
    @Override
    public @NotNull ValidationReport report() {
        return report;
    }

    /**
     * The kinds of warnings NTConfig reports. New kinds may be added: a {@code switch} over this enum needs
     * a {@code default} branch.
     */
    public enum Kind {
        /**
         * The file holds keys that the model does not know, and the save that reports them removes
         * them, after a backup. A load reports its unknown keys in a {@link #VALIDATION} warning instead.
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
        SCHEMA_REFERENCE_NOT_WRITTEN,
        /**
         * The warnings of one successful load, in {@link NTConfigWarning#report()}: unknown keys, implicit
         * conversions, keys filled with their default value. Delivered once per load, never when the report
         * holds no warning. {@code unknownKeys} lists the paths of the {@code unknown-key} anomalies,
         * {@code removing} is false and {@code backupPath} null: a load changes nothing in the file.
         */
        VALIDATION
    }
}
