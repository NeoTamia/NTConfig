package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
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
 * of the class and the format, the absent keys filled in a copy of the tree, the copy as a JSON value, the
 * validator of the mode, one report.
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
     * The filled tree of a call and its report.
     *
     * @param tree       the filled copy of the read tree, the one to deserialize
     * @param report     the report of the filled tree
     * @param model      the model class
     * @param validation the validation model of the class and the format
     * @param filled     the keys the fill gave a value, for the hints of a later anomaly
     */
    record Outcome(@NotNull Config tree, @NotNull ValidationReport report, @NotNull Class<?> model, @NotNull ValidationModels.Model validation,
                   @NotNull List<ReportMessages.FilledKey> filled) {}

    /**
     * Fills the absent keys of a read tree and validates the filled copy against the model (research R2 and
     * R27 of spec 002).
     *
     * @param tree      the read tree, after the migrations if any; not modified
     * @param model     the model class, not a {@code Saveable} root
     * @param format    the format of the file
     * @param source    where the values of the absent keys come from
     * @param instance  the instance of the call, for a class without a public no-argument constructor
     * @param strict    whether the call runs in strict mode
     * @param migrating whether the call is a migrating one (the version key then comes from the source)
     * @return the filled tree and its report
     */
    @NotNull Outcome validate(@NotNull UnmodifiableConfig tree, @NotNull Class<?> model, @NotNull ConfigFormat<?> format,
                              @NotNull DefaultFiller.Source source, @Nullable Object instance, boolean strict, boolean migrating) {
        final ValidationModels.Model validationModel = ntConfig.validationModels().get(model, format, instance);
        final DefaultFiller.Result fill = new DefaultFiller(validationModel.plan().walker(), ntConfig.getSerdeContext(format),
                ntConfig.getNamingStrategy(format)).fill(model, tree, source, migrating);
        final Object json = ReadTreeValues.toJson(fill.tree());
        final ValidationReport base = validationModel.validator(strict).validate(json);
        final ValueChecks.Result checks = ValueChecks.check(model, validationModel, fill.tree(), json, base, strict, ntConfig.getSerdeContext(format));
        // In order: the schema, the checks of NTConfig, then the keys the fill gave a value.
        final List<Anomaly> anomalies = new ArrayList<>(checks.report().anomalies());
        anomalies.addAll(checks.anomalies());
        anomalies.addAll(fill.anomalies());
        return new Outcome(fill.tree(), ReportMessages.withSources(ValidationReport.of(anomalies), fill.filled()), model, validationModel,
                fill.filled());
    }

    /**
     * Fills and validates a read tree, and refuses it when the report holds an error.
     *
     * @param file      the file the tree was read from
     * @param tree      the read tree; not modified
     * @param model     the model class, not a {@code Saveable} root
     * @param format    the format of the file
     * @param source    where the values of the absent keys come from
     * @param instance  the instance of the call, for a class without a public no-argument constructor
     * @param strict    whether the call runs in strict mode
     * @param migrating whether the call is a migrating one
     * @return the filled tree and its report, which holds no error
     * @throws NTConfigValidationException when the report holds an error
     */
    @NotNull Outcome check(@NotNull Path file, @NotNull UnmodifiableConfig tree, @NotNull Class<?> model, @NotNull ConfigFormat<?> format,
                           @NotNull DefaultFiller.Source source, @Nullable Object instance, boolean strict, boolean migrating) {
        final Outcome outcome = validate(tree, model, format, source, instance, strict, migrating);
        if (!outcome.report().isSuccess())
            throw new NTConfigValidationException(file, outcome.report(), NTConfigValidationException.Operation.LOAD);
        return outcome;
    }

    /**
     * Deserializes a validated tree into a model object, with the backstop of research R4: any exception of
     * the deserialization ({@code catch (Exception)}, an {@code Error} propagates) becomes an anomaly of the
     * report, which then refuses the load.
     *
     * @param file         the file the tree was read from
     * @param outcome      the validated tree and its report
     * @param instance     the object to fill, not a {@code Saveable}
     * @param serdeContext the serde context of the format
     * @throws NTConfigValidationException when night-config refuses the tree
     */
    void deserialize(@NotNull Path file, @NotNull Outcome outcome, @NotNull Object instance,
                     @NotNull re.neotamia.nightconfig.core.serde.SerdeContext serdeContext) {
        try {
            serdeContext.getDeserializer().deserializeFields(outcome.tree(), instance);
        } catch (Exception e) {
            final List<Anomaly> anomalies = new ArrayList<>(outcome.report().anomalies());
            anomalies.add(DeserializationBackstop.anomalyOf(e, outcome.model(), outcome.validation().plan(), outcome.tree()));
            final ValidationReport report = ReportMessages.withSources(ValidationReport.of(anomalies), outcome.filled());
            final NTConfigValidationException refused = new NTConfigValidationException(file, report, NTConfigValidationException.Operation.LOAD);
            refused.initCause(e);
            throw refused;
        }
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
