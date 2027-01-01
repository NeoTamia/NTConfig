package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Resolves the declared types of the fields of a model through the type arguments of its owner
 * (data-model "Field occurrence", declared type): {@code Holder<String>} gives its field {@code T value}
 * the type {@code String}. A wildcard with an upper bound other than {@code Object} resolves to that bound
 * ({@code ? extends B} holds B values; Kotlin writes it for the covariant arguments of a field type); a type
 * variable with no binding, {@code ?} and {@code ? super X} stay as they are.
 */
final class SchemaTypes {
    private SchemaTypes() {}

    /** The bindings of no type variable. */
    static final Map<TypeVariable<?>, Type> NONE = Map.of();

    /**
     * The bindings of the type parameters of a resolved type.
     *
     * @param type a class or a parameterized type, already resolved
     * @return the type variables of its raw class, bound to its arguments; empty for a class
     */
    static @NotNull Map<TypeVariable<?>, Type> bindingsOf(@NotNull Type type) {
        if (!(type instanceof ParameterizedType parameterized) || !(parameterized.getRawType() instanceof Class<?> raw)) return NONE;
        final TypeVariable<?>[] parameters = raw.getTypeParameters();
        final Type[] arguments = parameterized.getActualTypeArguments();
        final Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        for (int i = 0; i < parameters.length && i < arguments.length; i++) bindings.put(parameters[i], arguments[i]);
        return bindings;
    }

    /**
     * The bindings of the superclass of {@code type}, resolved through the bindings of {@code type}.
     *
     * @param type     the class whose superclass is walked
     * @param bindings the bindings of {@code type}
     * @return the bindings of the superclass
     */
    static @NotNull Map<TypeVariable<?>, Type> superclassBindings(@NotNull Class<?> type, @NotNull Map<TypeVariable<?>, Type> bindings) {
        final Type superclass = type.getGenericSuperclass();
        return superclass == null ? NONE : bindingsOf(resolve(superclass, bindings));
    }

    /**
     * Substitutes the bound type variables of a type.
     *
     * @param type     the declared type
     * @param bindings the bindings of its owner
     * @return the resolved type; a class when nothing is generic
     */
    static @NotNull Type resolve(@NotNull Type type, @NotNull Map<TypeVariable<?>, Type> bindings) {
        if (type instanceof Class<?>) return type;
        if (type instanceof TypeVariable<?> variable) return bindings.getOrDefault(variable, variable);
        if (type instanceof ParameterizedType parameterized) {
            final Type[] arguments = parameterized.getActualTypeArguments().clone();
            for (int i = 0; i < arguments.length; i++) arguments[i] = resolve(arguments[i], bindings);
            final Type owner = parameterized.getOwnerType() == null ? null : resolve(parameterized.getOwnerType(), bindings);
            return new Parameterized((Class<?>) parameterized.getRawType(), arguments, owner);
        }
        if (type instanceof GenericArrayType array) {
            final Type component = resolve(array.getGenericComponentType(), bindings);
            if (component instanceof Class<?> componentClass) return Array.newInstance(componentClass, 0).getClass();
            return new GenericArray(component);
        }
        if (type instanceof WildcardType wildcard && wildcard.getLowerBounds().length == 0 && wildcard.getUpperBounds().length == 1
                && wildcard.getUpperBounds()[0] != Object.class)
            // `? extends B`, which Kotlin writes for the covariant arguments of a field type
            // (`List<List<Int>>` is `List<? extends List<Integer>>`): the values are B.
            return resolve(wildcard.getUpperBounds()[0], bindings);
        return type;
    }

