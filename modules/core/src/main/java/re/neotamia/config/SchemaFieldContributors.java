package re.neotamia.config;

import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * The ordered field contributors that narrow the {@link NumericBounds} of a numeric key (research R7,
 * FR-011). Each one receives the bounds the previous one produced and returns them, intersected with its
 * own; the generator writes the final value to the builder once. Spec B ships one contributor, the
 * capacity of the Java type; spec C adds the declared constraints after it.
 */
final class SchemaFieldContributors {
    /** A step of the chain. */
    @FunctionalInterface
    interface Contributor {
        /**
         * Narrows the bounds of a key.
         *
         * @param field   the model field the key comes from
         * @param type    the numeric type described: the type of the field, or of its items
         * @param current the bounds produced by the previous contributors
         * @return the narrowed bounds, never wider than {@code current}
         */
        @NotNull NumericBounds contribute(@NotNull Field field, @NotNull Type type, @NotNull NumericBounds current);
    }

    /**
     * The largest float as its decimal text ({@code 3.4028235E+38}), the form {@link SchemaJsonValues} and
     * NTSchema give a {@code Float}: the exact binary expansion is smaller, which would put
     * {@code Float.MAX_VALUE} itself out of range.
     */
    private static final BigDecimal FLOAT_MAX = new BigDecimal(Float.toString(Float.MAX_VALUE));

    private static final Map<Class<?>, NumericBounds> CAPACITIES = Map.ofEntries(
            capacity(byte.class, Byte.MIN_VALUE, Byte.MAX_VALUE),
            capacity(Byte.class, Byte.MIN_VALUE, Byte.MAX_VALUE),
            capacity(short.class, Short.MIN_VALUE, Short.MAX_VALUE),
            capacity(Short.class, Short.MIN_VALUE, Short.MAX_VALUE),
            capacity(int.class, Integer.MIN_VALUE, Integer.MAX_VALUE),
            capacity(Integer.class, Integer.MIN_VALUE, Integer.MAX_VALUE),
            capacity(long.class, Long.MIN_VALUE, Long.MAX_VALUE),
            capacity(Long.class, Long.MIN_VALUE, Long.MAX_VALUE),
            Map.entry(float.class, NumericBounds.of(FLOAT_MAX.negate(), FLOAT_MAX)),
            Map.entry(Float.class, NumericBounds.of(FLOAT_MAX.negate(), FLOAT_MAX)));

    /** The capacity of the Java type: {@code double}, {@code BigInteger} and {@code BigDecimal} are unbounded. */
    static final Contributor CAPACITY = (field, type, current) -> {
        final NumericBounds capacity = type instanceof Class<?> cls ? CAPACITIES.get(cls) : null;
        return capacity == null ? current : current.intersect(capacity, describe(field));
    };

    /** The contributors of spec B, in order. */
    static final List<Contributor> DEFAULT = List.of(CAPACITY);

    private SchemaFieldContributors() {}

    private static Map.Entry<Class<?>, NumericBounds> capacity(@NotNull Class<?> type, long min, long max) {
        return Map.entry(type, NumericBounds.of(BigDecimal.valueOf(min), BigDecimal.valueOf(max)));
    }

    /**
     * Runs the default contributors.
     *
     * @param field the model field
     * @param type  the numeric type described
     * @return the final bounds
     */
    static @NotNull NumericBounds bounds(@NotNull Field field, @NotNull Type type) {
        return bounds(DEFAULT, field, type);
    }

    /**
     * Runs {@code contributors} in order, from unbounded.
     *
     * @param contributors the chain
     * @param field        the model field
     * @param type         the numeric type described
     * @return the final bounds
     * @throws IllegalStateException when a contributor makes the bounds empty
     */
    static @NotNull NumericBounds bounds(@NotNull List<Contributor> contributors, @NotNull Field field, @NotNull Type type) {
        NumericBounds bounds = NumericBounds.unbounded();
        for (final Contributor contributor : contributors) bounds = contributor.contribute(field, type, bounds);
        return bounds;
    }

    /**
     * Names a field in an error: its declaring class and its name.
     *
     * @param field the field
     * @return the description
     */
    static @NotNull String describe(@NotNull Field field) {
        return "the field " + field.getDeclaringClass().getName() + "." + field.getName();
    }
}
