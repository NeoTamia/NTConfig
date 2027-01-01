package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;

/**
 * Decides which fields accept the absence of a value (research R8). This is the single place of the
 * rule: the generated schema marks these fields {@code nullable}, and spec C reuses this class so that it
 * reports {@code missing-value} for exactly the fields the schema refuses {@code null} for.
 * <p>
 * A field whose read handles a null accepts it, a primitive included (research R28 of spec 002): a
 * read-phase {@code @SerdeDefault} for {@code IS_NULL} gives its value instead, a
 * {@code @SerdeSkipDeserializingIf(IS_NULL)} keeps the current value, so an explicit null loads.
 * <p>
 * Otherwise a primitive field never accepts {@code null}. A field of a reference type accepts it when its default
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
        if (readHandlesNull(field)) return true;
        if (field.getType().isPrimitive()) return false;
        if (renderedDefault == null || renderedDefault instanceof NullObject) return true;
        return hasNullable(field.getAnnotations()) || hasNullable(field.getAnnotatedType().getAnnotations());
    }

    /**
     * Whether night-config replaces or skips an explicit null of the field on read: a read-phase
     * {@code @SerdeDefault} whose conditions hold {@code IS_NULL}, or a {@code @SerdeSkipDeserializingIf}
     * whose conditions hold {@code IS_NULL}, standalone or inside {@code @SerdeConfig}.
     *
     * @param field the model field
     * @return true when an explicit null of the file is handled by the read
     */
    static boolean readHandlesNull(@NotNull Field field) {
        final java.util.List<SerdeDefault> defaults = new java.util.ArrayList<>(java.util.List.of(field.getAnnotationsByType(SerdeDefault.class)));
        final java.util.List<SerdeSkipDeserializingIf> skips = new java.util.ArrayList<>();
        final SerdeSkipDeserializingIf skip = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (skip != null) skips.add(skip);
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            defaults.addAll(java.util.List.of(config.defaults()));
            skips.addAll(java.util.List.of(config.skipDeserializingIf()));
        }
        for (final SerdeDefault each : defaults) {
            if (each.phase() == SerdePhase.SERIALIZING) continue;
            for (final SerdeDefault.WhenValue when : each.whenValue()) if (when == SerdeDefault.WhenValue.IS_NULL) return true;
        }
        for (final SerdeSkipDeserializingIf each : skips)
            for (final SerdeSkipDeserializingIf.SkipDeIf condition : each.value()) if (condition == SerdeSkipDeserializingIf.SkipDeIf.IS_NULL) return true;
        return false;
    }

    private static boolean hasNullable(@NotNull Annotation[] annotations) {
        for (final Annotation annotation : annotations)
            if (NULLABLE.equals(annotation.annotationType().getSimpleName())) return true;
        return false;
    }
}
