package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.schema.validate.ValidationReport;

import java.nio.file.Path;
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
}
