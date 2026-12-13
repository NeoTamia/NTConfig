package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.ObjectDeserializerBuilder;
import re.neotamia.nightconfig.core.serde.ObjectSerializerBuilder;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.TypeAdapter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The conversion contexts of an {@link NTConfig}, one per naming strategy in use, so that a
 * strategy is never switched on a serializer that another thread may be using.
 */
sealed interface SerdeContexts {
    /**
     * Returns the context that converts with a naming strategy.
     *
     * @param namingStrategy the naming strategy
     * @return the context, the same instance on every call for the same strategy
     */
    @NotNull SerdeContext contextFor(@NotNull NamingStrategy namingStrategy);

    /**
     * Registers a type adapter on every context, those already created and those to come.
     *
     * @param adapter the adapter
     */
    void registerTypeAdapter(@NotNull TypeAdapter<?, ?> adapter);

    /**
     * Returns whether a context can be made for any naming strategy. When false, a single context
     * serves every file and its strategy is the default one.
     *
     * @return true if each naming strategy gets its own context
     */
    boolean derivesPerStrategy();

    /**
     * Applies a new default naming strategy. Only a single, fixed context has something to do: its
     * serializer and deserializer switch to the strategy.
     *
     * @param namingStrategy the new default strategy
     */
    void defaultNamingStrategyChanged(@NotNull NamingStrategy namingStrategy);

    /**
     * Contexts built from the builders given to NTConfig, one per naming strategy, built once and
     * kept.
     * <p>
     * night-config builds every serializer of a builder on the builder's own lists of providers,
     * shared and not copied, and the same for the deserializers: an adapter added to the builders
     * is seen by every context already built from them and by those built later. A type adapter is
     * therefore registered once, on the builders, and the contexts stay the same instances.
     * {@code NamingStrategyPerFormatTest} checks that an adapter registered after a context was
     * built applies to it.
     */
    final class Derived implements SerdeContexts {
        private final ObjectSerializerBuilder serializerBuilder;
        private final ObjectDeserializerBuilder deserializerBuilder;
        private final Map<NamingStrategy, SerdeContext> contexts = new ConcurrentHashMap<>();

        Derived(@NotNull ObjectSerializerBuilder serializerBuilder, @NotNull ObjectDeserializerBuilder deserializerBuilder) {
            this.serializerBuilder = serializerBuilder;
            this.deserializerBuilder = deserializerBuilder;
        }

        @Override
        public @NotNull SerdeContext contextFor(@NotNull NamingStrategy namingStrategy) {
            final SerdeContext existing = contexts.get(namingStrategy);
            if (existing != null) return existing;
            // The builders are shared: they are switched and built under a lock, never while another
            // context is built from them.
            synchronized (this) {
                return contexts.computeIfAbsent(namingStrategy, strategy -> new SerdeContext(
                        serializerBuilder.withNamingStrategy(strategy).build(),
                        deserializerBuilder.withNamingStrategy(strategy).build()));
            }
        }

        @Override
        public synchronized void registerTypeAdapter(@NotNull TypeAdapter<?, ?> adapter) {
            serializerBuilder.withTypeAdapter(adapter);
            deserializerBuilder.withTypeAdapter(adapter);
        }

        @Override
        public boolean derivesPerStrategy() {
            return true;
        }

        @Override
        public void defaultNamingStrategyChanged(@NotNull NamingStrategy namingStrategy) {
            // Each strategy has its own context: nothing to switch.
        }
    }

    /**
     * A single context given to NTConfig, used as it is for every file. NTConfig cannot copy the
     * serializer and the deserializer it holds, so its naming strategy is the default one.
     *
     * @param context the context
     */
    record Fixed(@NotNull SerdeContext context) implements SerdeContexts {
        @Override
        public @NotNull SerdeContext contextFor(@NotNull NamingStrategy namingStrategy) {
            return context;
        }

        @Override
        public void registerTypeAdapter(@NotNull TypeAdapter<?, ?> adapter) {
            context.registerTypeAdapter(adapter);
        }

        @Override
        public boolean derivesPerStrategy() {
            return false;
        }

        @Override
        public void defaultNamingStrategyChanged(@NotNull NamingStrategy namingStrategy) {
            context.getSerializer().setNamingStrategy(namingStrategy);
            context.getDeserializer().setNamingStrategy(namingStrategy);
        }
    }
}
