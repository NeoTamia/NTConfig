package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Compares the tree read from a configuration file with the tree rendered from the model and
 * collects the keys that only the file knows about.
 * <p>
 * Paths are reported in JSONPath form: {@code $.prot}, {@code $.server.prot},
 * {@code $.servers[2].nmae}, {@code $.grid[0][1].typo1}. A key that is not a plain identifier uses
 * the bracket notation, see {@link #segment(String)}: {@code $['my key']}, {@code $.server['a.b']}.
 * <p>
 * A list is compared against the merged shape of all its rendered elements, at every depth and
 * through nested lists: a key that any rendered element has somewhere is known. A section that only
 * some elements have is therefore not reported, nor are the free keys of a map built per element.
 * <p>
 * The keys declared by the model are always known, even when the render omits them: a field skipped
 * at serialization time, by {@code @SerdeSkipSerializingIf(IS_EMPTY)} for instance, still names a
 * key of the file. When the declared type of such a field is a model class, a list or a map of
 * model classes, the keys of the section are derived from that type, so a typo nested inside a
 * skipped section is still reported. The keys serde ignores on both reads and writes are not
 * declared: a {@code transient} field or a field annotated with {@code @SerdeSkip} whose condition
 * is {@code ALWAYS} is never looked at, so a file key naming it is unknown.
 * <p>
 * A list that the model renders empty was emptied on purpose: its elements are not unknown. When
 * the declared element type of the field is a model class, the keys of each element of the file are
 * still checked against that type, and a key it does not declare is reported with its index.
 * <p>
 * The keys of a {@link Map} held by the model are chosen by the code, not declared: an entry that
 * the file has and the render does not was removed on purpose and is never reported. Only the entries
 * present on both sides are explored, so a typo inside a remaining entry is still reported.
 */
final class UnknownKeyDetector {
    private static final String ROOT = "$";
    private static final Object LEAF = new Object();

    /**
     * The rules that give the key of a declared field and tell whether a declared type is written by
     * a type adapter.
     *
     * @param namingStrategy the naming strategy applied to the field names, may be null
     * @param adapted        tells whether a type adapter writes a type
     */
    private record KeyRules(@Nullable NamingStrategy namingStrategy, @NotNull Predicate<Type> adapted) {
        /**
         * Returns whether a type adapter writes the type. An adapter that fails to answer is assumed
         * to write it: its keys are then unknown, and nothing is reported against its fields.
         */
        boolean isAdapted(@Nullable Type type) {
            if (type == null) return false;
            try {
                return adapted.test(type);
            } catch (RuntimeException e) {
                return true;
            }
        }
    }

    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");

    private UnknownKeyDetector() {}

    /**
     * Returns the JSONPath segment that selects a key. A plain identifier, ASCII letters, digits,
     * underscores and hyphens not starting with a digit or a hyphen ({@code port},
     * {@code server-port}), uses the dot notation: {@code .port}. Any other key uses the bracket
     * notation with a quoted name, escaped as in RFC 9535: a single quote and a backslash take a
     * backslash, the control characters below U+0020 become {@code \b}, {@code \f}, {@code \n},
     * {@code \r}, {@code \t} or &#92;u00XX (four hexadecimal digits): {@code ['a.b']}, {@code ['my key']},
     * {@code ['it\'s']}, {@code ['line\nbreak']}.
     *
     * @param key the key
     * @return the segment, with its leading dot or bracket
     */
    static @NotNull String segment(@NotNull String key) {
        if (PLAIN_KEY.matcher(key).matches()) return "." + key;
        final StringBuilder segment = new StringBuilder(key.length() + 4).append("['");
        for (int index = 0; index < key.length(); index++) {
            final char character = key.charAt(index);
            switch (character) {
                case '\\' -> segment.append("\\\\");
                case '\'' -> segment.append("\\'");
                case '\b' -> segment.append("\\b");
                case '\f' -> segment.append("\\f");
                case '\n' -> segment.append("\\n");
                case '\r' -> segment.append("\\r");
                case '\t' -> segment.append("\\t");
                default -> {
                    if (character < 0x20) segment.append(String.format("\\u%04x", (int) character));
                    else segment.append(character);
                }
            }
        }
        return segment.append("']").toString();
    }

    /**
     * The known shape of a section: its keys, each mapped to {@link #LEAF} or to the shape of the
     * section it holds. The keys of a shape built from a {@link Map} of the model are free: a key
     * missing from it is not unknown.
     */
    private static final class Shape extends LinkedHashMap<String, Object> {
        private boolean freeKeys;
        /**
         * The shape of every entry of a map whose shape comes from its declared type, and not from
         * the render: every entry the file holds is checked against it. Null for a rendered map,
         * whose removed entries are not explored.
         */
        private @Nullable Map<String, Object> entryShape;
    }

    /**
     * Returns the paths of the keys present in {@code fileTree} but absent from {@code renderedTree}.
     * <p>
     * A type that a type adapter writes is never derived from its fields: its keys are the ones the
     * adapter writes, which only the render shows. Such a type is a leaf when the render omits it.
     *
     * @param fileTree       the tree read from the configuration file
     * @param renderedTree   the tree rendered from the model
     * @param ignoredKey     a top-level key that is never reported (the version key), may be null
     * @param model          the configuration object, used to know the keys it declares, may be null
     * @param namingStrategy the naming strategy applied to the field names, may be null
     * @param adapted        tells whether a type adapter writes a declared type
     * @return the unknown paths, empty if there is none
     */
    static @NotNull List<String> findUnknownPaths(@NotNull Config fileTree, @NotNull Config renderedTree, @Nullable String ignoredKey,
                                                   @Nullable Object model, @Nullable NamingStrategy namingStrategy,
                                                   @NotNull Predicate<Type> adapted) {
        final KeyRules rules = new KeyRules(namingStrategy, adapted);
        Map<String, Object> shape = shapeOf(renderedTree);
        if (model != null) addDeclaredKeys(shape, model, rules);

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
     * @param rules the naming strategy and the adapted types
     */
    private static void addDeclaredKeys(@NotNull Map<String, Object> shape, @NotNull Object model, @NotNull KeyRules rules) {
        Class<?> type = model.getClass();
        if (!isModelClass(type)) return;

        while (type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (isIgnoredBySerde(field)) continue;

                String key = declaredKey(field, rules.namingStrategy());
                Object shapeValue = shape.get(key);
                if (shapeValue == null) {
                    // Omitted by the render: the declared type tells what the section holds.
                    shape.put(key, declaredShape(field.getGenericType(), rules, new HashSet<>()));
                    continue;
                }
                if (!(shapeValue instanceof Map<?, ?>)) continue;

                @SuppressWarnings("unchecked")
                Map<String, Object> childShape = (Map<String, Object>) shapeValue;
                Object value = readField(field, model);
                addDeclaredKeysOfValue(childShape, value, rules);
                if (childShape.isEmpty() && isEmptyList(value) && !rules.isAdapted(field.getGenericType())) {
                    // A list rendered empty: the elements of the file are checked against the type.
                    Object elementShape = declaredShape(elementType(field.getGenericType()), rules, new HashSet<>());
                    if (elementShape instanceof Shape elementSection) mergeShape((Shape) childShape, elementSection);
                }
            }
            type = type.getSuperclass();
        }
    }

    /**
     * Builds the shape of a value from its declared type alone, for a value the render does not
     * show: a model class gives the shape of its declared keys, a collection or an array the shape
     * of its elements, a map a shape with free keys whose entries all have the shape of the declared
     * value type. Anything else, or a type already being walked (a recursive type), is a leaf.
     *
     * @param type           the declared type
     * @param rules the naming strategy and the adapted types
     * @param walking        the model classes being walked, to stop on recursive types
     * @return the shape, or {@link #LEAF}
     */
    private static @NotNull Object declaredShape(@Nullable Type type, @NotNull KeyRules rules,
                                                 @NotNull Set<Class<?>> walking) {
        Class<?> raw = rawClass(type);
        // The keys of an adapted type are the ones its adapter writes, not those of its fields.
        if (raw == null || rules.isAdapted(type)) return LEAF;
        if (Collection.class.isAssignableFrom(raw) || raw.isArray()) {
            Object elementShape = declaredShape(elementType(type), rules, walking);
            // A list of scalars is not explored.
            return elementShape instanceof Shape ? elementShape : LEAF;
        }
        if (Map.class.isAssignableFrom(raw)) {
            Shape mapShape = new Shape();
            mapShape.freeKeys = true;
            Type valueType = type instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length == 2
                    ? parameterized.getActualTypeArguments()[1]
                    : null;
            if (declaredShape(valueType, rules, walking) instanceof Shape entryShape) mapShape.entryShape = entryShape;
            return mapShape;
        }
        if (!isDeclaredModelClass(raw) || !walking.add(raw)) return LEAF;

        Shape shape = new Shape();
        for (Class<?> current = raw; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (isIgnoredBySerde(field)) continue;
                shape.putIfAbsent(declaredKey(field, rules.namingStrategy()), declaredShape(field.getGenericType(), rules, walking));
            }
        }
        walking.remove(raw);
        return shape;
    }

    /**
     * Returns the declared type of the elements of a collection or an array type.
     *
     * @param type the collection or array type
     * @return the element type, or null when it is unknown
     */
    private static @Nullable Type elementType(@Nullable Type type) {
        if (type instanceof Class<?> clazz) return clazz.isArray() ? clazz.getComponentType() : null;
        if (type instanceof GenericArrayType arrayType) return arrayType.getGenericComponentType();
        if (type instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length == 1)
            return parameterized.getActualTypeArguments()[0];
        return null;
    }

    /**
     * Returns the class behind a declared type: the raw type of a parameterized type, the upper
     * bound of a wildcard or of a type variable.
     *
     * @param type the declared type
     * @return the class, or null when there is none
     */
    private static @Nullable Class<?> rawClass(@Nullable Type type) {
        if (type instanceof Class<?> clazz) return clazz;
        if (type instanceof ParameterizedType parameterized) return rawClass(parameterized.getRawType());
        if (type instanceof GenericArrayType arrayType) {
            Class<?> component = rawClass(arrayType.getGenericComponentType());
            return component != null ? component.arrayType() : null;
        }
        if (type instanceof WildcardType wildcard) return rawClass(wildcard.getUpperBounds()[0]);
        if (type instanceof TypeVariable<?> variable) return rawClass(variable.getBounds()[0]);
        return null;
    }

    private static boolean isEmptyList(@Nullable Object value) {
        if (value instanceof Collection<?> collection) return collection.isEmpty();
        return value != null && value.getClass().isArray() && Array.getLength(value) == 0;
    }

    private static void mergeShape(@NotNull Shape target, @NotNull Shape source) {
        mergeInto(target, source);
        if (source.freeKeys) target.freeKeys = true;
        if (target.entryShape == null) target.entryShape = source.entryShape;
    }

    /**
     * Adds the keys declared by the elements of a value to the shape of every section it can
     * produce. The keys of the values of a map belong to each entry of the map, not to the map
     * itself, so they are added to the shape of every entry; the keys of the map itself are free.
     *
     * @param shape          the shape of the sections the value renders
     * @param value          the value of a model field
     * @param rules the naming strategy and the adapted types
     */
    private static void addDeclaredKeysOfValue(@NotNull Map<String, Object> shape, @Nullable Object value,
                                               @NotNull KeyRules rules) {
        if (value == null) return;
        if (value instanceof Map<?, ?> map) {
            if (shape instanceof Shape mapShape) mapShape.freeKeys = true;
            for (Object item : map.values()) {
                for (Object entryShape : new ArrayList<>(shape.values())) {
                    if (entryShape instanceof Map<?, ?> entry) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> mappedEntry = (Map<String, Object>) entry;
                        addDeclaredKeysOfValue(mappedEntry, item, rules);
                    }
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) addDeclaredKeysOfValue(shape, item, rules);
            return;
        }
        addDeclaredKeys(shape, value, rules);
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

    /**
     * Returns whether a declared type, with no value to look at, is a model class: a concrete class
     * that is not part of the JDK or of the Kotlin library. An interface or an abstract class may be
     * implemented by classes declaring other keys, so its keys are not derived.
     *
     * @param type the declared type
     * @return true if the keys of the type can be derived from its fields
     */
    private static boolean isDeclaredModelClass(@NotNull Class<?> type) {
        return isModelClass(type) && !type.isInterface() && !Modifier.isAbstract(type.getModifiers())
                && !type.getName().startsWith("kotlin.");
    }

    private static void collect(@NotNull Config fileTree, @NotNull Map<String, Object> shape, @NotNull String basePath,
                                @Nullable String ignoredKey, @NotNull List<String> unknownPaths) {
        for (UnmodifiableConfig.Entry entry : fileTree.entrySet()) {
            String key = entry.getKey();
            if (ROOT.equals(basePath) && key.equals(ignoredKey)) continue;

            String path = basePath + segment(key);
            Object expected = shape.get(key);
            if (expected == null && shape instanceof Shape mapShape && mapShape.freeKeys) {
                // An entry of a rendered map that the model no longer holds was removed by the code;
                // the entries of a map known by its type only are checked against that type.
                if (mapShape.entryShape != null) collectValue(entry.getValue(), mapShape.entryShape, path, unknownPaths);
                continue;
            }
            if (expected == null) {
                unknownPaths.add(path);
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
