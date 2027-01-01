package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.migration.version.MigrationVersion;
import re.neotamia.config.migration.version.VersionUtils;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryFormat;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Path;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Fills, in a copy of a read tree, the keys of the model that the file lacks, with the value of the fill
 * source of the call (research R27 of spec 002), and reports each filled key as one
 * {@code ntconfig:default-filled} warning. The file and the tree given are never modified.
 * <p>
 * The source is read lazily: only the keys the file lacks are read from it, each converted alone with the
 * serde context of the format, so a load whose file gives every key reads nothing of it. A key inside a
 * present section whose source value is missing (an item of a list, a value of a map, a section whose
 * default is null) takes the default of a fresh instance of the class of its section, through its public
 * no-argument constructor; with none, the key is a {@code missing-key} error. The keys a save never writes
 * (a write skip whose condition holds, a read skip or a read default of a missing key) are left to
 * night-config.
 */
final class DefaultFiller {
    private final ModelValueWalker walker;
    private final SerdeContext serdeContext;
    private final NamingStrategy namingStrategy;
    private final List<Anomaly> anomalies = new ArrayList<>();
    private final List<ReportMessages.FilledKey> filled = new ArrayList<>();
    /** The file of the tree, for the messages. */
    private @Nullable java.nio.file.Path file;

    /**
     * Where the values of the absent keys come from.
     *
     * @param root  the root object ({@link Kind#OBJECT}), or the rendered tree ({@link Kind#TREE})
     * @param kind  what the root is
     * @param hint  how the anomalies at or below a value of this source name it:
     *              {@code (from the given instance)}, {@code (from the defaults of Root)},
     *              {@code (the value was filled from the template)}
     */
    record Source(@NotNull Object root, @NotNull Kind kind, @NotNull String hint) {
        /** What a source holds. */
        enum Kind {
            /** A model object, read field by field. */
            OBJECT,
            /** A tree already rendered from the template of a migrating call. */
            TREE
        }

        /** The defaults of the class: an instance the load built with its no-argument constructor. */
        static @NotNull Source defaultsOf(@NotNull Object instance) {
            return new Source(instance, Kind.OBJECT, defaultsHint(instance.getClass()));
        }

        /** The instance the caller gave to the call. */
        static @NotNull Source instance(@NotNull Object instance) {
            return new Source(instance, Kind.OBJECT, "(from the given instance)");
        }

        /** The render of the template of a migrating call. */
        static @NotNull Source template(@NotNull UnmodifiableConfig rendered) {
            return new Source(rendered, Kind.TREE, "(the value was filled from the template)");
        }
    }

    /**
     * The result of a fill.
     *
     * @param tree      the filled copy of the tree
     * @param anomalies one {@code ntconfig:default-filled} warning per filled key, and one {@code missing-key}
     *                  error per key that has no default to fill
     * @param filled    the filled keys, for the hints of {@link ReportMessages}
     */
    record Result(@NotNull Config tree, @NotNull List<Anomaly> anomalies, @NotNull List<ReportMessages.FilledKey> filled) {}

    /**
     * @param walker         the walker of the format, with its keys and its adapters
     * @param serdeContext   the serde context of the format, which converts the values of the source
     * @param namingStrategy the naming strategy of the format, for the version key
     */
    DefaultFiller(@NotNull ModelValueWalker walker, @NotNull SerdeContext serdeContext, @NotNull NamingStrategy namingStrategy) {
        this.walker = Objects.requireNonNull(walker, "walker");
        this.serdeContext = Objects.requireNonNull(serdeContext, "serdeContext");
        this.namingStrategy = Objects.requireNonNull(namingStrategy, "namingStrategy");
    }

    /**
     * Fills a copy of a tree.
     *
     * @param model     the model class
     * @param tree      the read tree, after the migrations if any; not modified
     * @param source    where the values of the absent keys come from
     * @param migrating whether the call is a migrating one: the version key then comes from the source
     * @param file      the file of the tree, for the messages; null when unknown
     * @return the filled copy and its anomalies
     * @throws NTConfigException on a plain load, when several variants of the version key hold different
     *                           versions
     */
    @NotNull Result fill(@NotNull Class<?> model, @NotNull UnmodifiableConfig tree, @NotNull Source source, boolean migrating,
                         @Nullable java.nio.file.Path file) {
        this.file = file;
        final Config copy = copy(tree);
        final Field versionField = VersionUtils.findVersionField(model);
        if (versionField != null && !migrating) fillVersion(model, versionField, copy);
        fillSection(model, copy, Node.of(source), Path.root(), versionField != null && !migrating ? versionField : null);
        return new Result(copy, List.copyOf(anomalies), List.copyOf(filled));
    }

