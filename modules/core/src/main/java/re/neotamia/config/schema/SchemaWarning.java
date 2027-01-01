package re.neotamia.config.schema;

import org.jetbrains.annotations.NotNull;
import re.neotamia.schema.validate.Path;

import java.util.Objects;

/**
 * A key the generation described permissively (research R11): the generated schema accepts more there
 * than the model does.
 *
 * @param path     the JSONPath of the key ({@code $.resource}, {@code $.servers} for the items of a list)
 * @param javaType the declared type, as {@code Type.getTypeName()}
 * @param reason   why the key is permissive
 * @param message  one English sentence with the path and the type; not contractual
 */
public record SchemaWarning(@NotNull Path path, @NotNull String javaType, @NotNull Reason reason, @NotNull String message) {
    /**
     * Checks the components.
     *
     * @param path     the JSONPath of the key
     * @param javaType the declared type
     * @param reason   why the key is permissive
     * @param message  the message
     */
    public SchemaWarning {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(javaType, "javaType");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(message, "message");
    }

    /**
     * Why a key is described permissively. New reasons may be added: a {@code switch} over this enum
     * needs a {@code default} branch.
     */
    public enum Reason {
        /** A type variable or a wildcard left unresolved, or the items or values of a raw container. */
        UNRESOLVED_TYPE,
        /** {@code Object}, an interface or an abstract class: the concrete class is not known. */
        ABSTRACT_TYPE,
        /** A map whose keys are not texts. */
        NON_TEXT_MAP_KEY,
        /**
         * A type converted by an adapter whose written form is not known: no rendered value to read it from
         * (a null or skipped default, an empty collection).
         */
        ADAPTER_FORM_UNKNOWN,
        /** A {@code Saveable} root, described from its rendered default. */
        INFERRED_FROM_SAVEABLE,
        /**
         * A written default its own shape refuses, left out (NTSchema refuses such a default): a {@code URL}
         * the {@code uri} format refuses (the fork cannot load it back, so a file saved from the defaults is
         * refused at load; research R25), a date beyond four-digit years, duplicate items in a set, a null
         * item of an element type declared non-null; or a fresh instance that cannot be rendered, whose keys
         * then get no default. The shape is kept.
         */
        DEFAULT_REFUSED,
        /**
         * The default instance holds, in a key of a concrete model class, an instance of a subclass, whose
         * keys the declared class does not know: described as any value.
         */
        RUNTIME_SUBTYPE,
        /** A type no row of the mapping knows (a concrete class of the JDK or of Kotlin that is not a model class). */
        UNMAPPED_TYPE
    }
}
