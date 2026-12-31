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
 * simple name is {@code Nullable} (JSpecify, Jakarta, {@code javax.annotation}...).
 * <p>
 * Kotlin: a nullable type is invisible at runtime. The {@code org.jetbrains.annotations.Nullable} the
 * compiler emits has class retention, and the compiler does not emit type-use annotations on fields
 * unless {@code -Xemit-jvm-type-annotations} is set, so JSpecify's {@code @Nullable} (type-use only) is
 * not seen on a Kotlin model either. A Kotlin field accepts {@code null} through a null default, a
 * runtime annotation targeting the field ({@code @field:Nullable}), or that compiler flag.
 */
final class SchemaNullability {
    private static final String NULLABLE = "Nullable";

    private SchemaNullability() {}

    /**
     * Returns whether {@code field} accepts a missing value.
     *
     * @param field           the model field
     * @param renderedDefault the default value of the field as rendered, {@code null} or
     *                        {@link NullObject} for a null default. For an occurrence with no rendered
     *                        value (a field skipped on a condition, a key inside a recursive definition or
     *                        an item section), the caller passes the value of the field in the instance
     *                        the defaults come from (the fresh instance), never {@code null} for "no value"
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
