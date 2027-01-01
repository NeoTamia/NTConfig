package re.neotamia.config.toml;

import org.jetbrains.annotations.NotNull;
import re.neotamia.config.NTConfig;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.nightconfig.toml.TomlFormat;

/**
 * Helper methods to register the TOML format for {@link NTConfig}.
 */
public final class TomlModule {
    /**
     * Default extensions for TOML configs.
     */
    public static final String[] DEFAULT_EXTENSIONS = new String[]{"toml"};

    /** How TOML files carry a schema reference: the root key {@code $schema}, written first. */
    private static final SchemaReferenceStyle SCHEMA_REFERENCE_STYLE = SchemaReferenceStyle.rootKey("$schema");

    /**
     * Utility class.
     */
    private TomlModule() {
    }

    /**
     * Registers the default TOML format with the default extensions.
     *
     * @param config the NTConfig instance to register on
     */
    public static void register(@NotNull NTConfig config) {
        register(config, TomlFormat.instance(), DEFAULT_EXTENSIONS.clone());
    }

    /**
     * Registers a custom TOML format and extensions. A schema reference is written as the root key
     * {@code "$schema"}, the first key of the file, which Taplo reads (research R17 of spec 001).
     *
     * @param config     the NTConfig instance to register on
     * @param format     the TOML format to use
     * @param extensions the file extensions to bind
     */
    public static void register(@NotNull NTConfig config, @NotNull TomlFormat format, @NotNull String... extensions) {
        config.registerFormat(format, SCHEMA_REFERENCE_STYLE, extensions);
    }
}
