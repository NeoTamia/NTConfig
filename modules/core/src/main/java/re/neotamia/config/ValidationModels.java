package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Severity;
import re.neotamia.schema.validate.ValidationOptions;
import re.neotamia.schema.validate.Validator;

import java.io.File;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The validation models of one {@link NTConfig} instance (research R14, R15 of spec 002): per model class
 * and format class, the schema spec B generates, the validators of the normal and the strict mode, and the
 * walk plan of the model. An entry is built on the first use of its key and dropped by every change of the
 * state the generation reads ({@link #clear()}).
 * <p>
 * First use checks nothing of the default values (R15): a default the schema refuses is reported only where
 * a load uses it, together with the file.
 */
final class ValidationModels {
    /**
     * The options of the normal mode (research R12): an unknown key is a warning, and so is a duplicate item of
     * a set, which the load drops silently (a file that loads today must load, SC-004).
     */
    private static final ValidationOptions NORMAL = ValidationOptions.builder().severity(Category.UNKNOWN_KEY, Severity.WARNING)
            .severity(Category.DUPLICATE, Severity.WARNING).build();
    /**
     * The options of the strict mode: the defaults of NTSchema (an unknown key and a duplicate item of a set
     * are errors), and a whole decimal for an integer is an error too (research R12).
     */
    private static final ValidationOptions STRICT = ValidationOptions.builder().severity(Category.DECIMAL_FOR_INTEGER, Severity.ERROR).build();

    private final NTConfig ntConfig;
    private final Map<Key, Model> models = new ConcurrentHashMap<>();
    /** Bumped by every {@link #clear()}: a build that straddles a clear is not stored. */
    private final AtomicLong generation = new AtomicLong();

    /**
     * @param ntConfig the instance whose models are cached
     */
    ValidationModels(@NotNull NTConfig ntConfig) {
        this.ntConfig = Objects.requireNonNull(ntConfig, "ntConfig");
    }

    /**
     * The key of an entry.
     *
     * @param model     the model class
     * @param format    the format class
     * @param signature the validating signature of the instance of the call, for a class without a public
     *                  no-argument constructor (research R14); null for the others
     */
    private record Key(@NotNull Class<?> model, @NotNull Class<?> format, @Nullable List<Object> signature) {}

    /**
     * The validation model of a class for the files of a format (data-model "Validation model").
     *
     * @param schema the schema spec B generates for the class, its default instance and the format
     * @param normal the validator of the normal mode
     * @param strict the validator of the strict mode
     * @param plan   the walk plan of the model
     */
    record Model(@NotNull SchemaDocument schema, @NotNull Validator normal, @NotNull Validator strict, @NotNull Plan plan) {
        /**
         * The validator of a mode.
         *
         * @param strict whether the call runs in strict mode
         * @return the validator
         */
        @NotNull Validator validator(boolean strict) {
            return strict ? this.strict : normal;
        }
    }

    /**
     * What a probe of research R8 checks on a value of a declared type (data-model "Probe kind").
     */
    enum ProbeKind {
        /** Nothing: the schema decides. */
        NONE,
        /** A type adapter registered on NTConfig converts the value. */
        ADAPTER,
        /** A {@code float} or a {@code double}: a number the conversion does not keep exactly. */
        FLOATING,
        /** {@code Path}, {@code File}, {@code URI}, {@code URL}: a text the schema does not decide. */
        TEXT_TYPE,
        /** A type night-config cannot read from a text, with no adapter: a text there is a model error. */
        UNREADABLE_TEXT
    }

    /**
     * The walk plan of a model: the walker of its format, the fields of every model section reachable from
     * the root through the declared types, and the probe kind of a declared type.
     *
     * @param walker   the walker of the format
     * @param sections the fields of each model section, with their keys, by resolved type: a generic class
     *                 used under two type arguments ({@code Box<String>}, {@code Box<Integer>}) is two
     *                 sections, so a lookup uses the resolved type, never the raw class. A class met again
     *                 on a descent under other type arguments is kept once, raw (its variables unresolved, as
     *                 the walk of research R7 follows it): a section reachable only below such a raw
     *                 re-entry, through a variable its raw form leaves unresolved, is absent
     * @param adapters the name of the type adapter registered on NTConfig that converts a type
     */
    record Plan(@NotNull ModelValueWalker walker, @NotNull Map<Type, List<ModelValueWalker.Member>> sections,
                @NotNull java.util.function.Function<Type, String> adapters) {
        private static final Set<Class<?>> FLOATING = Set.of(float.class, Float.class, double.class, Double.class);
        /** The temporals the fork reads from a text, with a format the schema checks. */
        private static final Set<Class<?>> READABLE_TEMPORALS = Set.of(LocalDate.class, LocalTime.class, LocalDateTime.class, Instant.class);

        /**
         * The probe kind of a declared type.
         *
         * @param type the declared type of a value
         * @return what a probe checks on it
         */
        @NotNull ProbeKind probeOf(@NotNull Type type) {
            if (walker.isAdapted(type)) return ProbeKind.ADAPTER;
            final Class<?> raw = SchemaTypes.rawClass(type);
            if (raw == null) return ProbeKind.NONE;
            if (FLOATING.contains(raw)) return ProbeKind.FLOATING;
            if (java.nio.file.Path.class.isAssignableFrom(raw) || raw == File.class || raw == URI.class || raw == URL.class)
                return ProbeKind.TEXT_TYPE;
            if (Temporal.class.isAssignableFrom(raw) && !READABLE_TEMPORALS.contains(raw)) return ProbeKind.UNREADABLE_TEXT;
            if (isUnmapped(raw)) return ProbeKind.UNREADABLE_TEXT;
            return ProbeKind.NONE;
        }

        /** A concrete class no row of the schema maps: the schema of spec B describes it as any value. */
        private boolean isUnmapped(@NotNull Class<?> raw) {
            return SchemaTypeShapes.leafOf(raw) == null && !ConfigKeys.isModelType(raw) && !Map.class.isAssignableFrom(raw)
                    && !Iterable.class.isAssignableFrom(raw) && !raw.isArray() && !raw.isInterface() && !Modifier.isAbstract(raw.getModifiers())
                    && raw != Object.class && !re.neotamia.nightconfig.core.UnmodifiableConfig.class.isAssignableFrom(raw);
        }
    }

    /**
     * Returns the validation model of a class for the files of a format, built on first use from the
     * default instance of the public no-argument constructor of the class, or, for a class without one,
     * from {@code instance}.
     *
     * @param model    the model class
     * @param format   the format of the file
     * @param instance the instance of the call, for a class without a public no-argument constructor
     * @return the validation model
     * @throws NTConfigException when the class has no public no-argument constructor and no instance is
     *                           given
     */
    @NotNull Model get(@NotNull Class<?> model, @NotNull ConfigFormat<?> format, @Nullable Object instance) {
        final Key key = new Key(model, format.getClass(), hasPublicNoArgumentConstructor(model) || instance == null ? null
                : signature(ntConfig.walker(format), ntConfig.getSerdeContext(format), model, instance));
        final Model existing = models.get(key);
        if (existing != null) return existing;
        // Built outside the map: the build runs code of the developer (constructors, adapters, serializers),
        // which may ask this cache for another model, or change the state the generation reads.
        final long built = generation.get();
        final Model fresh = build(model, format, instance);
        if (generation.get() != built) return fresh;
        final Model raced = models.putIfAbsent(key, fresh);
        if (generation.get() != built) {
            // A clear ran between the check and the put: the entry may hold the old state.
            models.remove(key, fresh);
            return fresh;
        }
        return raced != null ? raced : fresh;
    }

    /** Whether a class has a public no-argument constructor, which gives the default instance of its model. */
    static boolean hasPublicNoArgumentConstructor(@NotNull Class<?> type) {
        if (!Modifier.isPublic(type.getModifiers())) return false;
        try {
            type.getConstructor();
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * The validating signature of an instance (research R14): what, of its values, changes the verdict of
     * its schema. For every reference field reachable through sections, whether its value is null (a null
     * default makes the field nullable); for every adapted field, the kind of its written form (the schema
     * of spec B describes it by that form). Two instances with the same signature share one model.
     */
    private static @NotNull List<Object> signature(@NotNull ModelValueWalker walker, @NotNull re.neotamia.nightconfig.core.serde.SerdeContext context,
                                                   @NotNull Class<?> model, @NotNull Object instance) {
        final List<Object> signature = new ArrayList<>();
        signature(walker, context, model, instance, "$", signature, java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
        return List.copyOf(signature);
    }

    private static void signature(@NotNull ModelValueWalker walker, @NotNull re.neotamia.nightconfig.core.serde.SerdeContext context, @NotNull Type type,
                                  @NotNull Object instance, @NotNull String path, @NotNull List<Object> signature, @NotNull Set<Object> seen) {
        if (!seen.add(instance)) return;
        for (final ModelValueWalker.Member member : walker.members(type)) {
            if (member.field().getType().isPrimitive()) continue;
            final Object value;
            try {
                member.field().setAccessible(true);
                value = member.field().get(instance);
            } catch (ReflectiveOperationException | RuntimeException e) {
                signature.add(path + "." + member.key() + "=?");
                continue;
            }
            if (walker.isAdapted(member.type())) {
                signature.add(path + "." + member.key() + "=" + writtenForm(context, value));
                continue;
            }
            signature.add(path + "." + member.key() + (value == null ? "=null" : "=value"));
            if (value != null && walker.isSection(member.type())) signature(walker, context, member.type(), value, path + "." + member.key(), signature, seen);
        }
    }

    /** The kind of the form an adapter writes a value in: a text, a number, a section... */
    private static @NotNull String writtenForm(@NotNull re.neotamia.nightconfig.core.serde.SerdeContext context, @Nullable Object value) {
        if (value == null) return "null";
        try {
            final Object written = context.serialize(value);
            return written == null ? "null" : written.getClass().getName();
        } catch (RuntimeException e) {
            return "unwritable";
        }
    }

    /** Drops every entry: the state the generation reads changed. A build running meanwhile is not stored. */
    void clear() {
        generation.incrementAndGet();
        models.clear();
    }

    private @NotNull Model build(@NotNull Class<?> model, @NotNull ConfigFormat<?> format, @Nullable Object instance) {
        Object defaults = NTConfig.tryNewInstance(model);
        if (defaults == null) defaults = instance;
        if (defaults == null)
            throw new NTConfigException("Cannot build a default instance of " + model.getName() + ": it has no public no-argument constructor");
        final SchemaDocument schema = ntConfig.validationSchema(model, defaults, format);
        final ModelValueWalker walker = ntConfig.walker(format);
        final java.util.function.Function<Type, String> adapters = type -> {
            final Object adapter = ntConfig.typeAdapterFor(type);
            return adapter == null ? "a type adapter" : adapter.getClass().getName();
        };
        return new Model(schema, Validator.of(schema, NORMAL), Validator.of(schema, STRICT), new Plan(walker, sections(walker, model), adapters));
    }

    /**
     * The fields of every model section reachable from the root through sections, lists and maps, by resolved
     * type. A class met again under other type arguments on a descent is kept with its variables unresolved,
     * as the walk of research R7 follows it, so the resolution ends.
     */
    private static @NotNull Map<Type, List<ModelValueWalker.Member>> sections(@NotNull ModelValueWalker walker, @NotNull Class<?> model) {
        final Map<Type, List<ModelValueWalker.Member>> sections = new LinkedHashMap<>();
        final List<Pending> pending = new ArrayList<>(List.of(new Pending(model, List.of())));
        while (!pending.isEmpty()) {
            final Pending next = pending.removeLast();
            final Class<?> raw = SchemaTypes.rawClass(next.type());
            if (raw == null) continue;
            final boolean again = next.above().stream().anyMatch(seen -> raw.equals(SchemaTypes.rawClass(seen))
                    && !seen.getTypeName().equals(next.type().getTypeName()));
            final Type type = again ? raw : next.type();
            if (sections.containsKey(type)) continue;
            final List<ModelValueWalker.Member> members = walker.members(type);
            sections.put(type, members);
            final List<Type> above = new ArrayList<>(next.above());
            above.add(type);
            for (final ModelValueWalker.Member member : members)
                for (final Type section : sectionTypes(walker, member.type())) pending.add(new Pending(section, List.copyOf(above)));
        }
        return Map.copyOf(sections);
    }

    /**
     * A section type to describe, with the section types above it on its descent.
     *
     * @param type  the resolved type
     * @param above the types of the sections that hold it, outermost first
     */
    private record Pending(@NotNull Type type, @NotNull List<Type> above) {}

    /** The model sections a declared type holds: itself, or the items and values of its containers. */
    private static @NotNull List<Type> sectionTypes(@NotNull ModelValueWalker walker, @NotNull Type type) {
        if (walker.isAdapted(type)) return List.of();
        if (walker.isSection(type)) return List.of(type);
        final Class<?> raw = SchemaTypes.rawClass(type);
        // A scalar row wins over the containers: a Path is an Iterable of paths.
        if (raw == null || SchemaTypeShapes.leafOf(raw) != null) return List.of();
        final Type element;
        if (Map.class.isAssignableFrom(raw)) element = SchemaTypes.typeArgument(type, Map.class, 1);
        else if (raw.isArray()) element = SchemaTypes.componentType(type);
        else if (Iterable.class.isAssignableFrom(raw)) element = SchemaTypes.typeArgument(type, Iterable.class, 0);
        else element = null;
        return element == null ? List.of() : sectionTypes(walker, element);
    }
}
