package re.neotamia.config;

import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Severity;

/**
 * The NTSchema categories NTConfig adds to the validation report of a configuration file. Their codes and
 * default severities are stable; every other anomaly of a report has a category of NTSchema.
 */
public final class NTConfigCategories {
    /**
     * A number read for a floating-point field that the conversion does not keep exactly
     * ({@code ntconfig:precision-loss}): a warning by default, an error in strict mode, and an error in every
     * mode when the field cannot hold the number at all.
     */
    public static final Category PRECISION_LOSS = Category.of("ntconfig:precision-loss", Severity.WARNING);

    /** A failed {@code @SerdeAssert} that the schema does not express ({@code ntconfig:assertion}), an error. */
    public static final Category ASSERTION = Category.of("ntconfig:assertion", Severity.ERROR);

    /** The type adapter of a field refuses the value of the file ({@code ntconfig:adapter}), an error. */
    public static final Category ADAPTER = Category.of("ntconfig:adapter", Severity.ERROR);

    /**
     * night-config cannot convert a value the rest of the report accepted, or the model declares a type
     * night-config cannot read from the value of the file ({@code ntconfig:deserialization}), an error.
     */
    public static final Category DESERIALIZATION = Category.of("ntconfig:deserialization", Severity.ERROR);

    /**
     * A key of the model that the file lacks, filled with its default value ({@code ntconfig:default-filled}):
     * a warning, in strict mode too, since the file is valid and only incomplete.
     */
    public static final Category DEFAULT_FILLED = Category.of("ntconfig:default-filled", Severity.WARNING);

    private NTConfigCategories() {}
}
