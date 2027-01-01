package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.saveable.Saveable;
import re.neotamia.config.saveable.SaveableCommented;
import re.neotamia.config.schema.GeneratedSchema;
import re.neotamia.config.schema.SchemaWarning;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.schema.InvalidSchemaException;
import re.neotamia.schema.ObjectSchema;
import re.neotamia.schema.Schema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.Schemas;
import re.neotamia.schema.StringFormat;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Path;
import re.neotamia.schema.validate.PathSegment;
import re.neotamia.schema.validate.Validator;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedArrayType;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Generates the schema of a configuration model (spec 001). The shapes come from the declared Java types,
 * the keys, the defaults and the comments from the tree the save renders for the default instance
 * (research R4).
 * <p>
 * An instance generates one schema: it holds the warnings and the definitions of that generation.
 */
final class SchemaGenerator {
    /** The shape of an address, to name the refusal of a {@code URL} default (research R25). */
    private static final Validator ADDRESSES = Validator.of(SchemaDocument.of(Schemas.string().format(StringFormat.URI).build()));

    /** The value of a field with no instance to read it from: not a null default. */
    private static final Object NO_INSTANCE_VALUE = new Object();

    /** The simple names of the runtime annotations that declare an element type non-null. */
    private static final Set<String> NON_NULL = Set.of("NonNull", "NotNull");

    private final NamingStrategy namingStrategy;
    private final Function<Object, UnmodifiableConfig> render;
    private final Predicate<Type> adapted;
    private final @Nullable String rootKey;
    /** Whether a field night-config may replace or ignore on read is described as any value (spec 002). */
    private boolean permissiveOnRead;
    private final List<SchemaWarning> warnings = new ArrayList<>();
    /** The resolved types being described, by type name, outermost first (research R5). */
    private List<String> stack = new ArrayList<>();
    /** The classes of {@link #stack}. */
    private List<Class<?>> stackClasses = new ArrayList<>();
    /** The definition name of each resolved type, by type name, in discovery order. */
    private final Map<String, String> definitionNames = new LinkedHashMap<>();
    /** The definitions, by name, in discovery order; null while one is being built. */
    private final Map<String, ObjectSchema.Builder> definitions = new LinkedHashMap<>();
    /** The keys of each model class (by resolved type name) where a written value holds a null. */
    private final Map<String, Set<String>> writtenNulls = new LinkedHashMap<>();
    /** The keys of each model class whose written list or map holds a null item or value. */
    private final Map<String, Map<String, List<Object>>> writtenNullItems = new LinkedHashMap<>();
    /** The resolved type names whose sections were described, to know when a later null changes one. */
    private final Set<String> describedTypes = new LinkedHashSet<>();
    /** Whether a null was recorded for a type already described in the current pass. */
    private boolean nullsChanged;
    /** The fresh instance of each class and its render, built once per generation (R4): both passes see it. */
    private final Map<Class<?>, Fresh> freshInstances = new LinkedHashMap<>();
    /** The path of each occurrence whose shape the first pass recorded, in descent order. */
    private final List<Path> checkedPaths = new ArrayList<>();
    /**
     * The shape of each occurrence whose default is checked, in descent order, built by the first pass
     * (shapes only); null for the occurrences the second pass does not check.
     */
    private final List<Schema> checkedShapes = new ArrayList<>();
    /** The number of digits of the keys of the check document, one nested level per digit. */
    private int checkDigits;
    /** Validates the defaults of the second pass against {@link #checkedShapes}; null during the first pass. */
    private @Nullable Validator defaultsValidator;
    /** The index of the next occurrence in descent order, the same in both passes. */
    private int occurrenceIndex;
    /** The number of defaults left out so far, to leave out the default of a section that holds one. */
    private int refusals;

    /**
     * @param namingStrategy the naming strategy of the format
     * @param render         renders a model as the save does ({@code NTConfig.renderModel})
     * @param adapted        tells whether a type adapter writes a type ({@code NTConfig.hasTypeAdapter})
     * @param rootKey        the root key a schema reference is written under in the files of the format,
     *                       when the model does not declare it: allowed at the root only (FR-026); null for
     *                       none
     */
    SchemaGenerator(@NotNull NamingStrategy namingStrategy, @NotNull Function<Object, UnmodifiableConfig> render,
                    @NotNull Predicate<Type> adapted, @Nullable String rootKey) {
        this.namingStrategy = Objects.requireNonNull(namingStrategy, "namingStrategy");
        this.render = Objects.requireNonNull(render, "render");
        this.adapted = Objects.requireNonNull(adapted, "adapted");
        this.rootKey = rootKey;
    }

    /**
     * Generates the schema of {@code type} from its default instance.
     *
     * @param type     the model class
     * @param defaults the default instance
     * @return the generated schema
     * @throws NTConfigException when the rendering fails
     */
    @NotNull GeneratedSchema generate(@NotNull Class<?> type, @NotNull Object defaults) {
        return generate(type, defaults, render.apply(defaults));
    }

    /**
     * Generates the schema of {@code type} from its default instance, already rendered.
     *
     * @param type     the model class
     * @param defaults the default instance
     * @param rendered the tree a save renders for {@code defaults}
     * @return the generated schema
     */
    @NotNull GeneratedSchema generate(@NotNull Class<?> type, @NotNull Object defaults, @NotNull UnmodifiableConfig rendered) {
        final SchemaDocument document = document(type, defaults, rendered);
        // The version of the default instance names the schema file of this release (research R19).
        return GeneratedSchema.of(document, NTConfig.schemaVersion(defaults), warnings);
    }