    /**
     * The class of a type.
     *
     * @param type a resolved type
     * @return its class, or null for a type variable or a wildcard
     */
    static @Nullable Class<?> rawClass(@NotNull Type type) {
        if (type instanceof Class<?> cls) return cls;
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) return raw;
        if (type instanceof GenericArrayType array) {
            final Class<?> component = rawClass(array.getGenericComponentType());
            return component == null ? null : Array.newInstance(component, 0).getClass();
        }
        return null;
    }

    /**
     * The type argument a resolved type gives to a type parameter of one of its supertypes:
     * {@code typeArgument(List<String>, Iterable.class, 0)} is {@code String}.
     *
     * @param type   the resolved type
     * @param target the generic supertype, a class or an interface
     * @param index  the index of the type parameter of {@code target}
     * @return the argument, resolved as far as the declarations allow, or null when {@code type} does not
     *         give one (a raw type)
     */
    static @Nullable Type typeArgument(@NotNull Type type, @NotNull Class<?> target, int index) {
        final Class<?> raw = rawClass(type);
        if (raw == null || !target.isAssignableFrom(raw)) return null;
        if (raw == target) {
            if (!(type instanceof ParameterizedType parameterized)) return null;
            final Type[] arguments = parameterized.getActualTypeArguments();
            return index < arguments.length ? arguments[index] : null;
        }
        final Map<TypeVariable<?>, Type> bindings = bindingsOf(type);
        if (raw.getTypeParameters().length > 0 && bindings.isEmpty()) return null;
        final Type superclass = raw.getGenericSuperclass();
        if (superclass != null) {
            final Type found = typeArgument(resolve(superclass, bindings), target, index);
            if (found != null) return found;
        }
        for (final Type implemented : raw.getGenericInterfaces()) {
            final Type found = typeArgument(resolve(implemented, bindings), target, index);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * The type of the items of an array.
     *
     * @param type a resolved array type
     * @return the component type
     */
    static @NotNull Type componentType(@NotNull Type type) {
        if (type instanceof GenericArrayType array) return array.getGenericComponentType();
        return ((Class<?>) type).getComponentType();
    }

    /**
     * Returns whether a resolved type still holds a type variable or a wildcard.
     *
     * @param type the resolved type
     * @return true when a part of it is unresolved
     */
    static boolean isUnresolved(@NotNull Type type) {
        if (type instanceof TypeVariable<?> || type instanceof WildcardType) return true;
        if (type instanceof ParameterizedType parameterized) return Arrays.stream(parameterized.getActualTypeArguments()).anyMatch(SchemaTypes::isUnresolved);
        if (type instanceof GenericArrayType array) return isUnresolved(array.getGenericComponentType());
        return false;
    }

    /** A parameterized type with resolved arguments; equal to any {@link ParameterizedType} of the same parts. */
    private record Parameterized(@NotNull Class<?> raw, @NotNull Type[] arguments, @Nullable Type owner) implements ParameterizedType {
        @Override
        public Type @NotNull [] getActualTypeArguments() {
            return arguments.clone();
        }

        @Override
        public @NotNull Type getRawType() {
            return raw;
        }

        @Override
        public @Nullable Type getOwnerType() {
            return owner;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ParameterizedType that && raw.equals(that.getRawType()) && Objects.equals(owner, that.getOwnerType())
                    && Arrays.equals(arguments, that.getActualTypeArguments());
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(arguments) ^ Objects.hashCode(owner) ^ raw.hashCode();
        }

        @Override
        public @NotNull String getTypeName() {
            final StringJoiner joiner = new StringJoiner(", ", raw.getName() + "<", ">");
            for (final Type argument : arguments) joiner.add(argument.getTypeName());
            return joiner.toString();
        }

        @Override
        public String toString() {
            return getTypeName();
        }
    }

    /** An array of a type that is not a class. */
    private record GenericArray(@NotNull Type component) implements GenericArrayType {
        @Override
        public @NotNull Type getGenericComponentType() {
            return component;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof GenericArrayType that && component.equals(that.getGenericComponentType());
        }

        @Override
        public int hashCode() {
            return component.hashCode();
        }

        @Override
        public @NotNull String getTypeName() {
            return component.getTypeName() + "[]";
        }

        @Override
        public String toString() {
            return getTypeName();
        }
    }
}
