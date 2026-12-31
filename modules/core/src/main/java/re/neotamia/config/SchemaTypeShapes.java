package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.Schemas;

import java.lang.reflect.Type;

/**
 * Maps a declared Java type to the builder of its NTSchema shape (data-model "Type mapping"). A type no
 * row maps is described permissively, with {@code any()}.
 */
final class SchemaTypeShapes {
    private SchemaTypeShapes() {}

    /**
     * Returns the builder of the shape of a declared type.
     *
     * @param type the declared type, its type variables resolved through the owner
     * @return a new builder
     */
    static @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Type type) {
        return Schemas.any();
    }
}