    /**
     * Generates the schema document of {@code type} from its default instance, already rendered, without
     * reading its version: the validation of spec 002 needs no version, which only names the schema files and
     * the references, so a model whose version names no schema ({@code "1.0"}) still validates.
     *
     * @param type     the model class
     * @param defaults the default instance
     * @param rendered the tree a save renders for {@code defaults}
     * @return the schema document
     */
    @NotNull SchemaDocument document(@NotNull Class<?> type, @NotNull Object defaults, @NotNull UnmodifiableConfig rendered) {
        if (defaults instanceof Saveable || defaults instanceof SaveableCommented) return inferSaveable(rendered, defaults);
        observeNulls(type, rendered);
        try {
            // Defaults do not change shapes: a first pass builds every shape, definitions included, so that
            // the second pass checks each default once, against finished shapes (research R5, R25).
            // A null found in a fresh render after its class was described changes a shape: describe again.
            SchemaDocument shapes;
            shapes = describeShapes(type, rendered, defaults);
            // The descent never depends on the written nulls and the fresh renders are memoised: one more
            // pass sees every null.
            if (nullsChanged) shapes = describeShapes(type, rendered, defaults);
            if (nullsChanged)
                throw new NTConfigException("The written nulls of " + type.getName() + " changed twice: this is a bug of NTConfig, please"
                        + " report it with the model.");
            defaultsValidator = Validator.of(checkDocument(shapes));
            resetPass();
            final SchemaDocument built = describeDocument(type, rendered, defaults);
            checkDescribes(built, rendered);
            return built;
        } catch (InvalidSchemaException e) {
            throw new NTConfigException("The generated schema of " + type.getName() + " is inconsistent: this is a bug of NTConfig, please"
                    + " report it with the model.", e);
        }
    }

    /** A first pass: every shape, no default. */
    private @NotNull SchemaDocument describeShapes(@NotNull Class<?> type, @NotNull UnmodifiableConfig rendered, @NotNull Object defaults) {
        resetPass();
        checkedShapes.clear();
        checkedPaths.clear();
        return describeDocument(type, rendered, defaults);
    }

    /** Forgets what one pass built, keeping the fresh instances and the written nulls. */
    private void resetPass() {
        warnings.clear();
        definitionNames.clear();
        definitions.clear();
        describedTypes.clear();
        nullsChanged = false;
        occurrenceIndex = 0;
        refusals = 0;
    }

    /**
     * A {@code Saveable} root has no fields to read: its schema is inferred from the tree its default
     * instance renders, with one {@code INFERRED_FROM_SAVEABLE} warning at the root (research R21).
     */
    private @NotNull SchemaDocument inferSaveable(@NotNull UnmodifiableConfig rendered, @NotNull Object defaults) {
        final ObjectSchema.Builder root = SchemaInference.infer(rendered);
        if (rootKey != null) root.allowExtra(rootKey);
        warnings.add(new SchemaWarning(Path.root(), defaults.getClass().getName(), SchemaWarning.Reason.INFERRED_FROM_SAVEABLE, "The root ("
                + defaults.getClass().getName() + ") is a Saveable, which writes its keys itself: its schema is inferred from the tree its default"
                + " instance writes, so a key that instance does not write is refused."));
        final SchemaDocument document = SchemaDocument.builder().root(root).build();
        checkDescribes(document, rendered);
        return document;
    }

    private @NotNull SchemaDocument describeDocument(@NotNull Class<?> type, @NotNull UnmodifiableConfig rendered, @NotNull Object defaults) {
        push(type);
        final ObjectSchema.Builder root = describeSection(type, SchemaTypes.NONE, rendered, defaults, Path.root());
        if (rootKey != null) root.allowExtra(rootKey);
        pop();
        final SchemaDocument.Builder document = SchemaDocument.builder().root(root);
        for (final Map.Entry<String, ObjectSchema.Builder> definition : definitions.entrySet())
            document.define(definition.getKey(), definition.getValue());
        return document.build();
    }

    /**
     * One document holding the shape of every occurrence whose default the second pass checks, with the
     * definitions of the first pass, built once. Each shape sits under the digits of its index, one nested
     * open object per digit ({@code 0 -> 4 -> 2} for 42 of 100), so a validation visits ten properties per
     * level, not every shape: checking every default is linear in the number of keys (times the digits).
     */
    private @NotNull SchemaDocument checkDocument(@NotNull SchemaDocument shapes) {
        checkDigits = Math.max(1, String.valueOf(Math.max(0, checkedShapes.size() - 1)).length());
        final CheckLevel tree = new CheckLevel();
        for (int index = 0; index < checkedShapes.size(); index++) {
            final Schema shape = checkedShapes.get(index);
            if (shape == null) continue;
            CheckLevel level = tree;
            final List<String> digits = checkedKey(index);
            for (int depth = 0; depth < digits.size() - 1; depth++) level = level.levels.computeIfAbsent(digits.get(depth), ignored -> new CheckLevel());
            level.shapes.put(digits.getLast(), shape);
        }
        final SchemaDocument.Builder document = SchemaDocument.builder().root(tree.build());
        for (final Map.Entry<String, Schema> definition : shapes.definitions().entrySet())
            document.define(definition.getKey(), definition.getValue());
        return document.build();
    }

    /** One level of the check document: the shapes at its last digit, and the deeper levels. */
    private static final class CheckLevel {
        private final Map<String, Schema> shapes = new LinkedHashMap<>();
        private final Map<String, CheckLevel> levels = new LinkedHashMap<>();

        @NotNull ObjectSchema.Builder build() {
            final ObjectSchema.Builder object = Schemas.object().open();
            for (final Map.Entry<String, Schema> shape : shapes.entrySet()) object.property(shape.getKey(), shape.getValue());
            for (final Map.Entry<String, CheckLevel> level : levels.entrySet()) object.property(level.getKey(), level.getValue().build());
            return object;
        }
    }

    /** The keys of an index in the check document: its digits, left-padded to {@link #checkDigits}. */
    private @NotNull List<String> checkedKey(int index) {
        final String text = String.valueOf(index);
        final List<String> digits = new ArrayList<>();
        for (int pad = text.length(); pad < checkDigits; pad++) digits.add("0");
        for (final char digit : text.toCharArray()) digits.add(String.valueOf(digit));
        return digits;
    }

    /** A value placed at the keys of an index in the check document. */
    private @NotNull Object atCheckedKey(int index, @Nullable Object json) {
        Object value = json;
        final List<String> digits = checkedKey(index);
        for (int depth = digits.size() - 1; depth >= 0; depth--) value = Collections.singletonMap(digits.get(depth), value);
        return value;
    }

