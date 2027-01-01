package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.ValidationReport;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The validation of a read tree before it is deserialized (research R2 of spec 002): the validation model
 * of the class and the format, the tree as a JSON value, the validator of the mode, one report.
 */
final class ConfigValidation {
    private final NTConfig ntConfig;

    /**
     * @param ntConfig the instance whose models, formats and adapters the validation uses
     */
    ConfigValidation(@NotNull NTConfig ntConfig) {
        this.ntConfig = Objects.requireNonNull(ntConfig, "ntConfig");
    }

    /**
     * Validates a read tree against the model.
     *
     * @param tree     the read tree, after the migrations if any
     * @param model    the model class, not a {@code Saveable} root
     * @param format   the format of the file
     * @param instance the instance of the call, for a class without a public no-argument constructor
     * @param strict   whether the call runs in strict mode
     * @return the report
     */
    @NotNull ValidationReport report(@NotNull UnmodifiableConfig tree, @NotNull Class<?> model, @NotNull ConfigFormat<?> format,
                                     @Nullable Object instance, boolean strict) {
        final ValidationModels.Model validationModel = ntConfig.validationModels().get(model, format, instance);
        return validationModel.validator(strict).validate(ReadTreeValues.toJson(tree));
    }

    /**
     * Validates a read tree and refuses it when the report holds an error.
     *
     * @param file     the file the tree was read from
     * @param tree     the read tree
     * @param model    the model class, not a {@code Saveable} root
     * @param format   the format of the file
     * @param instance the instance of the call, for a class without a public no-argument constructor
     * @param strict   whether the call runs in strict mode
     * @return the report, which holds no error
     * @throws NTConfigValidationException when the report holds an error
     */
    @NotNull ValidationReport check(@NotNull Path file, @NotNull UnmodifiableConfig tree, @NotNull Class<?> model,
                                    @NotNull ConfigFormat<?> format, @Nullable Object instance, boolean strict) {
        final ValidationReport report = report(tree, model, format, instance, strict);
        if (!report.isSuccess()) throw new NTConfigValidationException(file, report, NTConfigValidationException.Operation.LOAD);
        return report;
    }

    /**
     * The warning of a successful load (research R11 of spec 002): one {@code VALIDATION} warning holding
     * every warning of the report, with the paths of its unknown keys; none when the report holds no
     * warning.
     *
     * @param file   the loaded file
     * @param report the report of the load, which holds no error
     * @return the warning, or null when there is nothing to report
     */
    static @Nullable NTConfigWarning warningOf(@NotNull Path file, @NotNull ValidationReport report) {
        final List<Anomaly> warnings = report.warnings();
        if (warnings.isEmpty()) return null;
        final List<String> unknownKeys = new ArrayList<>();
        for (final Anomaly anomaly : warnings)
            if (anomaly.category().equals(Category.UNKNOWN_KEY)) unknownKeys.add(anomaly.path().toString());
        final ValidationReport held = ValidationReport.of(warnings);
        return new NTConfigWarning(file, NTConfigWarning.Kind.VALIDATION, unknownKeys, null, false,
                file + " was loaded with " + warnings.size() + " warning(s); the file was left unchanged" + (unknownKeys.isEmpty() ? ""
                        : ", and the next save will remove its unknown key(s), after a backup of the file") + ":\n" + held.format(), null, held);
    }
}
