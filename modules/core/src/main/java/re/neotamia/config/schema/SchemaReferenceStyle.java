package re.neotamia.config.schema;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * How a format carries a schema reference in its files. Immutable, value equality. The format modules
 * register it with their format (research R14).
 */
public sealed interface SchemaReferenceStyle {
    /**
     * The reference is the first header comment line, {@code <prefix><reference>}.
     *
     * @param prefix the text before the reference, non-blank, on one line; YAML uses
     *               {@code "yaml-language-server: $schema="}
     * @return the style
     * @throws IllegalArgumentException when the prefix is blank or holds a line break
     */
    static @NotNull SchemaReferenceStyle headerLine(@NotNull String prefix) {
        return new HeaderLine(prefix);
    }

    /**
     * The reference is the first root key of the file.
     *
     * @param key the key, non-blank; JSON and TOML use {@code "$schema"}
     * @return the style
     * @throws IllegalArgumentException when the key is blank
     */
    static @NotNull SchemaReferenceStyle rootKey(@NotNull String key) {
        return new RootKey(key);
    }

    /**
     * No reference is written.
     *
     * @return the style
     */
    static @NotNull SchemaReferenceStyle none() {
        return new None();
    }

    /**
     * A header comment line.
     *
     * @param prefix the text before the reference, non-blank
     */
    record HeaderLine(@NotNull String prefix) implements SchemaReferenceStyle {
        /**
         * Checks the prefix.
         *
         * @param prefix the text before the reference, non-blank
         */
        public HeaderLine {
            if (Objects.requireNonNull(prefix, "prefix").isBlank()) throw new IllegalArgumentException("The prefix of a header line must not be blank.");
            if (prefix.indexOf('\n') >= 0 || prefix.indexOf('\r') >= 0)
                throw new IllegalArgumentException("The prefix of a header line must hold no line break.");
        }
    }

    /**
     * A root key.
     *
     * @param key the key, non-blank
     */
    record RootKey(@NotNull String key) implements SchemaReferenceStyle {
        /**
         * Checks the key.
         *
         * @param key the key, non-blank
         */
        public RootKey {
            if (Objects.requireNonNull(key, "key").isBlank()) throw new IllegalArgumentException("The root key of a schema reference must not be blank.");
        }
    }

    /** No reference. */
    record None() implements SchemaReferenceStyle {}
}
