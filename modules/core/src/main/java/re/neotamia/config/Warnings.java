package re.neotamia.config;

import org.jetbrains.annotations.NotNull;

/**
 * The default warning handler and the guarded delivery of warnings.
 */
final class Warnings {
    private static final System.Logger LOGGER = System.getLogger("re.neotamia.config");

    /** Logs every warning at {@code WARNING}, with its cause. */
    static final NTConfigWarningHandler LOGGING = Warnings::log;

    private Warnings() {}

    private static void log(@NotNull NTConfigWarning warning) {
        if (warning.cause() != null) LOGGER.log(System.Logger.Level.WARNING, warning.message(), warning.cause());
        else LOGGER.log(System.Logger.Level.WARNING, warning.message());
    }

    /**
     * Delivers a warning, so that a failing handler never fails the operation that reports it,
     * especially not once the file is written.
     *
     * @param handler the handler to notify
     * @param warning the warning to deliver
     */
    static void deliver(@NotNull NTConfigWarningHandler handler, @NotNull NTConfigWarning warning) {
        try {
            handler.onWarning(warning);
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "The NTConfig warning handler failed on a " + warning.kind() + " warning for " + warning.file()
                            + ". The warning was: " + warning.message(),
                    e);
        }
    }
}
