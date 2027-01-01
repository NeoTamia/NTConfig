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
import re.neotamia.schema.validate.Path;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    /** The value of a field with no instance to read it from: not a null default. */
    private static final Object NO_INSTANCE_VALUE = new Object();

    private final NamingStrategy namingStrategy;
    private final Function<Object, UnmodifiableConfig> render;
    private final Predicate<Type> adapted;
    private final List<SchemaWarning> warnings = new ArrayList<>();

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
        final ObjectSchema.Builder root = describeSection(type, SchemaTypes.NONE, rendered, defaults, Path.root());
        final SchemaDocument document = SchemaDocument.builder().root(root).build();
        return GeneratedSchema.of(document, null, warnings);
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
            if (json != SchemaJsonValues.NO_VALUE) shape.defaultValue(json);
        }
        return shape;
    }

    /**
     * The shape of an occurrence: an adapter wins (research R10), then the scalar and text rows with the
     * bounds of the field contributors, written once (R7), then the model classes; {@code any()} for a type
     * no row maps.
     */
    private @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Occurrence occurrence) {
        final Type type = occurrence.type();
        if (isAdapted(type)) return Schemas.any();
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) return Schemas.any();
        final SchemaTypeShapes.Leaf leaf = SchemaTypeShapes.leafOf(raw);
        if (leaf != null) return bounded(leaf, occurrence.field(), raw);
        if (ConfigKeys.isModelType(raw)) return modelSection(raw, type, occurrence.renderedValue(), occurrence.fieldValue(), occurrence.path());
        return Schemas.any();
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
        if (renderedValue instanceof UnmodifiableConfig section) return describeSection(raw, bindings, section, fieldValue, path);
        final Object fresh = freshInstance(raw);
        return describeSection(raw, bindings, fresh == null ? null : render.apply(fresh), fresh, path);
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