    /**
     * Records, for each model class reached by the rendered tree, the keys where a written value holds a
     * null: such a key accepts a missing value, as the load does, unless its field is declared non-null.
     * Walked along the declared types, through sections, lists and maps (research R8).
     */
    private void observeNulls(@NotNull Type type, @Nullable Object rendered) {
        if (rendered == null || rendered instanceof NullObject || isAdapted(type)) return;
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) return;
        if (Map.class.isAssignableFrom(raw)) {
            final Type value = SchemaTypes.typeArgument(type, Map.class, 1);
            if (value != null && rendered instanceof UnmodifiableConfig entries)
                for (final UnmodifiableConfig.Entry entry : entries.entrySet()) observeNulls(value, entry.getRawValue());
            return;
        }
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            if (element != null && rendered instanceof List<?> items) for (final Object item : items) observeNulls(element, item);
            return;
        }
        if (!ConfigKeys.isModelType(raw) || !(rendered instanceof UnmodifiableConfig section)) return;
        Map<TypeVariable<?>, Type> bindings = SchemaTypes.bindingsOf(type);
        for (Class<?> owner = raw; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (final Field field : owner.getDeclaredFields()) {
                if (ConfigKeys.isIgnoredBySerde(field)) continue;
                final List<String> keyPath = Collections.singletonList(ConfigKeys.keyOf(field, namingStrategy));
                if (!section.contains(keyPath)) continue;
                final Object value = section.getRaw(keyPath);
                if (value == null || value instanceof NullObject) recordNull(writtenNulls, type, keyPath.getFirst());
                else {
                    if (holdsNullEntry(value)) recordNullEntries(type, keyPath.getFirst(), value);
                    observeNulls(SchemaTypes.resolve(field.getGenericType(), bindings), value);
                }
            }
            bindings = SchemaTypes.superclassBindings(owner, bindings);
        }
    }

    /**
     * The key-superset invariant (rule 2, FR-008): every key path of the rendered default tree (the keys
     * of its sections, the indexes of its lists) is described by the schema. A violation is a bug of
     * NTConfig: the schema would disagree with the file the save writes.
     *
     * @param document the generated document
     * @param rendered the rendered default tree
     * @throws NTConfigException naming the first key path the document does not describe
     */
    static void checkDescribes(@NotNull SchemaDocument document, @NotNull UnmodifiableConfig rendered) {
        checkDescribes(document, rendered, Path.root());
    }

    private static void checkDescribes(@NotNull SchemaDocument document, @Nullable Object value, @NotNull Path path) {
        if (value instanceof UnmodifiableConfig section) {
            for (final UnmodifiableConfig.Entry entry : section.entrySet()) checkPath(document, entry.getRawValue(), path.key(entry.getKey()));
        } else if (value instanceof List<?> items) {
            for (int index = 0; index < items.size(); index++) checkPath(document, items.get(index), path.index(index));
        }
    }

    private static void checkPath(@NotNull SchemaDocument document, @Nullable Object value, @NotNull Path path) {
        if (!SchemaShapes.describes(document, path))
            throw new NTConfigException("The generated schema does not describe the saved key " + path
                    + ": this is a bug of NTConfig, please report it with the model.");
        checkDescribes(document, value, path);
    }

    /**
     * Describes a model class as a closed object: one property per field serde does not ignore, the
     * fields of the class and of its superclasses, the class first, as the serializer walks them, their
     * types resolved through the type arguments of the owner. Properties come in the rendered order, then
     * the declared order for the keys not rendered (rule 5).
     *
     * @param type     the model class
     * @param bindings the type arguments of the occurrence
     * @param rendered the tree the keys, defaults and comments come from, or null for none
     * @param instance the object that tree was rendered from, or null for none
     * @param path     the path of the section
     */
    private @NotNull ObjectSchema.Builder describeSection(@NotNull Class<?> type, @NotNull Map<TypeVariable<?>, Type> bindings,
                                                         @Nullable UnmodifiableConfig rendered, @Nullable Object instance, @NotNull Path path) {
        final Map<String, Occurrence> declared = new LinkedHashMap<>();
        Map<TypeVariable<?>, Type> current = bindings;
        for (Class<?> owner = type; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (final Field field : owner.getDeclaredFields()) {
                if (ConfigKeys.isIgnoredBySerde(field)) continue;
                final String key = ConfigKeys.keyOf(field, namingStrategy);
                if (declared.containsKey(key)) continue;
                final List<String> keyPath = Collections.singletonList(key);
                final boolean written = rendered != null && rendered.contains(keyPath);
                final String comment = (written && rendered instanceof UnmodifiableCommentedConfig commented) ? commented.getComment(keyPath)
                        : declaredComment(field);
                declared.put(key, new Occurrence(field, SchemaTypes.resolve(field.getGenericType(), current), key, path.key(key), written,
                        written ? rendered.getRaw(keyPath) : null, valueOf(field, instance), comment));
            }
            current = SchemaTypes.superclassBindings(owner, current);
        }
        final Map<String, Occurrence> ordered = new LinkedHashMap<>();
        if (rendered != null) {
            for (final UnmodifiableConfig.Entry entry : rendered.entrySet()) {
                final Occurrence occurrence = declared.get(entry.getKey());
                if (occurrence != null) ordered.put(entry.getKey(), occurrence);
            }
        }
        for (final Map.Entry<String, Occurrence> entry : declared.entrySet()) ordered.putIfAbsent(entry.getKey(), entry.getValue());

        final String name = typeName(type, bindings);
        describedTypes.add(name);
        final Set<String> nulls = writtenNulls.getOrDefault(name, Set.of());
        final Map<String, List<Object>> nullItems = writtenNullItems.getOrDefault(name, Map.of());
        final ObjectSchema.Builder section = Schemas.object().closed();
        for (final Occurrence occurrence : ordered.values()) {
            // A value written elsewhere (an item, a level of a recursive class) is null there (R8).
            final boolean nullable = nulls.contains(occurrence.key()) && !occurrence.field().getType().isPrimitive()
                    && !declaresNonNull(occurrence.field());
            section.property(occurrence.key(), describe(occurrence, nullable, nullItems.getOrDefault(occurrence.key(), List.of())));
        }
        return section;
    }

    private void recordNull(@NotNull Map<String, Set<String>> nulls, @NotNull Type type, @NotNull String key) {
        final String name = nullsKey(type);
        if (nulls.computeIfAbsent(name, ignored -> new LinkedHashSet<>()).add(key) && describedTypes.contains(name)) nullsChanged = true;
    }

    /** Keeps a written value of a key that holds a null at some depth, for the items and values of that key. */
    private void recordNullEntries(@NotNull Type type, @NotNull String key, @NotNull Object value) {
        final String name = nullsKey(type);
        final List<Object> values = writtenNullItems.computeIfAbsent(name, ignored -> new LinkedHashMap<>()).computeIfAbsent(key,
                ignored -> new ArrayList<>());
        if (values.contains(value)) return;
        values.add(value);
        if (describedTypes.contains(name)) nullsChanged = true;
    }

    /**
     * Whether a written list or map (a section) holds a null item or value, at any depth of lists and
     * maps.
     */
    private static boolean holdsNullEntry(@Nullable Object value) {
        if (value instanceof List<?> items) {
            for (final Object item : items) if (item == null || item instanceof NullObject || holdsNullEntry(item)) return true;
        } else if (value instanceof UnmodifiableConfig entries) {
            for (final UnmodifiableConfig.Entry entry : entries.entrySet()) {
                final Object item = entry.getRawValue();
                if (item == null || item instanceof NullObject || holdsNullEntry(item)) return true;
            }
        }
        return false;
    }

    /**
     * The name the written nulls of a type are kept under: the one {@code describeSection} reads, so a
     * raw generic class (a generic root, an unresolved definition) is named with its own type variables.
     */
    private static @NotNull String nullsKey(@NotNull Type type) {
        return type instanceof Class<?> raw ? typeName(raw, SchemaTypes.NONE) : type.getTypeName();
    }

    /** The resolved type name of a model class under the type arguments of its occurrence. */
    private static @NotNull String typeName(@NotNull Class<?> type, @NotNull Map<TypeVariable<?>, Type> bindings) {
        final TypeVariable<?>[] parameters = type.getTypeParameters();
        if (parameters.length == 0) return type.getName();
        final Type[] arguments = new Type[parameters.length];
        for (int index = 0; index < parameters.length; index++) arguments[index] = bindings.getOrDefault(parameters[index], parameters[index]);
        return SchemaTypes.parameterized(type, arguments).getTypeName();
    }

    /**
     * @param writtenNull      a written value of this key elsewhere is null, and the field may hold one
     * @param writtenNullItems the values of this key written elsewhere that hold a null item or map value,
     *                         at any depth: the items and values of this key see them too
     */
    /**
     * Describes a field whose read value night-config may replace or ignore ({@link ReadOverrides}) as any
     * value, for the validation of spec 002 (research R28): its value is never refused by the validation,
     * night-config's own read decides. The editor schema of {@code generateSchema} keeps the typed shape.
     *
     * @return this generator
     */
    @NotNull SchemaGenerator permissiveOnRead() {
        this.permissiveOnRead = true;
        return this;
    }

    private @NotNull SchemaBuilder<?, ?> describe(@NotNull Occurrence occurrence, boolean writtenNull, @NotNull List<Object> writtenNullItems) {
        final int index = occurrenceIndex++;
        if (permissiveOnRead && ReadOverrides.mayReplace(occurrence.field())) {
            final SchemaBuilder<?, ?> any = Schemas.any();
            SchemaComments.apply(any, occurrence.comment());
            return any;
        }
        final int refusedBefore = refusals;
        final SchemaBuilder<?, ?> shape = shapeOf(occurrence.field(), occurrence.type(), occurrence.field().getAnnotatedType(),
                occurrence.renderedValue(), Samples.of(occurrence, writtenNullItems), occurrence.path());
        SchemaComments.apply(shape, occurrence.comment());
        if (writtenNull) shape.nullable(true);
        // A skipped field has no rendered value: its nullability comes from its value in the instance.
        if (SchemaNullability.acceptsNull(occurrence.field(), occurrence.written() ? occurrence.renderedValue() : occurrence.fieldValue()))
            shape.nullable(true);
        // A field skipped on a condition has no default (rule 3), nor a value JSON cannot hold (FR-007).
        if (occurrence.written()) {
            final Object json = SchemaJsonValues.toJson(occurrence.renderedValue());
            if (json != SchemaJsonValues.NO_VALUE && acceptsDefault(occurrence, index, refusedBefore, shape, json)) shape.defaultValue(json);
        }
        return shape;
    }

    /**
     * NTSchema refuses a default its own shape refuses, and such a default could not be loaded back
     * either: it is left out, with one {@code DEFAULT_REFUSED} warning naming the path, the first refused
     * value and the reason (research R25 for addresses). The first pass records the shape; the second
     * checks the default against it, once, at its own key, with every definition finished. An inlined
     * section is not checked itself: its default is left out, without a warning, when one of its own keys
     * was refused.
     *
     * @return true when the default can be written
     */
    private boolean acceptsDefault(@NotNull Occurrence occurrence, int index, int refusedBefore, @NotNull SchemaBuilder<?, ?> shape,
                                   @Nullable Object json) {
        // The first pass builds the shapes only.
        final boolean firstPass = defaultsValidator == null;
        if (occurrence.renderedValue() instanceof UnmodifiableConfig && isInlinedSection(occurrence.type())) {
            if (firstPass) return false;
            if (refusals == refusedBefore) return true;
            refusals++;
            return false;
        }
        while (checkedShapes.size() <= index) {
            checkedShapes.add(null);
            checkedPaths.add(null);
        }
        if (firstPass) {
            checkedShapes.set(index, shape.build());
            checkedPaths.set(index, occurrence.path());
            return false;
        }
        final List<Anomaly> errors;
        if (checkedShapes.get(index) == null || !occurrence.path().equals(checkedPaths.get(index))) {
            // The two passes disagree on this key: better no default than one checked against another key.
            errors = null;
        } else {
            errors = defaultsValidator.validate(atCheckedKey(index, json)).errors();
            if (errors.isEmpty()) return true;
        }
        refusals++;
        final String address = refusedAddress(occurrence.type(), json);
        if (errors == null) {
            warn(occurrence.path(), occurrence.type(), SchemaWarning.Reason.DEFAULT_REFUSED, "its default could not be checked against its"
                    + " shape (the default instance changes between two renders), so it is left out");
        } else if (address != null) {
            warn(occurrence.path(), occurrence.type(), SchemaWarning.Reason.DEFAULT_REFUSED, "its default holds the address \"" + address
                    + "\", which the uri format refuses, and so does the load (new URI(value).toURL()): a file saved from the defaults is"
                    + " refused at load. The format is kept and the default left out");
        } else {
            final Anomaly refusal = errors.getFirst();
            final List<PathSegment> segments = refusal.path().segments();
            Path inside = Path.root();
            for (final PathSegment segment : segments.subList(Math.min(checkDigits, segments.size()), segments.size())) {
                inside = switch (segment) {
                    case PathSegment.Key key -> inside.key(key.name());
                    case PathSegment.Index item -> inside.index(item.index());
                };
            }
            warn(occurrence.path(), occurrence.type(), SchemaWarning.Reason.DEFAULT_REFUSED, "its default is refused by its own shape"
                    + (inside.isRoot() ? "" : " at " + inside) + " (" + refusal.message() + "), so a file saved from the defaults may be refused"
                    + " at load. The shape is kept and the default left out");
        }
        return false;
    }

    /** Whether a key of this type is inlined as a section when written: a model class, not an adapted one. */
    private boolean isInlinedSection(@NotNull Type type) {
        final Class<?> raw = SchemaTypes.rawClass(type);
        return raw != null && !isAdapted(type) && ConfigKeys.isModelType(raw) && !Iterable.class.isAssignableFrom(raw)
                && !Map.class.isAssignableFrom(raw) && SchemaTypeShapes.leafOf(raw) == null;
    }

    /**
     * The first address of a JSON default, walked along its declared type, that the {@code uri} format
     * refuses; null when there is none. Adapted types are not walked: their written form is theirs.
     */
    private @Nullable String refusedAddress(@NotNull Type type, @Nullable Object json) {
        if (json == null || isAdapted(type)) return null;
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) return null;
        if (raw == URL.class) return json instanceof String text && !ADDRESSES.validate(text).isSuccess() ? text : null;
        if (Map.class.isAssignableFrom(raw)) {
            final Type value = SchemaTypes.typeArgument(type, Map.class, 1);
            if (value == null || !(json instanceof Map<?, ?> entries)) return null;
            for (final Object entry : entries.values()) {
                final String refused = refusedAddress(value, entry);
                if (refused != null) return refused;
            }
            return null;
        }
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            if (element == null || !(json instanceof List<?> items)) return null;
            for (final Object item : items) {
                final String refused = refusedAddress(element, item);
                if (refused != null) return refused;
            }
            return null;
        }
        if (ConfigKeys.isModelType(raw) && json instanceof Map<?, ?> section) {
            Map<TypeVariable<?>, Type> bindings = SchemaTypes.bindingsOf(type);
            for (Class<?> owner = raw; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
                for (final Field field : owner.getDeclaredFields()) {
                    if (ConfigKeys.isIgnoredBySerde(field)) continue;
                    final String refused = refusedAddress(SchemaTypes.resolve(field.getGenericType(), bindings),
                            section.get(ConfigKeys.keyOf(field, namingStrategy)));
                    if (refused != null) return refused;
                }
                bindings = SchemaTypes.superclassBindings(owner, bindings);
            }
        }
        return null;
    }

    /**
     * The shape of a declared type: an adapter wins (research R10), then the scalar and text rows with the
     * bounds of the field contributors, written once (R7), then the containers, in the order of the
     * serializers of night-config (a map, then any iterable or array), then the model classes;
     * {@code any()} with a warning for the permissive types and for a type no row maps (FR-009).
     *
     * @param field         the field the type belongs to (the bounds of its items too)
     * @param type          the resolved type
     * @param annotated     the annotated declared type, when known, for the nullability of the items
     * @param renderedValue the rendered value of the occurrence, null for an item or a map value
     * @param samples       the values written and held at this position, to read the form of an adapted
     *                      type, the null items and the runtime classes from
     * @param path          the path of the key; the items and the values of a map share it
     */
    private @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Field field, @NotNull Type type, @Nullable AnnotatedType annotated,
                                                 @Nullable Object renderedValue, @NotNull Samples samples, @NotNull Path path) {
        if (isAdapted(type)) return adaptedShape(type, samples, path);
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) {
            warn(path, type, SchemaWarning.Reason.UNRESOLVED_TYPE, "its type is not resolved, so it is described as any value");
            return Schemas.any();
        }
        final SchemaTypeShapes.Leaf leaf = SchemaTypeShapes.leafOf(raw);
        if (leaf != null) return bounded(leaf, field, raw);
        if (Map.class.isAssignableFrom(raw)) return mapShape(field, type, annotated, samples, path);
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            final SchemaBuilder<?, ?> items = element == null ? unresolvedItems(type, path, "items of a raw list")
                    : itemShape(field, element, elementAnnotation(annotated, Iterable.class, 0), samples.items(), path);
            return Set.class.isAssignableFrom(raw) ? Schemas.set(items) : Schemas.list(items);
        }
        if (ConfigKeys.isModelType(raw)) {
            final Class<?> runtime = samples.runtimeClassOtherThan(raw);
            if (runtime != null) {
                warn(path, type, SchemaWarning.Reason.RUNTIME_SUBTYPE, "the default instance holds a " + runtime.getName() + " where "
                        + raw.getName() + " is declared, whose keys the declared class does not know, so it is described as any value");
                return Schemas.any();
            }
            return modelSection(raw, type, renderedValue, samples.firstJava(), path);
        }
        if (raw == Object.class || raw.isInterface() || Modifier.isAbstract(raw.getModifiers())) {
            warn(path, type, SchemaWarning.Reason.ABSTRACT_TYPE, "its concrete class is not known, so it is described as any value");
            return Schemas.any();
        }
        warn(path, type, SchemaWarning.Reason.UNMAPPED_TYPE, "no row of the type mapping describes it, so it is described as any value");
        return Schemas.any();
    }

    /**
     * A type an adapter writes is described by the written form of its rendered default, or of the first
     * written item or value of a collection or a map (research R10): a text, an integer, a number, a
     * boolean, a list of any value, or an open object, never with the bounds of the Java type; with no
     * written value, or another form, {@code any()} with an {@code ADAPTER_FORM_UNKNOWN} warning.
     */
    private @NotNull SchemaBuilder<?, ?> adaptedShape(@NotNull Type type, @NotNull Samples samples, @NotNull Path path) {
        final Object written = samples.firstRendered();
        if (written instanceof String || written instanceof Character) return Schemas.string();
        if (written instanceof Byte || written instanceof Short || written instanceof Integer || written instanceof Long
                || written instanceof BigInteger)
            return Schemas.integer();
        if (written instanceof Float || written instanceof Double || written instanceof BigDecimal) return Schemas.number();
        if (written instanceof Boolean) return Schemas.bool();
        if (written instanceof List<?>) return Schemas.list(Schemas.any());
        if (written instanceof UnmodifiableConfig) return Schemas.object().open();
        warn(path, type, SchemaWarning.Reason.ADAPTER_FORM_UNKNOWN, written == null
                ? "an adapter writes it and the default writes no value for it (a null or skipped default, or an empty collection) to read"
                        + " its form from, so it is described as any value"
                : "an adapter writes it as " + written.getClass().getName() + ", a form with no row, so it is described as any value");
        return Schemas.any();
    }

    /**
     * The shape of the items of a list or of the values of a map: one shape for every entry, with no
     * rendered value of its own; a model class gets the defaults of a fresh instance (research R4, R5). A
     * written null item makes the shape nullable, unless the element type is declared non-null.
     */
    private @NotNull SchemaBuilder<?, ?> itemShape(@NotNull Field field, @NotNull Type element, @Nullable AnnotatedType annotated,
                                                   @NotNull Samples samples, @NotNull Path path) {
        final SchemaBuilder<?, ?> shape = shapeOf(field, element, annotated, null, samples, path);
        if (samples.hasNullRendered() && !declaresNonNull(annotated)) shape.nullable(true);
        return shape;
    }

    private @NotNull SchemaBuilder<?, ?> unresolvedItems(@NotNull Type type, @NotNull Path path, @NotNull String what) {
        warn(path, type, SchemaWarning.Reason.UNRESOLVED_TYPE, "the " + what + " have no declared type, so they are described as any value");
        return Schemas.any();
    }

    /**
     * A map with text keys is a map of its values; with other keys the serializer refuses its entries, so
     * only an empty or null default reaches here: {@code any()} with a {@code NON_TEXT_MAP_KEY} warning. A raw
     * map, or an unresolved key type, is {@code UNRESOLVED_TYPE}.
     */
    private @NotNull SchemaBuilder<?, ?> mapShape(@NotNull Field field, @NotNull Type type, @Nullable AnnotatedType annotated,
                                                  @NotNull Samples samples, @NotNull Path path) {
        final Type key = SchemaTypes.typeArgument(type, Map.class, 0);
        final Type value = SchemaTypes.typeArgument(type, Map.class, 1);
        if (key == null || value == null) return unresolvedItems(type, path, "keys and values of a raw map");
        if (SchemaTypes.rawClass(key) == null) return unresolvedItems(type, path, "keys of the map");
        if (key != String.class) {
            warn(path, type, SchemaWarning.Reason.NON_TEXT_MAP_KEY, "its keys are " + key.getTypeName()
                    + ", not texts: the serializer refuses such a map with entries, so it is described as any value");
            return Schemas.any();
        }
        return Schemas.map(itemShape(field, value, elementAnnotation(annotated, Map.class, 1), samples.values(), path));
    }

    /**
     * The annotated type of an element of a declared type: the component of an array, or the argument of
     * a parameterized type that its supertype {@code target} takes as its element ({@code E} of
     * {@code Iterable<E>}, {@code V} of {@code Map<K, V>}); null when the element does not come from an
     * argument of the declared type.
     */
    private static @Nullable AnnotatedType elementAnnotation(@Nullable AnnotatedType annotated, @NotNull Class<?> target, int targetIndex) {
        if (annotated instanceof AnnotatedArrayType array) return array.getAnnotatedGenericComponentType();
        if (!(annotated instanceof AnnotatedParameterizedType parameterized)
                || !(((ParameterizedType) parameterized.getType()).getRawType() instanceof Class<?> raw))
            return null;
        final TypeVariable<?>[] parameters = raw.getTypeParameters();
        final Type element = SchemaTypes.typeArgument(SchemaTypes.parameterized(raw, parameters), target, targetIndex);
        final AnnotatedType[] arguments = parameterized.getAnnotatedActualTypeArguments();
        for (int index = 0; index < parameters.length && index < arguments.length; index++)
            if (parameters[index].equals(element)) return arguments[index];
        return null;
    }

    /**
     * Whether a type use carries a runtime annotation named {@code NonNull} or {@code NotNull}. The
     * {@code org.jetbrains.annotations.NotNull} of the Kotlin compiler has class retention and is never
     * seen.
     */
    private static boolean declaresNonNull(@Nullable AnnotatedType annotated) {
        return annotated != null && hasNonNull(annotated.getAnnotations());
    }

    /** Whether a field, or its type use, carries a runtime {@code NonNull} or {@code NotNull}. */
    private static boolean declaresNonNull(@NotNull Field field) {
        return hasNonNull(field.getAnnotations()) || declaresNonNull(field.getAnnotatedType());
    }

    private static boolean hasNonNull(@NotNull Annotation[] annotations) {
        for (final Annotation annotation : annotations)
            if (NON_NULL.contains(annotation.annotationType().getSimpleName())) return true;
        return false;
    }

    private void warn(@NotNull Path path, @NotNull Type type, @NotNull SchemaWarning.Reason reason, @NotNull String detail) {
        warnings.add(new SchemaWarning(path, type.getTypeName(), reason, "The key " + path + " (" + type.getTypeName() + ") is described "
                + "permissively: " + detail + "."));
    }

    /** Writes the final bounds of the field contributors to a numeric leaf, once. */
    private static @NotNull SchemaBuilder<?, ?> bounded(@NotNull SchemaTypeShapes.Leaf leaf, @NotNull Field field, @NotNull Class<?> type) {
        if (leaf.integer() != null || leaf.number() != null) {
            final NumericBounds bounds = SchemaFieldContributors.bounds(field, type);
            if (leaf.integer() != null) bounds.applyTo(leaf.integer(), SchemaFieldContributors.describe(field));
            if (leaf.number() != null) bounds.applyTo(leaf.number());
        }
        return leaf.builder();
    }

    /**
     * The model-class row: the section is inlined, with the per-key defaults of its own rendered value
     * when it has one; otherwise (a null or skipped default, an item of a list) with those of a rendered
     * fresh instance of the class when it has a public no-argument constructor, none otherwise (research
     * R4), or through a definition when its resolved type is already being described (R5).
     */
    private @NotNull SchemaBuilder<?, ?> modelSection(@NotNull Class<?> raw, @NotNull Type type, @Nullable Object renderedValue,
                                                      @Nullable Object fieldValue, @NotNull Path path) {
        final Map<TypeVariable<?>, Type> bindings = SchemaTypes.bindingsOf(type);
        // The rendered tree is finite: a section the default instance writes is always inlined (rule 4).
        if (renderedValue instanceof UnmodifiableConfig section) {
            push(type);
            final ObjectSchema.Builder inlined = describeSection(raw, bindings, section, fieldValue, path);
            pop();
            return inlined;
        }
        // Below the written tree, a resolved type on the descent stack is referenced through its definition.
        if (stack.contains(type.getTypeName())) return Schemas.ref(definitionOf(raw, type, path));
        // A class on the stack under other type arguments (Node<T> holding a Node<List<T>>) would never
        // repeat a resolved type: it references the definition of the class, its type variables unresolved.
        if (stackClasses.contains(raw)) {
            warn(path, type, SchemaWarning.Reason.UNRESOLVED_TYPE, "its class is already described above with other type arguments, so"
                    + " it references the definition of " + raw.getName() + " with its type variables unresolved");
            return Schemas.ref(definitionOf(raw, raw, path));
        }
        push(type);
        final ObjectSchema.Builder inlined = freshSection(raw, type, bindings, path);
        pop();
        return inlined;
    }

    /**
     * A section with no rendered value: the defaults of a rendered fresh instance, none without one (R4).
     * A fresh instance the serializer cannot render gives no defaults either, with a warning.
     */
    private @NotNull ObjectSchema.Builder freshSection(@NotNull Class<?> raw, @NotNull Type type, @NotNull Map<TypeVariable<?>, Type> bindings,
                                                       @NotNull Path path) {
        final Fresh fresh = freshInstances.computeIfAbsent(raw, this::renderFresh);
        if (fresh.failure() != null)
            warn(path, type, SchemaWarning.Reason.DEFAULT_REFUSED, "a fresh instance of " + raw.getName() + " cannot be rendered ("
                    + fresh.failure() + "), so its keys get no default");
        if (fresh.rendered() != null && fresh.observed().add(nullsKey(type))) observeNulls(type, fresh.rendered());
        return describeSection(raw, bindings, fresh.rendered(), fresh.instance(), path);
    }

    /**
     * The name of the definition of a resolved type, built on first use as an occurrence without a
     * rendered value, with a descent stack of its own, so that it does not depend on where it is found
     * (research R5). Names are the simple names of the class and of its arguments ({@code Node_String});
     * a collision gets a numeric suffix, in discovery order. The warnings inside a definition carry the
     * path where it was first found.
     */
    private @NotNull String definitionOf(@NotNull Class<?> raw, @NotNull Type type, @NotNull Path path) {
        final String key = type.getTypeName();
        final String existing = definitionNames.get(key);
        if (existing != null) return existing;
        final String base = definitionName(type);
        String name = base;
        for (int suffix = 2; definitions.containsKey(name); suffix++) name = base + suffix;
        definitionNames.put(key, name);
        definitions.put(name, null);

        final List<String> outerStack = stack;
        final List<Class<?>> outerClasses = stackClasses;
        stack = new ArrayList<>();
        stackClasses = new ArrayList<>();
        push(type);
        final int outerRefusals = refusals;
        definitions.put(name, freshSection(raw, type, SchemaTypes.bindingsOf(type), path));
        // A default left out inside the definition does not refuse the section being described around it.
        refusals = outerRefusals;
        stack = outerStack;
        stackClasses = outerClasses;
        return name;
    }

    private static @NotNull String definitionName(@NotNull Type type) {
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) return type.getTypeName().replaceAll("[^A-Za-z0-9_]", "_");
        final StringBuilder name = new StringBuilder(raw.getSimpleName().replaceAll("[^A-Za-z0-9_]", "_"));
        if (type instanceof ParameterizedType parameterized)
            for (final Type argument : parameterized.getActualTypeArguments()) name.append('_').append(definitionName(argument));
        return name.toString();
    }

    private void push(@NotNull Type type) {
        stack.add(type.getTypeName());
        stackClasses.add(SchemaTypes.rawClass(type));
    }

    private void pop() {
        stack.removeLast();
        stackClasses.removeLast();
    }

    /**
     * The fresh instance of a class and its render, once per generation: a constructor may give another
     * object each time, and both passes must describe the same tree.
     *
     * @param instance the fresh instance, null without a public no-argument constructor
     * @param rendered its render, null when there is no instance or the render failed
     * @param failure  why the render failed, or null
     * @param observed the resolved types whose written nulls were already read from this render
     */
    private record Fresh(@Nullable Object instance, @Nullable UnmodifiableConfig rendered, @Nullable String failure, @NotNull Set<String> observed) {}

    private @NotNull Fresh renderFresh(@NotNull Class<?> raw) {
        final Object fresh = freshInstance(raw);
        if (fresh == null) return new Fresh(null, null, null, new LinkedHashSet<>());
        try {
            return new Fresh(fresh, render.apply(fresh), null, new LinkedHashSet<>());
        } catch (NTConfigException e) {
            return new Fresh(fresh, null, e.getMessage(), new LinkedHashSet<>());
        }
    }

    /** A fresh instance through the public no-argument constructor of a public class, or null. */
    private static @Nullable Object freshInstance(@NotNull Class<?> type) {
        if (!Modifier.isPublic(type.getModifiers())) return null;
        try {
            return type.getConstructor().newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private boolean isAdapted(@NotNull Type type) {
        try {
            return adapted.test(type);
        } catch (RuntimeException e) {
            // An adapter that cannot answer is taken as handling the type, as the unknown-key detection does.
            return true;
        }
    }

    /**
     * The value of a field in the instance the defaults come from, for an occurrence the render did not
     * write; {@link #NO_INSTANCE_VALUE} when there is no instance or the field cannot be read.
     */
    private static @Nullable Object valueOf(@NotNull Field field, @Nullable Object instance) {
        if (instance == null) return NO_INSTANCE_VALUE;
        try {
            field.setAccessible(true);
            return field.get(instance);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return NO_INSTANCE_VALUE;
        }
    }

    /** The comment of a field from its annotations, as the serializer builds it: {@code @SerdeConfig} first. */
    private static @Nullable String declaredComment(@NotNull Field field) {
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null && config.comments().length > 0) return joinComments(config.comments());
        return joinComments(field.getDeclaredAnnotationsByType(SerdeComment.class));
    }

    /** One line per annotation, as night-config joins them. */
    private static @Nullable String joinComments(@NotNull SerdeComment[] comments) {
        if (comments.length == 0) return null;
        final List<String> lines = new ArrayList<>(comments.length);
        for (final SerdeComment comment : comments) lines.add(comment.value());
        return String.join("\n", lines);
    }

    /**
     * The values a position holds: those the render writes there, and the Java objects they come from.
     * For a key, its rendered value and its value in the instance; for the items of a list or the values
     * of a map, those of every written entry.
     *
     * @param rendered    the written values, {@code null} or {@link NullObject} for a null
     * @param java        the Java objects, without the unknown ones
     */
    private record Samples(@NotNull List<Object> rendered, @NotNull List<Object> java) {
        /**
         * @param writtenElsewhere values of this key written elsewhere (an item, a level of a recursive
         *                         class) that hold a null: their items and values are samples too
         */
        static @NotNull Samples of(@NotNull Occurrence occurrence, @NotNull List<Object> writtenElsewhere) {
            final List<Object> rendered = new ArrayList<>();
            if (occurrence.written()) rendered.add(occurrence.renderedValue());
            rendered.addAll(writtenElsewhere);
            final List<Object> java = new ArrayList<>();
            if (occurrence.fieldValue() != NO_INSTANCE_VALUE) java.add(occurrence.fieldValue());
            return new Samples(rendered, java);
        }

        /** The items of the written lists and of the Java collections and arrays. */
        @NotNull Samples items() {
            final List<Object> items = new ArrayList<>();
            for (final Object value : rendered) if (value instanceof List<?> list) items.addAll(list);
            final List<Object> javaItems = new ArrayList<>();
            for (final Object value : java) {
                if (value instanceof Iterable<?> iterable) for (final Object item : iterable) javaItems.add(item);
                else if (value != null && value.getClass().isArray())
                    for (int index = 0; index < Array.getLength(value); index++) javaItems.add(Array.get(value, index));
            }
            return new Samples(items, javaItems);
        }

        /** The values of the written sections (a map is written as a section) and of the Java maps. */
        @NotNull Samples values() {
            final List<Object> values = new ArrayList<>();
            for (final Object value : rendered)
                if (value instanceof UnmodifiableConfig section) for (final UnmodifiableConfig.Entry entry : section.entrySet()) values.add(entry.getRawValue());
            final List<Object> javaValues = new ArrayList<>();
            for (final Object value : java) if (value instanceof Map<?, ?> map) javaValues.addAll(map.values());
            return new Samples(values, javaValues);
        }

        /** The first written value that is not null. */
        @Nullable Object firstRendered() {
            for (final Object value : rendered) if (value != null && !(value instanceof NullObject)) return value;
            return null;
        }

        boolean hasNullRendered() {
            for (final Object value : rendered) if (value == null || value instanceof NullObject) return true;
            return false;
        }

        /** The first Java object, for a key; {@link #NO_INSTANCE_VALUE} when none. */
        @Nullable Object firstJava() {
            return java.isEmpty() ? NO_INSTANCE_VALUE : java.getFirst();
        }

        /** The class of the first Java object that is not an instance of exactly {@code declared}, or null. */
        @Nullable Class<?> runtimeClassOtherThan(@NotNull Class<?> declared) {
            for (final Object value : java) if (value != null && value.getClass() != declared) return value.getClass();
            return null;
        }
    }

    /**
     * One key the generation describes (data-model "Field occurrence").
     *
     * @param field         the model field
     * @param type          the declared type, its type variables resolved through the owner
     * @param key           the key of the field in the format
     * @param path          the JSONPath of the key
     * @param written       whether the rendered tree holds the key
     * @param renderedValue the value at that key in the rendered tree, when written
     * @param fieldValue    the value of the field in the instance the defaults come from
     *                      ({@link #NO_INSTANCE_VALUE} when unknown)
     * @param comment       the rendered comment when written, else the comment of the annotations
     */
    private record Occurrence(@NotNull Field field, @NotNull Type type, @NotNull String key, @NotNull Path path, boolean written,
                              @Nullable Object renderedValue, @Nullable Object fieldValue, @Nullable String comment) {}
}
