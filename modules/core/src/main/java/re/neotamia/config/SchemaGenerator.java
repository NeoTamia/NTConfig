package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.schema.GeneratedSchema;
import re.neotamia.config.schema.SchemaWarning;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.schema.ObjectSchema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.Schemas;
import re.neotamia.schema.validate.Path;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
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
        final ObjectSchema.Builder root = describeSection(type, rendered, Path.root());
        final SchemaDocument document = SchemaDocument.builder().root(root).build();
        return GeneratedSchema.of(document, null, warnings);
    }

    /**
     * Describes a model class as a closed object: one property per field serde does not ignore, the
     * fields of the class and of its superclasses, the class first, as the serializer walks them.
     * Properties come in the rendered order, then the declared order for the keys not rendered (rule 5).
     */
    private @NotNull ObjectSchema.Builder describeSection(@NotNull Class<?> type, @Nullable UnmodifiableConfig rendered, @NotNull Path path) {
        final Map<String, Occurrence> declared = new LinkedHashMap<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (final Field field : current.getDeclaredFields()) {
                if (ConfigKeys.isIgnoredBySerde(field)) continue;
                final String key = ConfigKeys.keyOf(field, namingStrategy);
                if (declared.containsKey(key)) continue;
                final List<String> keyPath = Collections.singletonList(key);
                final boolean written = rendered != null && rendered.contains(keyPath);
                declared.put(key, new Occurrence(field, key, path.key(key), written, written ? rendered.getRaw(keyPath) : null));
            }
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
        final SchemaBuilder<?, ?> shape = shapeOf(occurrence.field(), occurrence.field().getGenericType());
        if (occurrence.written()) {
            final Object json = SchemaJsonValues.toJson(occurrence.renderedValue());
            if (json != SchemaJsonValues.NO_VALUE) shape.defaultValue(json);
        }
        return shape;
    }

    /**
     * The shape of a declared type: an adapter wins (research R10), then the scalar rows with the bounds of
     * the field contributors, written once (R7); {@code any()} for a type no row maps.
     */
    private @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Field field, @NotNull Type type) {
        if (isAdapted(type)) return Schemas.any();
        if (!(type instanceof Class<?> raw)) return Schemas.any();
        final SchemaTypeShapes.Leaf leaf = SchemaTypeShapes.leafOf(raw);
        if (leaf == null) return Schemas.any();
        if (leaf.integer() != null || leaf.number() != null) {
            final NumericBounds bounds = SchemaFieldContributors.bounds(field, raw);
            final String owner = SchemaFieldContributors.describe(field);
            if (leaf.integer() != null) bounds.applyTo(leaf.integer(), owner);
            if (leaf.number() != null) bounds.applyTo(leaf.number());
        }
        return leaf.builder();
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
     * One key the generation describes (data-model "Field occurrence").
     *
     * @param field         the model field
     * @param key           the key of the field in the format
     * @param path          the JSONPath of the key
     * @param written       whether the rendered tree holds the key
     * @param renderedValue the value at that key in the rendered tree, when written
     */
    private record Occurrence(@NotNull Field field, @NotNull String key, @NotNull Path path, boolean written, @Nullable Object renderedValue) {}
}
