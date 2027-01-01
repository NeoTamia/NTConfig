package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tells which fields night-config may replace or ignore on read (research R28 of spec 002): the value the
 * file gives there is not necessarily the value the field receives, so the validation never refuses it and
 * leaves the verdict to night-config's own read (the backstop reports what it refuses).
 */
final class ReadOverrides {
    private ReadOverrides() {}

    /**
     * Whether night-config may replace or ignore the value the file gives for a field: a read skip
     * ({@code @SerdeSkipDeserializingIf}) of any condition but {@code IS_MISSING} alone, a conditional
     * {@code @SerdeSkip} (it applies on read too), or a read-phase {@code @SerdeDefault} of any condition but
     * {@code IS_MISSING} alone; standalone or inside {@code @SerdeConfig}.
     *
     * @param field the model field
     * @return true when the value of the file may not be the value of the field
     */
    static boolean mayReplace(@NotNull Field field) {
        return !conditions(field).isEmpty();
    }

    /**
     * Whether night-config may replace or ignore this present value of a field on read: a condition
     * {@code ALWAYS} or {@code CUSTOM} may apply to any value, {@code IS_NULL} to a null, {@code IS_EMPTY} to an
     * empty text, list or section. The fill does not fill inside such a value (a provider of an empty section
     * must still see it empty), and fills a value night-config keeps as usual.
     *
     * @param field the model field
     * @param value the value the file gives, {@code NullObject} for a null
     * @return true when night-config may replace or ignore the value
     */
    static boolean mayReplaceValue(@NotNull Field field, @Nullable Object value) {
        for (final String condition : conditions(field)) {
            switch (condition) {
                case "ALWAYS", "CUSTOM" -> {
                    return true;
                }
                case "IS_NULL" -> {
                    if (value == null || value instanceof NullObject) return true;
                }
                case "IS_EMPTY" -> {
                    if (isEmpty(value)) return true;
                }
                default -> {
                    // another condition never replaces a present value
                }
            }
        }
        return false;
    }

    private static boolean isEmpty(@Nullable Object value) {
        return value instanceof CharSequence text && text.isEmpty() || value instanceof Collection<?> items && items.isEmpty()
                || value instanceof UnmodifiableConfig section && section.isEmpty();
    }

    /**
     * Whether night-config never reads the value of a field: a read skip {@code ALWAYS}, standalone or inside
     * {@code @SerdeConfig}.
     *
     * @param field the model field
     * @return true when the field is skipped on every read
     */
    static boolean alwaysSkippedOnRead(@NotNull Field field) {
        final List<SerdeSkipDeserializingIf> readSkips = new ArrayList<>();
        final SerdeSkipDeserializingIf readSkip = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (readSkip != null) readSkips.add(readSkip);
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) readSkips.addAll(List.of(config.skipDeserializingIf()));
        for (final SerdeSkipDeserializingIf each : readSkips)
            for (final SerdeSkipDeserializingIf.SkipDeIf condition : each.value())
                if (condition == SerdeSkipDeserializingIf.SkipDeIf.ALWAYS) return true;
        return false;
    }

    /** The names of the conditions under which night-config may replace or ignore a read value. */
    private static @NotNull Set<String> conditions(@NotNull Field field) {
        final Set<String> conditions = new LinkedHashSet<>();
        final List<SerdeSkipDeserializingIf> readSkips = new ArrayList<>();
        final List<SerdeSkip> skips = new ArrayList<>();
        final List<SerdeDefault> defaults = new ArrayList<>(List.of(field.getAnnotationsByType(SerdeDefault.class)));
        final SerdeSkipDeserializingIf readSkip = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (readSkip != null) readSkips.add(readSkip);
        final SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null) skips.add(skip);
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            readSkips.addAll(List.of(config.skipDeserializingIf()));
            skips.addAll(List.of(config.skip()));
            defaults.addAll(List.of(config.defaults()));
        }
        for (final SerdeSkipDeserializingIf each : readSkips)
            for (final SerdeSkipDeserializingIf.SkipDeIf condition : each.value())
                if (condition != SerdeSkipDeserializingIf.SkipDeIf.IS_MISSING) conditions.add(condition.name());
        for (final SerdeSkip each : skips)
            for (final SerdeSkip.SkipIf condition : each.value()) if (condition != SerdeSkip.SkipIf.ALWAYS) conditions.add(condition.name());
        for (final SerdeDefault each : defaults) {
            if (each.phase() == SerdePhase.SERIALIZING) continue;
            for (final SerdeDefault.WhenValue when : each.whenValue()) if (when != SerdeDefault.WhenValue.IS_MISSING) conditions.add(when.name());
        }
        return conditions;
    }
}
