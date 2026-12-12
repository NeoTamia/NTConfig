package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares the tree read from a configuration file with the tree rendered from the model and
 * collects the keys that only the file knows about.
 * <p>
 * Paths are reported in JSONPath form: {@code $.prot}, {@code $.server.prot},
 * {@code $.servers[2].nmae}, {@code $.grid[0][1].typo1}.
 * <p>
 * A list is compared against the merged shape of all its rendered elements, at every depth and
 * through nested lists: a key that any rendered element has somewhere is known. A section that only
 * some elements have is therefore not reported, nor are the free keys of a map built per element.
 * <p>
 * The keys declared by the model are always known, even when the render omits them: a field skipped
 * at serialization time, by {@code @SerdeSkipSerializingIf(IS_EMPTY)} for instance, still names a
 * key of the file. The keys serde ignores on both reads and writes are not declared: a
 * {@code transient} field or a field annotated with {@code @SerdeSkip} whose condition is
 * {@code ALWAYS} is never looked at, so a file key naming it is unknown.
 * <p>
 * The keys of a {@link Map} held by the model are chosen by the code, not declared: an entry that
 * the file has and the render does not was removed on purpose and is never reported. Only the entries
 * present on both sides are explored, so a typo inside a remaining entry is still reported.
 */
final class UnknownKeyDetector {
    private static final String ROOT = "$";
    private static final Object LEAF = new Object();

    private UnknownKeyDetector() {}

    /**
     * The known shape of a section: its keys, each mapped to {@link #LEAF} or to the shape of the
     * section it holds. The keys of a shape built from a {@link Map} of the model are free: a key
     * missing from it is not unknown.
     */
    private static final class Shape extends LinkedHashMap<String, Object> {
        private boolean freeKeys;
    }

    /**
     * Returns the paths of the keys present in {@code fileTree} but absent from {@code renderedTree}.
     *
     * @param fileTree       the tree read from the configuration file
     * @param renderedTree   the tree rendered from the model
     * @param ignoredKey     a top-level key that is never reported (the version key), may be null
     * @param model          the configuration object, used to know the keys it declares, may be null
     * @param namingStrategy the naming strategy applied to the field names, may be null
     * @return the unknown paths, empty if there is none
     */
    static @NotNull List<String> findUnknownPaths(@NotNull Config fileTree, @NotNull Config renderedTree, @Nullable String ignoredKey,
                                                   @Nullable Object model, @Nullable NamingStrategy namingStrategy) {
        Map<String, Object> shape = shapeOf(renderedTree);
        if (model != null) addDeclaredKeys(shape, model, namingStrategy);

        List<String> unknownPaths = new ArrayList<>();
        collect(fileTree, shape, ROOT, ignoredKey, unknownPaths);
        return unknownPaths;
    }

    /**
     * Builds the known shape of a rendered tree: a map from key to shape, where a shape is either
     * {@link #LEAF} for anything that is not explored, or the merged shape of the section.
     *
     * @param renderedTree the tree rendered from the model
     * @return the shape of the tree
     */
    private static @NotNull Map<String, Object> shapeOf(@NotNull Config renderedTree) {
        final Map<String, Object> shape = new Shape();
        for (UnmodifiableConfig.Entry entry : renderedTree.entrySet()) {
            shape.put(entry.getKey(), shapeOfValue(entry.getValue()));
        }
        return shape;
    }

    private static @NotNull Object shapeOfValue(@Nullable Object renderedValue) {
        if (renderedValue instanceof Config renderedConfig) return shapeOf(renderedConfig);
        if (renderedValue instanceof List<?> renderedList) return shapeOfList(renderedList);
        return LEAF;
    }

