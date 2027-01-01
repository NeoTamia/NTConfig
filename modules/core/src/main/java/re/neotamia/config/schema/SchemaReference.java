package re.neotamia.config.schema;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.migration.version.MigrationVersion;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where the schemas of a model are published, and how their files are named. Immutable, value equality.
 * <p>
 * A schema file is named {@code <baseName>-v<version>.schema.json}, or {@code <baseName>.schema.json} for
 * a model with no version; the reference a configuration file carries is the location and that file name
 * joined by exactly one {@code /}.
 */
public final class SchemaReference {
    private static final Pattern UNRESERVED = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*");
    private static final Pattern DRIVE_LETTER = Pattern.compile("^[A-Za-z]:.*", Pattern.DOTALL);
    private static final Set<String> DEVICE_NAMES = Set.of("CON", "PRN", "AUX", "NUL", "COM0", "COM1", "COM2", "COM3", "COM4", "COM5",
            "COM6", "COM7", "COM8", "COM9", "LPT0", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private final String location;
    private final String baseName;

    private SchemaReference(@NotNull String location, @NotNull String baseName) {
        this.location = location;
        this.baseName = baseName;
    }

    /**
     * Creates a reference.
     *
     * @param location a relative path ("schemas", "../schemas", with {@code /} separators) or an absolute
     *                 URI ("https://example.org/schemas/"): a URI reference (spaces and {@code %} encoded),
     *                 with no query, no fragment, and no drive letter ({@code C:/} reads as a scheme: use
     *                 {@code file:///C:/...}); a trailing {@code /} is optional. A relative path whose
     *                 first segment holds a colon ({@code v1:2/schemas}) reads as an absolute URI: write
     *                 it {@code ./v1:2/schemas}
     * @param baseName the start of the file names, non-blank, made of RFC 3986 unreserved characters
     *                 only (A-Z a-z 0-9 - . _ ~), and not a device name Windows reserves (CON, PRN, AUX,
     *                 NUL, COM0-9, LPT0-9, any case, even with an extension)
     * @return the reference
     * @throws IllegalArgumentException on an invalid location or base name
     */
    public static @NotNull SchemaReference of(@NotNull String location, @NotNull String baseName) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(baseName, "baseName");
        if (location.isBlank()) throw new IllegalArgumentException("The location of a schema reference must not be blank.");
        if (location.indexOf('\\') >= 0)
            throw new IllegalArgumentException("The location of a schema reference uses '/' separators, found a '\\': " + location);
        if (DRIVE_LETTER.matcher(location).matches())
            throw new IllegalArgumentException("The location of a schema reference starts with a drive letter, which reads as a URI scheme: "
                    + location + ". Use a relative path, or an absolute file URI such as file:///C:/schemas.");
        final URI uri;
        try {
            uri = new URI(location);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("The location of a schema reference is not a URI reference (encode its spaces and '%'): "
                    + location, e);
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null)
            throw new IllegalArgumentException("The location of a schema reference must have no query and no fragment: " + location);
        if (!UNRESERVED.matcher(baseName).matches())
            throw new IllegalArgumentException("The base name of a schema reference must be made of A-Z a-z 0-9 - . _ ~ only: '" + baseName + "'");
        final int dot = baseName.indexOf('.');
        final String stem = (dot < 0 ? baseName : baseName.substring(0, dot)).toUpperCase(Locale.ROOT);
        if (DEVICE_NAMES.contains(stem))
            throw new IllegalArgumentException("The base name of a schema reference must not be a device name Windows reserves: " + baseName);
        return new SchemaReference(location, baseName);
    }

    /**
     * The location the schema files are published at.
     *
     * @return the location, as given
     */
    public @NotNull String location() {
        return location;
    }

    /**
     * The start of the file names.
     *
     * @return the base name
     */
    public @NotNull String baseName() {
        return baseName;
    }

    /**
     * Returns whether the location is an absolute URI (it has a scheme).
     *
     * @return true for an absolute location, false for a relative path
     */
    public boolean isAbsolute() {
        return SCHEME.matcher(location).matches();
    }

    /**
     * The name of the schema file of a version.
     *
     * @param version the version of the model, null for a model with no version
     * @return {@code <baseName>-v<version>.schema.json}, or {@code <baseName>.schema.json} when
     *         {@code version} is null
     */
    public @NotNull String fileName(@Nullable MigrationVersion version) {
        return version == null ? baseName + ".schema.json" : baseName + "-v" + version.getVersion() + ".schema.json";
    }

    /**
     * The reference a configuration file carries for a version.
     *
     * @param version the version of the model, null for a model with no version
     * @return the location and the file name joined by exactly one {@code /}
     */
    public @NotNull String resolve(@Nullable MigrationVersion version) {
        return (location.endsWith("/") ? location : location + "/") + fileName(version);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof SchemaReference reference && location.equals(reference.location) && baseName.equals(reference.baseName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(location, baseName);
    }

    @Override
    public String toString() {
        return "SchemaReference[location=" + location + ", baseName=" + baseName + "]";
    }
}
