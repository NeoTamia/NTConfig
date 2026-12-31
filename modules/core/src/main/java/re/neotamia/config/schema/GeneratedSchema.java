package re.neotamia.config.schema;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.migration.version.MigrationVersion;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.write.Dialect;
import re.neotamia.schema.write.SchemaWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A schema generated from a configuration model. Immutable; writing it is pure apart from the file
 * {@link #writeTo(Path, SchemaReference, Dialect)} creates.
 * <p>
 * The document has no {@code $id}: {@code writeTo} adds the reference as the {@code $id} of the written
 * file when the reference is absolute, so one generation can be written under several references.
 */
public final class GeneratedSchema {
    private static final System.Logger LOGGER = System.getLogger("re.neotamia.config.schema");

    private final SchemaDocument document;
    private final @Nullable MigrationVersion version;
    private final List<SchemaWarning> warnings;

    private GeneratedSchema(@NotNull SchemaDocument document, @Nullable MigrationVersion version, @NotNull List<SchemaWarning> warnings) {
        this.document = document;
        this.version = version;
        this.warnings = warnings;
    }

    /**
     * Creates a generated schema.
     *
     * @param document the schema document, with a closed object as its root and no {@code $id}
     * @param version  the version of the model, null when it has none
     * @param warnings the keys described permissively, in descent order
     * @return the generated schema
     * @throws IllegalArgumentException when the document has an {@code $id}: {@code writeTo} sets it from
     *                                  the reference, so that one generation can be written under several
     */
    public static @NotNull GeneratedSchema of(@NotNull SchemaDocument document, @Nullable MigrationVersion version,
                                              @NotNull List<SchemaWarning> warnings) {
        Objects.requireNonNull(document, "document");
        if (document.id().isPresent())
            throw new IllegalArgumentException("A generated schema has no $id: writeTo gives it the reference when the reference is absolute.");
        return new GeneratedSchema(document, version, List.copyOf(warnings));
    }

    /**
     * The schema document.
     *
     * @return the document, with no {@code $id}
     */
    public @NotNull SchemaDocument document() {
        return document;
    }

    /**
     * The version of the model the schema describes.
     *
     * @return the version, empty when the model has none
     */
    public @NotNull Optional<MigrationVersion> version() {
        return Optional.ofNullable(version);
    }

    /**
     * The keys the generation described permissively.
     *
     * @return the warnings in descent order, unmodifiable; empty when every key is precise
     */
    public @NotNull List<SchemaWarning> warnings() {
        return warnings;
    }

    /**
     * The schema as JSON text in the default dialect (draft-07): indented, LF, final line break.
     *
     * @return the JSON text
     */
    public @NotNull String toJson() {
        return toJson(Dialect.defaultDialect());
    }

    /**
     * The schema as JSON text in a dialect.
     *
     * @param dialect the dialect
     * @return the JSON text
     */
    public @NotNull String toJson(@NotNull Dialect dialect) {
        return SchemaWriter.of(dialect).toJson(document);
    }

    /**
     * Writes the schema in draft-07, as {@link #writeTo(Path, SchemaReference, Dialect)} does.
     *
     * @param directory the directory of the schema files
     * @param reference where the schema is published
     * @return the written file
     * @throws IOException when the file cannot be written
     */
    public @NotNull Path writeTo(@NotNull Path directory, @NotNull SchemaReference reference) throws IOException {
        return writeTo(directory, reference, Dialect.defaultDialect());
    }

    /**
     * Writes the schema to {@code directory}, under {@code reference.fileName(version())}, and returns
     * the file. When the reference is absolute, the written document gets
     * {@code reference.resolve(version())} as its {@code $id}; under a relative reference it has none. Creates
     * the directory if needed; replaces an existing file atomically (a temporary file in the same
     * directory, then a rename). Logs the warnings once per call through {@code System.Logger}
     * {@code "re.neotamia.config.schema"} at {@code WARNING}, one record per warning.
     *
     * @param directory the directory of the schema files
     * @param reference where the schema is published
     * @param dialect   the dialect to write
     * @return the written file
     * @throws IOException when the directory or the file cannot be written
     */
    public @NotNull Path writeTo(@NotNull Path directory, @NotNull SchemaReference reference, @NotNull Dialect dialect) throws IOException {
        final SchemaDocument written = reference.isAbsolute() ? document.toBuilder().id(reference.resolve(version)).build() : document;
        final String json = SchemaWriter.of(dialect).toJson(written);
        Files.createDirectories(directory);
        final Path file = directory.resolve(reference.fileName(version));
        // Atomically, as a save with REPLACE_ATOMIC: a temporary file beside the target, then a rename, so
        // that a crash never leaves a truncated schema.
        final Path temporary = Files.createTempFile(directory, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        for (final SchemaWarning warning : warnings)
            LOGGER.log(System.Logger.Level.WARNING, "Schema " + file + ": " + warning.message());
        return file;
    }

    @Override
    public String toString() {
        return "GeneratedSchema[version=" + version + ", warnings=" + warnings.size() + "]";
    }
}
