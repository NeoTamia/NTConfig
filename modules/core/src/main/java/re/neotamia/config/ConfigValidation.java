package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.PathSegment;
import re.neotamia.schema.validate.Severity;
import re.neotamia.schema.validate.ValidationReport;

import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The validation of a read tree before it is deserialized (research R2 of spec 002): the validation model
 * of the class and the format, the absent keys filled in a copy of the tree, the copy as a JSON value, the
 * validator of the mode, one report.
 */
final class ConfigValidation {
    private final NTConfig ntConfig;
    /** The time the last {@link #validate} took, for the budget test of research R14; nothing logs it. */
    private volatile long lastNanos;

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
        final long start = System.nanoTime();
        try {
            return timedValidate(tree, model, format, source, instance, strict, migrating);
        } finally {
            lastNanos = System.nanoTime() - start;
        }
    }

    /**
     * The time the last validation took (fill, schema, checks), in nanoseconds: the timing hook of the budget
     * of research R14, read by a test only.
     *
     * @return the duration, 0 before the first validation
     */
    long lastNanos() {
        return lastNanos;
    }

    private @NotNull Outcome timedValidate(@NotNull UnmodifiableConfig tree, @NotNull Class<?> model, @NotNull ConfigFormat<?> format,
                                           @NotNull DefaultFiller.Source source, @Nullable Object instance, boolean strict, boolean migrating) {
        final ValidationModels.Model validationModel = ntConfig.validationModels().get(model, format, instance);
        final DefaultFiller.Result fill = new DefaultFiller(validationModel.plan().walker(), ntConfig.getSerdeContext(format),
                ntConfig.getNamingStrategy(format)).fill(model, tree, source, migrating,
                tree instanceof re.neotamia.nightconfig.core.file.FileConfig file ? file.getNioPath() : null);
        final Object json = ReadTreeValues.toJson(fill.tree());
        final ValidationReport base = validationModel.validator(strict).validate(json);
        final ValueChecks.Result checks = ValueChecks.check(model, validationModel, fill.tree(), json, base, strict, ntConfig.getSerdeContext(format));
        // In order: the schema, the checks of NTConfig, then the keys the fill gave a value.
        final List<Anomaly> anomalies = new ArrayList<>(checks.report().anomalies());
        anomalies.addAll(checks.anomalies());
        anomalies.addAll(fill.anomalies());
        final ModelValueWalker walker = validationModel.plan().walker();
        ValidationReport merged = ValidationReport.of(anomalies);
        // Strict mode refuses the implicit conversions NTConfig checks too (research R12); a filled key stays a
        // warning in every mode (R27).
        if (strict) merged = merged.withSeverity(NTConfigCategories.PRECISION_LOSS, Severity.ERROR);
        final ValidationReport report = ReportMessages.rewrite(merged, fill.filled(),
                section -> declaredKeys(walker, model, section), isYaml(format));
        return new Outcome(fill.tree(), report, model, validationModel, fill.filled());
    }

    /**
     * The keys the model declares in the section at a path, in the order of the model: none when the path
     * does not lead to a model section.
     *
     * @param walker  the walker of the format
     * @param model   the model class
     * @param section the path of the section
     * @return the declared keys
     */
    static @NotNull List<String> declaredKeys(@NotNull ModelValueWalker walker, @NotNull Class<?> model, @NotNull re.neotamia.schema.validate.Path section) {
        Type type = model;
        for (final PathSegment segment : section.segments()) {
            final Class<?> raw = SchemaTypes.rawClass(type);
            if (raw == null) return List.of();
            Type next = null;
            if (walker.isSection(type)) {
                if (segment instanceof PathSegment.Key(final String key))
                    for (final ModelValueWalker.Member member : walker.members(type)) if (member.key().equals(key)) next = member.type();
            } else if (Map.class.isAssignableFrom(raw)) {
                if (segment instanceof PathSegment.Key) next = SchemaTypes.typeArgument(type, Map.class, 1);
            } else if (raw.isArray()) {
                if (segment instanceof PathSegment.Index) next = SchemaTypes.componentType(type);
            } else if (Iterable.class.isAssignableFrom(raw) && SchemaTypeShapes.leafOf(raw) == null) {
                if (segment instanceof PathSegment.Index) next = SchemaTypes.typeArgument(type, Iterable.class, 0);
            }
            if (next == null) return List.of();
            type = next;
        }
        if (!walker.isSection(type)) return List.of();
        final List<String> keys = new ArrayList<>();
        for (final ModelValueWalker.Member member : walker.members(type)) keys.add(member.key());
        return keys;
    }

    /** Whether a format is a YAML format, whose parser reads {@code yes} and {@code no} as texts (YAML 1.2). */
    private static boolean isYaml(@NotNull ConfigFormat<?> format) {
        for (Class<?> type = format.getClass(); type != null; type = type.getSuperclass())
            if (type.getSimpleName().startsWith("Yaml")) return true;
        return false;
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
            // Only the new anomaly gets its source: the others already have their hints.
            final Anomaly refusal = DeserializationBackstop.anomalyOf(e, outcome.model(), outcome.validation().plan(), outcome.tree(),
                    serdeContext);
            anomalies.addAll(ReportMessages.withSources(ValidationReport.of(List.of(refusal)), outcome.filled()).anomalies());
            final ValidationReport report = ValidationReport.of(anomalies);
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
     * @param file      the loaded file
     * @param report    the report of the load, which holds no error
     * @param migrating whether the call writes the file after the load (a migrating call that saves)
     * @return the warning, or null when there is nothing to report
     */
    static @Nullable NTConfigWarning warningOf(@NotNull Path file, @NotNull ValidationReport report, boolean migrating) {
        final List<Anomaly> warnings = report.warnings();
        if (warnings.isEmpty()) return null;
        final List<String> unknownKeys = unknownKeys(report);
        final ValidationReport held = ValidationReport.of(warnings);
        return new NTConfigWarning(file, NTConfigWarning.Kind.VALIDATION, unknownKeys, null, false,
                file + " was loaded with " + warnings.size() + " warning(s)" + (migrating ? "" : "; the file was left unchanged"
                        + (unknownKeys.isEmpty() ? "" : ", and the next save will remove its unknown key(s), after a backup of the file"))
                        + ":\n" + held.format(), null, held);
    }

    /**
     * The paths of the {@code unknown-key} anomalies of a report, in the notation of NTSchema.
     *
     * @param report the report of a load
     * @return the paths, in order
     */
    static @NotNull List<String> unknownKeys(@NotNull ValidationReport report) {
        final List<String> paths = new ArrayList<>();
        for (final Anomaly anomaly : report.anomalies())
            if (anomaly.category().equals(Category.UNKNOWN_KEY)) paths.add(anomaly.path().toString());
        return List.copyOf(paths);
    }
}
