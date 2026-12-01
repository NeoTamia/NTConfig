package re.neotamia.config.format;

import org.jetbrains.annotations.NotNull;
import re.neotamia.config.NTConfig;

import java.util.ServiceLoader;

/**
 * Utility to load and register available format modules via {@link ServiceLoader}.
 */
public final class FormatModules {
    /**
     * Utility class.
     */
    private FormatModules() {}

    /**
     * Registers all format modules visible from NTConfig's own class loader.
     * <p>
     * Discovery does not depend on the thread context class loader: plugin and mod loaders often run
     * plugin code with a context class loader that cannot see the plugin's own JAR, which would make
     * discovery silently find nothing. Use {@link #registerAvailable(NTConfig, ClassLoader)} to search
     * another class loader.
     *
     * @param config the NTConfig instance to register on
     */
    public static void registerAvailable(@NotNull NTConfig config) {
        registerAvailable(config, FormatModule.class.getClassLoader());
    }

    /**
     * Registers all format modules visible from the given class loader.
     *
     * @param config      the NTConfig instance to register on
     * @param classLoader the class loader used to find {@link FormatModule} providers
     */
    public static void registerAvailable(@NotNull NTConfig config, @NotNull ClassLoader classLoader) {
        final ServiceLoader<FormatModule> loader = ServiceLoader.load(FormatModule.class, classLoader);
        for (final FormatModule module : loader) {
            module.register(config);
        }
    }
}