    /**
     * Merges the shapes of the elements of a rendered list. Nested lists are merged recursively, so
     * a list of lists of sections is explored as well.
     *
     * @param renderedList the list rendered from the model
     * @return the merged shape, or {@link #LEAF} when the list holds no section at all
     */
    private static @NotNull Object shapeOfList(@NotNull List<?> renderedList) {
        final Map<String, Object> merged = new Shape();
        boolean hasSection = false;
        for (Object item : renderedList) {
            Object itemShape = shapeOfValue(item);
            if (itemShape instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mappedShape = (Map<String, Object>) itemShape;
                mergeInto(merged, mappedShape);
                hasSection = true;
            }
        }
        // A list of scalars is not explored; a list rendered empty keeps an empty shape, which tells
        // the caller that the model emptied the list on purpose.
        return hasSection || renderedList.isEmpty() ? merged : LEAF;
    }

    private static void mergeInto(@NotNull Map<String, Object> target, @NotNull Map<String, Object> source) {
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            Object existing = target.get(entry.getKey());
            Object incoming = entry.getValue();
            if (existing instanceof Map<?, ?> existingShape && incoming instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> existingMap = (Map<String, Object>) existingShape;
                @SuppressWarnings("unchecked")
                Map<String, Object> incomingMap = (Map<String, Object>) incoming;
                mergeInto(existingMap, incomingMap);
                continue;
            }
            if (existing == null || existing == LEAF) target.put(entry.getKey(), incoming);
        }
    }

    /**
     * Adds the keys declared by a model object to a shape, recursively. A declared key that the
     * render omitted, because a serialization predicate skipped the field, is known: it is added as
     * a leaf, so the value the file holds is not reported as unknown.
     *
     * @param shape          the shape to complete
     * @param model          the model object
     * @param namingStrategy the naming strategy applied to the field names, may be null
     */
    private static void addDeclaredKeys(@NotNull Map<String, Object> shape, @NotNull Object model, @Nullable NamingStrategy namingStrategy) {
        Class<?> type = model.getClass();
        if (!isModelClass(type)) return;

        while (type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (isIgnoredBySerde(field)) continue;

                String key = declaredKey(field, namingStrategy);
                Object shapeValue = shape.get(key);
                if (shapeValue == null) {
                    shape.put(key, LEAF);
                    continue;
                }
                if (!(shapeValue instanceof Map<?, ?>)) continue;

                @SuppressWarnings("unchecked")
                Map<String, Object> childShape = (Map<String, Object>) shapeValue;
                addDeclaredKeysOfValue(childShape, readField(field, model), namingStrategy);
            }
            type = type.getSuperclass();
        }
    }

    /**
     * Adds the keys declared by the elements of a value to the shape of every section it can
     * produce. The keys of the values of a map belong to each entry of the map, not to the map
     * itself, so they are added to the shape of every entry; the keys of the map itself are free.
     *
     * @param shape          the shape of the sections the value renders
     * @param value          the value of a model field
     * @param namingStrategy the naming strategy applied to the field names, may be null
     */
    private static void addDeclaredKeysOfValue(@NotNull Map<String, Object> shape, @Nullable Object value,
                                               @Nullable NamingStrategy namingStrategy) {
        if (value == null) return;
        if (value instanceof Map<?, ?> map) {
            if (shape instanceof Shape mapShape) mapShape.freeKeys = true;
            for (Object item : map.values()) {
                for (Object entryShape : new ArrayList<>(shape.values())) {
                    if (entryShape instanceof Map<?, ?> entry) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> mappedEntry = (Map<String, Object>) entry;
                        addDeclaredKeysOfValue(mappedEntry, item, namingStrategy);
                    }
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) addDeclaredKeysOfValue(shape, item, namingStrategy);
            return;
        }
        addDeclaredKeys(shape, value, namingStrategy);
    }

    /**
     * Computes the configuration key of a field, exactly like the serializer does: a
     * {@code @SerdeConfig} wins, and its key falls back to the raw field name when it is blank; then
     * {@code @SerdeKey}; then the naming strategy applied to the name.
     *
     * @param field          the model field
     * @param namingStrategy the naming strategy, may be null
     * @return the configuration key of the field
     */
    private static @NotNull String declaredKey(@NotNull Field field, @Nullable NamingStrategy namingStrategy) {
        SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null) return serdeConfig.key().isBlank() ? field.getName() : serdeConfig.key();

        SerdeKey serdeKey = field.getAnnotation(SerdeKey.class);
        if (serdeKey != null) return serdeKey.value();

        return namingStrategy != null ? namingStrategy.transformName(field.getName()) : field.getName();
    }

    /**
     * Returns whether serde neither reads nor writes a field, which makes its key unknown. The
     * default serializer always honours the {@code transient} modifier, see
     * {@code ObjectSerializerBuilder.serializeTransientFields()}.
     *
     * @param field the model field
     * @return true if serde ignores the field in both directions
     */
    private static boolean isIgnoredBySerde(@NotNull Field field) {
        if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) return true;
        if (Modifier.isTransient(field.getModifiers())) return true;

        SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null && alwaysSkips(skip)) return true;

        SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null) {
            for (SerdeSkip nested : serdeConfig.skip()) {
                if (alwaysSkips(nested)) return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a skip annotation skips the field in every case. The conditions of a
     * {@code @SerdeSkip} are combined with a logical or.
     *
     * @param skip the skip annotation
     * @return true if the field is always skipped
     */
    private static boolean alwaysSkips(@NotNull SerdeSkip skip) {
        for (SerdeSkip.SkipIf condition : skip.value()) {
            if (condition == SerdeSkip.SkipIf.ALWAYS) return true;
        }
        return false;
    }

    private static @Nullable Object readField(@NotNull Field field, @NotNull Object model) {
        try {
            field.setAccessible(true);
            return field.get(model);
        } catch (RuntimeException | IllegalAccessException e) {
            return null;
        }
    }

    /**
     * Returns whether a class holds configuration fields. JDK types and configurations are not
     * model objects.
     *
     * @param type the type to test
     * @return true if the class declares configuration fields
     */
    private static boolean isModelClass(@NotNull Class<?> type) {
        return !type.isPrimitive() && !type.isEnum() && !type.isArray()
                && !type.getName().startsWith("java.")
                && !UnmodifiableConfig.class.isAssignableFrom(type);
    }

    private static void collect(@NotNull Config fileTree, @NotNull Map<String, Object> shape, @NotNull String basePath,
                                @Nullable String ignoredKey, @NotNull List<String> unknownPaths) {
        for (UnmodifiableConfig.Entry entry : fileTree.entrySet()) {
            String key = entry.getKey();
            if (ROOT.equals(basePath) && key.equals(ignoredKey)) continue;

            String path = basePath + "." + key;
            Object expected = shape.get(key);
            if (expected == null) {
                // An entry of a map that the model no longer holds was removed by the code.
                if (!(shape instanceof Shape mapShape && mapShape.freeKeys)) unknownPaths.add(path);
                continue;
            }
            if (expected instanceof Map<?, ?> childShape) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mappedShape = (Map<String, Object>) childShape;
                collectValue(entry.getValue(), mappedShape, path, unknownPaths);
            }
        }
    }

    private static void collectValue(@Nullable Object fileValue, @NotNull Map<String, Object> shape, @NotNull String path,
                                     @NotNull List<String> unknownPaths) {
        if (fileValue instanceof Config fileConfig) {
            collect(fileConfig, shape, path, null, unknownPaths);
            return;
        }
        if (fileValue instanceof List<?> fileList) {
            // An empty merged shape means that the model removed every element on purpose.
            if (shape.isEmpty()) return;
            for (int index = 0; index < fileList.size(); index++) {
                Object item = fileList.get(index);
                if (item instanceof Config || item instanceof List<?>) {
                    collectValue(item, shape, path + "[" + index + "]", unknownPaths);
                }
            }
        }
    }
}
