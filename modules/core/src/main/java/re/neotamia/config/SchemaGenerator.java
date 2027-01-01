package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.schema.GeneratedSchema;
import re.neotamia.config.schema.SchemaWarning;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.schema.ObjectSchema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.Schemas;
import re.neotamia.schema.StringFormat;
import re.neotamia.schema.validate.Path;
import re.neotamia.schema.validate.Validator;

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
    /** The shape of an address, to check the defaults of the {@code URL} fields (research R25). */
    private static final Validator ADDRESSES = Validator.of(SchemaDocument.of(Schemas.string().format(StringFormat.URI).build()));

    /** The value of a field with no instance to read it from: not a null default. */
    private static final Object NO_INSTANCE_VALUE = new Object();

    private final NamingStrategy namingStrategy;
    private final Function<Object, UnmodifiableConfig> render;
    private final Predicate<Type> adapted;
    private final List<SchemaWarning> warnings = new ArrayList<>();
    /** The resolved types being described, by type name, outermost first (research R5). */
    private List<String> stack = new ArrayList<>();
    /** The classes of {@link #stack}. */
    private List<Class<?>> stackClasses = new ArrayList<>();
    /** The definition name of each resolved type, by type name, in discovery order. */
    private final Map<String, String> definitionNames = new LinkedHashMap<>();
    /** The definitions, by name, in discovery order; null while one is being built. */
    private final Map<String, ObjectSchema.Builder> definitions = new LinkedHashMap<>();

    /**
     * @param namingStrategy the naming strategy of the format
     * @param render         renders a model as the save does ({@code NTConfig.renderModel})
     * @param adapted        tells whether a type adapter writes a type ({@code NTConfig.hasTypeAdapter})
     */
    SchemaGenerator(@NotNull NamingStrategy namingStrategy, @NotNull Function<Object, UnmodifiableConfig> render,
                    @NotNull Predicate<Type> adapted) {
        this.namingStrategy = Objects.requireNonNull(namingStrategy, "namingStrategy");
        this.render = Objects.requireNonNull(render, "render");
        this.adapted = Objects.requireNonNull(adapted, "adapted");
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
        final UnmodifiableConfig rendered = render.apply(defaults);
        push(type);
        final ObjectSchema.Builder root = describeSection(type, SchemaTypes.NONE, rendered, defaults, Path.root());
        pop();
        final SchemaDocument.Builder document = SchemaDocument.builder().root(root);
        for (final Map.Entry<String, ObjectSchema.Builder> definition : definitions.entrySet())
            document.define(definition.getKey(), definition.getValue());
        final SchemaDocument built = document.build();
        checkDescribes(built, rendered);
        return GeneratedSchema.of(built, null, warnings);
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
                final String comment = written && rendered instanceof UnmodifiableCommentedConfig commented ? commented.getComment(keyPath)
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

        final ObjectSchema.Builder section = Schemas.object().closed();
        for (final Occurrence occurrence : ordered.values()) section.property(occurrence.key(), describe(occurrence));
        return section;
    }

    private @NotNull SchemaBuilder<?, ?> describe(@NotNull Occurrence occurrence) {
        final SchemaBuilder<?, ?> shape = shapeOf(occurrence);
        SchemaComments.apply(shape, occurrence.comment());
        // A skipped field has no rendered value: its nullability comes from its value in the instance.
        if (SchemaNullability.acceptsNull(occurrence.field(), occurrence.written() ? occurrence.renderedValue() : occurrence.fieldValue()))
            shape.nullable(true);
        // A field skipped on a condition has no default (rule 3), nor a value JSON cannot hold (FR-007).
        if (occurrence.written()) {
            final Object json = SchemaJsonValues.toJson(occurrence.renderedValue());
            if (json != SchemaJsonValues.NO_VALUE && acceptsAddresses(occurrence, json)) shape.defaultValue(json);
        }
        return shape;
    }

    /**
     * Checks the addresses a default holds against the {@code uri} format (research R25): the fork reads a
     * {@code URL} with {@code new URI(value).toURL()}, which refuses what the format refuses, and NTSchema
     * refuses a default its shape refuses. A refused default is left out, with one
     * {@code ADDRESS_DEFAULT_REFUSED} warning naming the first refused value; an inlined section leaves the
     * warning to the occurrence of its own field.
     *
     * @return true when the default can be written
     */
    private boolean acceptsAddresses(@NotNull Occurrence occurrence, @Nullable Object json) {
        final String refused = refusedAddress(occurrence.type(), json);
        if (refused == null) return true;
        final Class<?> raw = SchemaTypes.rawClass(occurrence.type());
        if (raw == null || !ConfigKeys.isModelType(raw) || Iterable.class.isAssignableFrom(raw))
            warn(occurrence.path(), occurrence.type(), SchemaWarning.Reason.ADDRESS_DEFAULT_REFUSED, "its default holds the address \""
                    + refused + "\", which the uri format refuses, and so does the load (new URI(value).toURL()): a file saved from the"
                    + " defaults is refused at load. The format is kept and the default left out");
        return false;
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

    private @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Occurrence occurrence) {
        return shapeOf(occurrence.field(), occurrence.type(), occurrence.renderedValue(), occurrence.fieldValue(), occurrence.path());
    }

    /**
     * The shape of a declared type: an adapter wins (research R10), then the scalar and text rows with the
     * bounds of the field contributors, written once (R7), then the containers, in the order of the
     * serializers of night-config (a map, then any iterable or array), then the model classes;
     * {@code any()} for a type no row maps.
     *
     * @param field         the field the type belongs to (the bounds of its items too)
     * @param type          the resolved type
     * @param renderedValue the rendered value of the occurrence, null for an item or a map value
     * @param fieldValue    the value in the instance, {@link #NO_INSTANCE_VALUE} for an item or a map value
     * @param path          the path of the key; the items and the values of a map share it
     */
    private @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Field field, @NotNull Type type, @Nullable Object renderedValue,
                                                 @Nullable Object fieldValue, @NotNull Path path) {
        if (isAdapted(type)) return adaptedShape(type, renderedValue, path);
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) {
            warn(path, type, SchemaWarning.Reason.UNRESOLVED_TYPE, "its type is not resolved, so it is described as any value");
            return Schemas.any();
        }
        final SchemaTypeShapes.Leaf leaf = SchemaTypeShapes.leafOf(raw);
        if (leaf != null) return bounded(leaf, field, raw);
        if (Map.class.isAssignableFrom(raw)) return mapShape(field, type, path);
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            final SchemaBuilder<?, ?> items = element == null ? Schemas.any() : itemShape(field, element, path);
            return Set.class.isAssignableFrom(raw) ? Schemas.set(items) : Schemas.list(items);
        }
        if (ConfigKeys.isModelType(raw)) return modelSection(raw, type, renderedValue, fieldValue, path);
        if (raw == Object.class || raw.isInterface() || Modifier.isAbstract(raw.getModifiers())) {
            warn(path, type, SchemaWarning.Reason.ABSTRACT_TYPE, "its concrete class is not known, so it is described as any value");
            return Schemas.any();
        }
        return Schemas.any();
    }

    /**
     * A type an adapter writes is described by the written form of its rendered default (research R10): a
     * text, an integer, a number, a boolean, a list of any value, or an open object, never with the bounds
     * of the Java type; with no rendered value, or another form, {@code any()} with an
     * {@code ADAPTER_FORM_UNKNOWN} warning.
     */
    private @NotNull SchemaBuilder<?, ?> adaptedShape(@NotNull Type type, @Nullable Object renderedValue, @NotNull Path path) {
        if (renderedValue instanceof String || renderedValue instanceof Character) return Schemas.string();
        if (renderedValue instanceof Byte || renderedValue instanceof Short || renderedValue instanceof Integer || renderedValue instanceof Long
                || renderedValue instanceof BigInteger)
            return Schemas.integer();
        if (renderedValue instanceof Float || renderedValue instanceof Double || renderedValue instanceof BigDecimal) return Schemas.number();
        if (renderedValue instanceof Boolean) return Schemas.bool();
        if (renderedValue instanceof List<?>) return Schemas.list(Schemas.any());
        if (renderedValue instanceof UnmodifiableConfig) return Schemas.object().open();
        warn(path, type, SchemaWarning.Reason.ADAPTER_FORM_UNKNOWN, "an adapter writes it and the default instance writes no value to"
                + " read its form from, so it is described as any value");
        return Schemas.any();
    }

    /**
     * The shape of the items of a list or of the values of a map: one shape for every entry, with no
     * rendered value of its own; a model class gets the defaults of a fresh instance (research R4, R5).
     */
    private @NotNull SchemaBuilder<?, ?> itemShape(@NotNull Field field, @NotNull Type element, @NotNull Path path) {
        return shapeOf(field, element, null, NO_INSTANCE_VALUE, path);
    }

    /**
     * A map with text keys is a map of its values; with other keys the serializer refuses its entries, so
     * only an empty or null default reaches here: {@code any()} with a {@code NON_TEXT_MAP_KEY} warning.
     */
    private @NotNull SchemaBuilder<?, ?> mapShape(@NotNull Field field, @NotNull Type type, @NotNull Path path) {
        final Type key = SchemaTypes.typeArgument(type, Map.class, 0);
        final Type value = SchemaTypes.typeArgument(type, Map.class, 1);
        if (key == null || value == null) return Schemas.any();
        if (key != String.class) {
            warn(path, type, SchemaWarning.Reason.NON_TEXT_MAP_KEY, "its keys are " + key.getTypeName()
                    + ", not texts: the serializer refuses such a map with entries, so it is described as any value");
            return Schemas.any();
        }
        return Schemas.map(itemShape(field, value, path));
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
     * when it has one; otherwise (a null or skipped default) with those of a rendered fresh instance of
     * the class when it has a public no-argument constructor, none otherwise (research R4).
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
        final ObjectSchema.Builder inlined = freshSection(raw, bindings, path);
        pop();
        return inlined;
    }

    /** A section with no rendered value: the defaults of a rendered fresh instance, none without one (R4). */
    private @NotNull ObjectSchema.Builder freshSection(@NotNull Class<?> raw, @NotNull Map<TypeVariable<?>, Type> bindings, @NotNull Path path) {
        final Object fresh = freshInstance(raw);
        return describeSection(raw, bindings, fresh == null ? null : render.apply(fresh), fresh, path);
    }

    /**
     * The name of the definition of a resolved type, built on first use as an occurrence without a
     * rendered value, with a descent stack of its own, so that it does not depend on where it is found
     * (research R5). Names are the simple names of the class and of its arguments ({@code Node_String});
     * a collision gets a numeric suffix, in discovery order.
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
        definitions.put(name, freshSection(raw, SchemaTypes.bindingsOf(type), path));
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
