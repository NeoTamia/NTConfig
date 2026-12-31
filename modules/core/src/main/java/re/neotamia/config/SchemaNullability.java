package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;

/**
 * Decides which fields accept the absence of a value (research R8). This is the single place of the
 * rule: the generated schema marks these fields {@code nullable}, and spec C reuses this class so that it
 * reports {@code missing-value} for exactly the fields the schema refuses {@code null} for.
 * <p>
 * A primitive field never accepts {@code null}. A field of a reference type accepts it when its default
 * value is {@code null}, or when the field or its type use carries a runtime-retained annotation whose
 * simple name is {@code Nullable} (JSpecify, Jakarta, {@code javax.annotation}...). The
 * {@code org.jetbrains.annotations.Nullable} of the Kotlin compiler has class retention, so it is not
 * seen: a Kotlin nullable type needs a null default or a runtime {@code @Nullable}.
 */
final class SchemaNullability {
    private static final String NULLABLE = "Nullable";

    private SchemaNullability() {}

    /**
     * Returns whether {@code field} accepts a missing value.
     *
     * @param field           the model field
     * @param renderedDefault the default value of the field as rendered, {@code null} or
     *                        {@link NullObject} for a null default
     * @return true if the field accepts {@code null}
     */
    static boolean acceptsNull(@NotNull Field field, @Nullable Object renderedDefault) {
        if (field.getType().isPrimitive()) return false;
        if (renderedDefault == null || renderedDefault instanceof NullObject) return true;
        return hasNullable(field.getAnnotations()) || hasNullable(field.getAnnotatedType().getAnnotations());
    }

    private static boolean hasNullable(@NotNull Annotation[] annotations) {
        for (final Annotation annotation : annotations)
            if (NULLABLE.equals(annotation.annotationType().getSimpleName())) return true;
        return false;
    }
}