    /**
     * The version key of a plain load: a version held under a legacy variant is moved to the key, never
     * reported; without any, the {@code defaultVersion} of the annotation fills it, never the current version.
     */
    private void fillVersion(@NotNull Class<?> model, @NotNull Field versionField, @NotNull Config copy) {
        final String key = ConfigKeys.keyOf(versionField, namingStrategy);
        if (copy.contains(Collections.singletonList(key))) return;
        if (!VersionUtils.legacyVersionKeys(copy, model, namingStrategy).isEmpty()) {
            VersionUtils.setVersion(copy, model, namingStrategy, VersionUtils.extractVersion(copy, model, namingStrategy));
            return;
        }
        final MigrationVersion version;
        try {
            version = VersionUtils.getDefaultVersion(model);
        } catch (IllegalArgumentException e) {
            throw new NTConfigException("Cannot load " + file + " as " + model.getName() + ": the file holds no version, and the default"
                    + " version of the model (@ConfigVersion.defaultVersion) is not a version: " + e.getMessage(), e);
        }
        VersionUtils.setVersion(copy, model, namingStrategy, version);
        final Object written = copy.getRaw(Collections.singletonList(key));
        report(Path.root().key(key), key, written, defaultsHint(model));
    }

    private void fillSection(@NotNull Type type, @NotNull Config section, @NotNull Node source, @NotNull Path path,
                             @Nullable Field versionField) {
        for (final ModelValueWalker.Member member : walker.members(type)) {
            if (member.field().equals(versionField)) continue;
            final List<String> keyPath = Collections.singletonList(member.key());
            final Path childPath = path.key(member.key());
            if (section.contains(keyPath)) {
                // A value night-config may replace on read (an empty section a default replaces) is not filled:
                // the provider would not see it empty (research R28). A value it keeps is filled as usual.
                final Object present = section.getRaw(keyPath);
                if (!ReadOverrides.mayReplaceValue(member.field(), present)) fillValue(member.type(), present, source.child(member, this), childPath);
                continue;
            }
            if (leftToNightConfig(member.field(), source)) continue;
            if (hasReadDefaultWhenMissing(member.field())) {
                anomalies.add(Anomaly.builder(childPath, NTConfigCategories.DEFAULT_FILLED).expected(expectedKey(member.key())).found("<absent>")
                        .message("Key \"" + member.key() + "\" is missing; the default value of its provider (@SerdeDefault) is used.").build());
                continue;
            }
            if (source.missing()) {
                missingKey(childPath, member.key(), "the section has no default instance to take it from (a public no-argument constructor)");
                continue;
            }
            final Object value;
            try {
                value = source.valueOf(member, this);
            } catch (RuntimeException e) {
                missingKey(childPath, member.key(), "its value " + source.hint() + " cannot be converted (" + e.getMessage() + ")");
                continue;
            }
            if (value == ABSENT) continue;
            section.set(keyPath, copyValue(value, section));
            report(childPath, member.key(), value, source.hint());
        }
    }

