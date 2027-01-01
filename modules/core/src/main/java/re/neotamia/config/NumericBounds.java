package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.IntegerSchema;
import re.neotamia.schema.NumberSchema;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

/**
 * The inclusive bounds of a numeric key (research R7), the value the field contributors narrow one after
 * the other, before the generator writes it to the builder once. An absent side is unbounded.
 */
final class NumericBounds {
    private static final NumericBounds UNBOUNDED = new NumericBounds(null, null);

    private final @Nullable BigDecimal minimum;
    private final @Nullable BigDecimal maximum;

    private NumericBounds(@Nullable BigDecimal minimum, @Nullable BigDecimal maximum) {
        this.minimum = minimum;
        this.maximum = maximum;
    }

    /**
     * Returns bounds with no side.
     *
     * @return the unbounded value
     */
    static @NotNull NumericBounds unbounded() {
        return UNBOUNDED;
    }

    /**
     * Returns the bounds {@code [minimum, maximum]}.
     *
     * @param minimum the inclusive minimum, null for unbounded below
     * @param maximum the inclusive maximum, null for unbounded above
     * @return the bounds
     */
    static @NotNull NumericBounds of(@Nullable BigDecimal minimum, @Nullable BigDecimal maximum) {
        return minimum == null && maximum == null ? UNBOUNDED : new NumericBounds(minimum, maximum);
    }

    /**
     * The inclusive minimum.
     *
     * @return the minimum, empty when unbounded below
     */
    @NotNull Optional<BigDecimal> minimum() {
        return Optional.ofNullable(minimum);
    }

    /**
     * The inclusive maximum.
     *
     * @return the maximum, empty when unbounded above
     */
    @NotNull Optional<BigDecimal> maximum() {
        return Optional.ofNullable(maximum);
    }

    /**
     * Keeps the larger minimum and the smaller maximum.
     *
     * @param other the bounds to intersect with
     * @param owner the key or field these bounds describe, named in the error
     * @return the intersection
     * @throws IllegalStateException when the intersection is empty
     */
    @NotNull NumericBounds intersect(@NotNull NumericBounds other, @NotNull String owner) {
        final BigDecimal min = minimum == null ? other.minimum : other.minimum == null ? minimum : minimum.max(other.minimum);
        final BigDecimal max = maximum == null ? other.maximum : other.maximum == null ? maximum : maximum.min(other.maximum);
        if (min != null && max != null && min.compareTo(max) > 0)
            throw new IllegalStateException("The numeric bounds of " + owner + " are empty: [" + min.toPlainString() + ", "
                    + max.toPlainString() + "]");
        return of(min, max);
    }

    /**
     * Writes the bounded sides to an integer builder, rounded inwards to integers.
     *
     * @param builder the builder of the key
     * @param owner   the key or field these bounds describe, named in the error
     * @throws IllegalStateException when no integer lies inside the bounds
     */
    void applyTo(@NotNull IntegerSchema.Builder builder, @NotNull String owner) {
        final BigInteger min = minimum == null ? null : minimum.setScale(0, RoundingMode.CEILING).toBigIntegerExact();
        final BigInteger max = maximum == null ? null : maximum.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
        if (min != null && max != null && min.compareTo(max) > 0)
            throw new IllegalStateException("The numeric bounds of " + owner + " hold no integer: " + this);
        if (min != null) builder.minimum(min);
        if (max != null) builder.maximum(max);
    }

    /**
     * Writes the bounded sides to a number builder.
     *
     * @param builder the builder of the key
     */
    void applyTo(@NotNull NumberSchema.Builder builder) {
        if (minimum != null) builder.minimum(minimum);
        if (maximum != null) builder.maximum(maximum);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof NumericBounds bounds && sameValue(minimum, bounds.minimum) && sameValue(maximum, bounds.maximum);
    }

    private static boolean sameValue(@Nullable BigDecimal left, @Nullable BigDecimal right) {
        return left == null ? right == null : right != null && left.compareTo(right) == 0;
    }

    @Override
    public int hashCode() {
        // By numeric value, as equals: 1.0 and 1 are the same bound.
        return Objects.hash(minimum == null ? null : minimum.stripTrailingZeros(), maximum == null ? null : maximum.stripTrailingZeros());
    }

    @Override
    public String toString() {
        return "[" + (minimum == null ? "-inf" : minimum.toPlainString()) + ", " + (maximum == null ? "+inf" : maximum.toPlainString()) + "]";
    }
}
