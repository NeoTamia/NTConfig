package re.neotamia.config.json;

import org.jetbrains.annotations.NotNull;
import re.neotamia.config.NTConfig;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.nightconfig.json.JsonFormat;

/**
 * Helper methods to register the JSON format for {@link NTConfig}.
 */
public final class JsonModule {
    /**
     * Default extensions for JSON configs.
     */
    public static final String[] DEFAULT_EXTENSIONS = {"json"};

    /** How JSON files carry a schema reference: the root key {@code $schema}, written first. */
    private static final SchemaReferenceStyle SCHEMA_REFERENCE_STYLE = SchemaReferenceStyle.rootKey("$schema");

    /**
     * The format {@link #register(NTConfig)} registers: the fancy JSON writer, with a parser that reads an
     * empty file (zero bytes) as a file with every key absent, which a load then fills with the defaults.
     * Kept in one field: {@code JsonFormat.emptyTolerantInstance()} returns a new object on each call, and a
     * second instance would be a second format of the registry.
     */
    private static final JsonFormat<?> DEFAULT_FORMAT = JsonFormat.emptyTolerantInstance();

    /**
     * Utility class.
     */
    private JsonModule() {}

    /**
     * Registers the default JSON format with the default extensions: the fancy JSON writer, with a parser
     * that reads an empty file as a file with every key absent (a file of whitespace only is still a parse
     * error). {@code register(config, JsonFormat.fancyInstance())} keeps the parse error of an empty file.
     *
     * @param config the NTConfig instance to register on
     */
    public static void register(@NotNull NTConfig config) {
        register(config, DEFAULT_FORMAT, DEFAULT_EXTENSIONS.clone());
    }

    /**
     * Registers a custom JSON format and extensions. A schema reference is written as the root key
     * {@code $schema}, the first key of the file.
     *
     * @param config     the NTConfig instance to register on
     * @param format     the JSON format to use
     * @param extensions the file extensions to bind
     */
    public static void register(@NotNull NTConfig config, @NotNull JsonFormat<?> format, @NotNull String... extensions) {
        config.registerFormat(format, SCHEMA_REFERENCE_STYLE, extensions);
    }
}
