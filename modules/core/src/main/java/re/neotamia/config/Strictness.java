package re.neotamia.config;

/**
 * The strict mode of one call, for the save and load overloads of {@link NTConfig} that take one.
 * <p>
 * In strict mode, what is otherwise a warning makes the call fail with an {@link NTConfigException}
 * and nothing is written: unknown keys, on a save as on a load, and an existing file that cannot be
 * parsed and that a save would overwrite. On a load and on {@code validate}, the implicit conversions are
 * errors too (spec 002): a whole decimal for an integer ({@code decimal-for-integer}) and a number a
 * floating-point field does not hold exactly ({@code ntconfig:precision-loss}), and a duplicate item of a
 * set, which a load drops ({@code duplicate}), reported in an
 * {@link NTConfigValidationException}. A key of the model that the file lacks stays a warning
 * ({@code ntconfig:default-filled}): it is filled with its default value in every mode.
 * <p>
 * A load cannot check the unknown keys of a root {@link re.neotamia.config.saveable.Saveable} or
 * {@link re.neotamia.config.saveable.SaveableCommented} model, since that would run its
 * {@code save}: a strict load of such a model succeeds whatever keys the file holds, and only the
 * next save refuses them.
 * <p>
 * A strictness is never null: the overloads throw a {@link NullPointerException} for a null one; use
 * {@link #DEFAULT} to follow the setting of the instance.
 *
 * @see NTConfig#setStrictMode(boolean)
 */
public enum Strictness {
    /**
     * Uses the strict mode of the {@link NTConfig} instance, see
     * {@link NTConfig#setStrictMode(boolean)}. The overloads without a strictness use it.
     */
    DEFAULT,
    /**
     * Strict mode for this call, whatever the instance says: unknown keys, unreadable files and implicit
     * conversions fail.
     */
    STRICT,
    /**
     * No strict mode for this call, whatever the instance says: unknown keys, unreadable files and
     * implicit conversions are reported as warnings.
     */
    LENIENT
}
