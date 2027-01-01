package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.schema.validate.Path;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Pairs the values of a read tree with the declared fields of the model (research R7 of spec 002): it walks
 * the tree along the declared types, with the keys of {@link ConfigKeys} and the naming strategy of the
 * format, and the type resolution of the generator of spec B, so that it visits the paths the schema
 * describes. A model class gives its own fields, then those of its superclasses; a list, a set or an array
 * each item with its index; a map each value under its key. Only present values are visited.
 */
final class ModelValueWalker {
    private final NamingStrategy namingStrategy;
    private final Predicate<Type> adapted;

    /**
     * One value of the tree at the key of a declared field, or an item of a list or a value of a map.
     *
     * @param path  the path of the value from the root, list indices included
     * @param field the declared field of a key; null for an item of a list or a value of a map
     * @param type  the declared type of the value, its type variables resolved through the owner
     * @param value the value as read, {@code null} or {@code NullObject} for a null
     */
    record Visit(@NotNull Path path, @Nullable Field field, @NotNull Type type, @Nullable Object value) {}

    /**
     * One field of a model class with its key in the format.
     *
     * @param field the declared field
     * @param key   its key, from {@link ConfigKeys#keyOf(Field, NamingStrategy)}
     * @param type  its declared type, resolved through the type arguments of the owner
     */
    record Member(@NotNull Field field, @NotNull String key, @NotNull Type type) {}

    /**
     * @param namingStrategy the naming strategy of the format of the tree
     * @param adapted        whether a type adapter writes a type ({@code NTConfig.hasTypeAdapter}): the
     *                       value of such a type is visited but not walked into
     */
    ModelValueWalker(@NotNull NamingStrategy namingStrategy, @NotNull Predicate<Type> adapted) {
        this.namingStrategy = Objects.requireNonNull(namingStrategy, "namingStrategy");
        this.adapted = Objects.requireNonNull(adapted, "adapted");
    }

    /**
     * Visits every present value of a tree read for a model, in the order of the declared fields, each value
     * before the values it holds.
     *
     * @param model the model class
     * @param tree  the read tree
     * @return the visited values
     */
    @NotNull List<Visit> walk(@NotNull Class<?> model, @NotNull Object tree) {
        final List<Visit> visits = new ArrayList<>();
        final Descent descent = new Descent();
        descent.push(model);
        walkSection(model, tree, Path.root(), visits, descent);
        return visits;
    }