    /** Fills the sections a present value holds: a section, the items of a list, the values of a map. */
    private void fillValue(@NotNull Type type, @Nullable Object value, @NotNull Node source, @NotNull Path path) {
        if (value == null || walker.isAdapted(type)) return;
        if (walker.isSection(type)) {
            if (value instanceof Config section) fillSection(type, section, source, path, null);
            return;
        }
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null || SchemaTypeShapes.leafOf(raw) != null) return;
        if (Map.class.isAssignableFrom(raw)) {
            final Type valueType = SchemaTypes.typeArgument(type, Map.class, 1);
            if (valueType == null || !(value instanceof Config entries)) return;
            for (final UnmodifiableConfig.Entry entry : entries.entrySet())
                fillValue(valueType, entry.getRawValue(), Node.fresh(valueType, this), path.key(entry.getKey()));
            return;
        }
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            if (element == null || !(value instanceof List<?> items)) return;
            for (int index = 0; index < items.size(); index++) fillValue(element, items.get(index), Node.fresh(element, this), path.index(index));
        }
    }

    private void report(@NotNull Path path, @NotNull String key, @Nullable Object written, @NotNull String hint) {
        final String value = written instanceof UnmodifiableConfig ? "default section" : "default value " + Anomaly.render(ReadTreeValues.toJson(written));
        anomalies.add(Anomaly.builder(path, NTConfigCategories.DEFAULT_FILLED).expected(expectedKey(key)).found("<absent>")
                .message("Key \"" + key + "\" is missing; the " + value + " is used.").build());
        filled.add(new ReportMessages.FilledKey(path, value, hint));
    }

    private void missingKey(@NotNull Path path, @NotNull String key, @NotNull String why) {
        anomalies.add(Anomaly.builder(path, Category.MISSING_KEY).expected(expectedKey(key)).found("<absent>")
                .message("Key \"" + key + "\" is missing and has no default value: " + why + "; the file must give it.").build());
    }

    private static @NotNull String expectedKey(@NotNull String key) {
        return "key \"" + key + "\"";
    }

    private static @NotNull String defaultsHint(@NotNull Class<?> type) {
        return "(from the defaults of " + type.getSimpleName() + ")";
    }

    /** The value of a key the source does not hold: nothing is filled, night-config decides. */
    private static final Object ABSENT = new Object();

    /**
     * Where the values of one section come from: an object, a rendered tree, or nothing (a section with no
     * default instance).
     *
     * @param value the object or the tree, null for nothing
     * @param tree  whether the value is a rendered tree
     * @param hint  the hint of the values of this source
     */
    private record Node(@Nullable Object value, boolean tree, @NotNull String hint) {
        static @NotNull Node of(@NotNull Source source) {
            return new Node(source.root(), source.kind() == Source.Kind.TREE, source.hint());
        }

        /** A fresh instance of the class of a section, or nothing. */
        static @NotNull Node fresh(@NotNull Type type, @NotNull DefaultFiller filler) {
            final Class<?> raw = SchemaTypes.rawClass(type);
            if (raw == null || !filler.walker.isSection(type)) return new Node(null, false, "");
            final Object instance = NTConfig.tryNewInstance(raw);
            return new Node(instance, false, instance == null ? "" : defaultsHint(raw));
        }

        boolean missing() {
            return value == null;
        }

        /** The source of the section a member holds: its value here, else a fresh instance of its class. */
        @NotNull Node child(@NotNull ModelValueWalker.Member member, @NotNull DefaultFiller filler) {
            if (!filler.walker.isSection(member.type())) return this;
            final Object child = value == null ? null : tree ? treeValue(member.key()) : fieldValue(member.field());
            if (child instanceof UnmodifiableConfig || (!tree && child != null)) return new Node(child, tree, hint);
            return fresh(member.type(), filler);
        }

        /** The converted value of a member, or {@link #ABSENT} when the source writes none. */
        @Nullable Object valueOf(@NotNull ModelValueWalker.Member member, @NotNull DefaultFiller filler) {
            if (tree) return treeValue(member.key());
            final Object java = fieldValue(member.field());
            final Object converted = java == null ? null : filler.serdeContext.serialize(java);
            return converted == null ? NullObject.NULL_OBJECT : converted;
        }

        private @Nullable Object treeValue(@NotNull String key) {
            final UnmodifiableConfig config = (UnmodifiableConfig) value;
            final List<String> keyPath = Collections.singletonList(key);
            return config.contains(keyPath) ? config.getRaw(keyPath) : ABSENT;
        }

        private @Nullable Object fieldValue(@NotNull Field field) {
            try {
                field.setAccessible(true);
                return field.get(value);
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new NTConfigException("Cannot read " + field.getDeclaringClass().getName() + "." + field.getName() + ": " + e.getMessage(), e);
            }
        }
    }

    /**
     * Whether an absent key is left to night-config, unreported: a read skip of a missing key, or a save that
     * never writes the key for the value of the source (a write skip {@code ALWAYS}, or a conditional write
     * skip whose condition holds, which night-config reads back as its implied value; a {@code CUSTOM}
     * condition is taken as holding, night-config then keeps the current value).
     */
    private boolean leftToNightConfig(@NotNull Field field, @NotNull Node source) {
        if (skipsMissingOnRead(field)) return true;
        final Set<String> conditions = writeSkipConditions(field);
        if (conditions.isEmpty()) return false;
        if (conditions.contains("ALWAYS") || conditions.contains("CUSTOM")) return true;
        // A rendered template already applied its skips: the key it lacks is left, the one it holds is filled.
        if (source.tree() || source.missing()) return false;
        final Object value = source.fieldValue(field);
        return conditions.contains("IS_NULL") && value == null || conditions.contains("IS_EMPTY") && isEmpty(value);
    }

    private static boolean skipsMissingOnRead(@NotNull Field field) {
        final List<SerdeSkipDeserializingIf> skips = new ArrayList<>();
        final SerdeSkipDeserializingIf skip = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (skip != null) skips.add(skip);
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) skips.addAll(List.of(config.skipDeserializingIf()));
        for (final SerdeSkipDeserializingIf each : skips)
            for (final SerdeSkipDeserializingIf.SkipDeIf condition : each.value())
                if (condition == SerdeSkipDeserializingIf.SkipDeIf.IS_MISSING || condition == SerdeSkipDeserializingIf.SkipDeIf.ALWAYS) return true;
        return false;
    }

    /** Whether a read-phase {@code @SerdeDefault} applies to a missing key: its provider gives the value. */
    private static boolean hasReadDefaultWhenMissing(@NotNull Field field) {
        final List<SerdeDefault> defaults = new ArrayList<>(List.of(field.getAnnotationsByType(SerdeDefault.class)));
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) defaults.addAll(List.of(config.defaults()));
        for (final SerdeDefault each : defaults) {
            if (each.phase() == SerdePhase.SERIALIZING) continue;
            for (final SerdeDefault.WhenValue when : each.whenValue()) if (when == SerdeDefault.WhenValue.IS_MISSING) return true;
        }
        return false;
    }

    /** The names of the conditions of the skips a save applies to a field, as night-config reads them. */
    private static @NotNull Set<String> writeSkipConditions(@NotNull Field field) {
        final Set<String> conditions = new HashSet<>();
        final SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null) for (final SerdeSkip.SkipIf condition : skip.value()) conditions.add(condition.name());
        final SerdeSkipSerializingIf serializing = field.getAnnotation(SerdeSkipSerializingIf.class);
        if (serializing != null) for (final SerdeSkipSerializingIf.SkipSerIf condition : serializing.value()) conditions.add(condition.name());
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            for (final SerdeSkip nested : config.skip()) for (final SerdeSkip.SkipIf condition : nested.value()) conditions.add(condition.name());
            for (final SerdeSkipSerializingIf nested : config.skipSerializingIf())
                for (final SerdeSkipSerializingIf.SkipSerIf condition : nested.value()) conditions.add(condition.name());
        }
        return conditions;
    }

    /** Emptiness as night-config tests it for the skips: texts, collections, maps, arrays, optionals. */
    private static boolean isEmpty(@Nullable Object value) {
        return switch (value) {
            case null -> false;
            case CharSequence text -> text.isEmpty();
            case Collection<?> collection -> collection.isEmpty();
            case Map<?, ?> map -> map.isEmpty();
            case UnmodifiableConfig config -> config.isEmpty();
            case Optional<?> optional -> optional.isEmpty();
            default -> value.getClass().isArray() && Array.getLength(value) == 0;
        };
    }

    /**
     * A deep copy of a tree, in the order of the file: sections and lists are copied, the other values kept.
     * The sections are created by the tree itself ({@link Config#createSubConfig()}), so they keep the kind of
     * configuration the file gives ({@code CommentedConfig} for YAML and TOML...): a {@code Config},
     * {@code CommentedConfig} or {@code Object} field receives what a load without the fill gave it.
     */
    static @NotNull Config copy(@NotNull UnmodifiableConfig tree) {
        final Config copy = tree instanceof Config config ? config.createSubConfig()
                : InMemoryFormat.withUniversalSupport().createConfig(LinkedHashMap::new);
        for (final UnmodifiableConfig.Entry entry : tree.entrySet())
            copy.set(Collections.singletonList(entry.getKey()), copyValue(entry.getRawValue(), copy));
        return copy;
    }

    private static @Nullable Object copyValue(@Nullable Object value, @NotNull Config parent) {
        if (value instanceof UnmodifiableConfig section) {
            final Config copy = parent.createSubConfig();
            for (final UnmodifiableConfig.Entry entry : section.entrySet())
                copy.set(Collections.singletonList(entry.getKey()), copyValue(entry.getRawValue(), copy));
            return copy;
        }
        if (value instanceof List<?> items) {
            final List<Object> copy = new ArrayList<>(items.size());
            for (final Object item : items) copy.add(copyValue(item, parent));
            return copy;
        }
        return value;
    }
}
