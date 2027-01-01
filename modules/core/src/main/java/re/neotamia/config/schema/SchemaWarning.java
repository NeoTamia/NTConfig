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
        /** A type variable or a wildcard left unresolved. */
        UNRESOLVED_TYPE,
        /** {@code Object}, an interface or an abstract class: the concrete class is not known. */
        ABSTRACT_TYPE,
        /** A map whose keys are not texts. */
        NON_TEXT_MAP_KEY,
        /** A type converted by an adapter whose written form is not known. */
        ADAPTER_FORM_UNKNOWN,
        /** A {@code Saveable} root, described from its rendered default. */
        INFERRED_FROM_SAVEABLE,
        /**
         * The {@code uri} format refuses the default of a {@code URL} field (or of one of its elements): the
         * fork cannot load it back, so a file saved from the defaults is refused at load. The field keeps
         * the format; its {@code default} is left out, as NTSchema refuses a default its shape refuses
         * (research R25).
         */
        ADDRESS_DEFAULT_REFUSED
    }
}