    /**
     * The fields of a model class that serde reads, with their keys: the fields of the class, then those of
     * its superclasses up to {@code Object}, as the schema of spec B lists them; a key declared again by a
     * superclass is left to the first field that declares it.
     *
     * @param type the model type, a class or a parameterized type
     * @return the fields, in order
     */
    @NotNull List<Member> members(@NotNull Type type) {
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null) return List.of();
        final Map<String, Member> members = new LinkedHashMap<>();
        Map<TypeVariable<?>, Type> bindings = SchemaTypes.bindingsOf(type);
        for (Class<?> owner = raw; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (final Field field : owner.getDeclaredFields()) {
                if (ConfigKeys.isIgnoredBySerde(field)) continue;
                final String key = ConfigKeys.keyOf(field, namingStrategy);
                members.putIfAbsent(key, new Member(field, key, SchemaTypes.resolve(field.getGenericType(), bindings)));
            }
            bindings = SchemaTypes.superclassBindings(owner, bindings);
        }
        return List.copyOf(members.values());
    }

    /**
     * Whether a value of a declared type is a section of the model whose keys are its fields: a model
     * class that no adapter writes, no scalar row maps and that is neither a map nor a collection.
     *
     * @param type the declared type
     * @return true for a model section
     */
    boolean isSection(@NotNull Type type) {
        final Class<?> raw = SchemaTypes.rawClass(type);
        return raw != null && !isAdapted(type) && SchemaTypeShapes.leafOf(raw) == null && !Map.class.isAssignableFrom(raw)
                && !Iterable.class.isAssignableFrom(raw) && !raw.isArray() && ConfigKeys.isModelType(raw);
    }

    /**
     * Whether a type adapter writes a type; an adapter that cannot answer is taken as writing it, as the
     * generator of spec B does.
     *
     * @param type the declared type
     * @return true when an adapter handles the type
     */
    boolean isAdapted(@NotNull Type type) {
        try {
            return adapted.test(type);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void walkSection(@NotNull Type type, @Nullable Object value, @NotNull Path path, @NotNull List<Visit> visits,
                             @NotNull Descent descent) {
        for (final Member member : members(type)) {
            final Object child = entry(value, member.key());
            if (child == ABSENT) continue;
            final Path childPath = path.key(member.key());
            visits.add(new Visit(childPath, member.field(), member.type(), child));
            walkValue(member.type(), child, childPath, visits, descent);
        }
    }

    private void walkValue(@NotNull Type type, @Nullable Object value, @NotNull Path path, @NotNull List<Visit> visits,
                           @NotNull Descent descent) {
        if (value == null || isAdapted(type)) return;
        final Class<?> raw = SchemaTypes.rawClass(type);
        if (raw == null || SchemaTypeShapes.leafOf(raw) != null) return;
        if (Map.class.isAssignableFrom(raw)) {
            final Type valueType = SchemaTypes.typeArgument(type, Map.class, 1);
            if (valueType == null || !isSectionValue(value)) return;
            for (final Map.Entry<String, Object> entry : entries(value).entrySet()) {
                final Path childPath = path.key(entry.getKey());
                visits.add(new Visit(childPath, null, valueType, entry.getValue()));
                walkValue(valueType, entry.getValue(), childPath, visits, descent);
            }
            return;
        }
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            final Type element = raw.isArray() ? SchemaTypes.componentType(type) : SchemaTypes.typeArgument(type, Iterable.class, 0);
            if (element == null) return;
            final List<?> items = items(value);
            for (int index = 0; index < items.size(); index++) {
                final Path childPath = path.index(index);
                visits.add(new Visit(childPath, null, element, items.get(index)));
                walkValue(element, items.get(index), childPath, visits, descent);
            }
            return;
        }
        if (!ConfigKeys.isModelType(raw) || !isSectionValue(value)) return;
        // A class met again under other type arguments is described by its raw definition in the schema of
        // spec B, its type variables unresolved: the walk follows it the same way (research R7).
        final Type walked = descent.seenWithOtherArguments(raw, type) ? raw : type;
        descent.push(walked);
        walkSection(walked, value, path, visits, descent);
        descent.pop();
    }

    /** The value of a section that is absent. */
    private static final Object ABSENT = new Object();

    private static @Nullable Object entry(@Nullable Object section, @NotNull String key) {
        if (section instanceof UnmodifiableConfig config) {
            final List<String> keyPath = Collections.singletonList(key);
            return config.contains(keyPath) ? config.getRaw(keyPath) : ABSENT;
        }
        if (section instanceof Map<?, ?> map) return map.containsKey(key) ? map.get(key) : ABSENT;
        return ABSENT;
    }

    private static boolean isSectionValue(@Nullable Object value) {
        return value instanceof UnmodifiableConfig || value instanceof Map<?, ?>;
    }

    private static @NotNull Map<String, Object> entries(@NotNull Object section) {
        final Map<String, Object> entries = new LinkedHashMap<>();
        if (section instanceof UnmodifiableConfig config) {
            for (final UnmodifiableConfig.Entry entry : config.entrySet()) entries.put(entry.getKey(), entry.getRawValue());
        } else if (section instanceof Map<?, ?> map) {
            for (final Map.Entry<?, ?> entry : map.entrySet()) entries.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return entries;
    }

    private static @NotNull List<?> items(@NotNull Object value) {
        if (value instanceof List<?> list) return list;
        // A parser gives a list; a tree changed in memory (a migration step) may hold another collection.
        if (value instanceof java.util.Collection<?> collection) return new ArrayList<>(collection);
        if (value.getClass().isArray()) {
            final List<Object> items = new ArrayList<>();
            for (int index = 0; index < Array.getLength(value); index++) items.add(Array.get(value, index));
            return items;
        }
        return List.of();
    }

    /** The model types being walked, outermost first. */
    private static final class Descent {
        private final List<Type> types = new ArrayList<>();

        void push(@NotNull Type type) {
            types.add(type);
        }

        void pop() {
            types.removeLast();
        }

        /** Whether the class is already walked above under other type arguments. */
        boolean seenWithOtherArguments(@NotNull Class<?> raw, @NotNull Type type) {
            for (final Type seen : types)
                if (raw.equals(SchemaTypes.rawClass(seen)) && !seen.getTypeName().equals(type.getTypeName())) return true;
            return false;
        }
    }
}
