package re.neotamia.config;

import org.jetbrains.annotations.NotNull;

/**
 * Receives the warnings of an {@link NTConfig} instance: unknown keys, unreadable files, failed
 * migration hooks.
 * <p>
 * Without a handler of its own, an instance logs every warning with {@link System.Logger} at
 * {@link System.Logger.Level#WARNING WARNING}, see {@link #logging()}. Set a handler with
 * {@link NTConfig#setWarningHandler(NTConfigWarningHandler)} to route the warnings to your own
 * logging framework or user interface.
 * <p>
 * An exception thrown by the handler never makes the operation fail: it is caught and logged with
 * {@link System.Logger}, and the save, load or migration goes on.
 *
 * @see NTConfig#setWarningHandler(NTConfigWarningHandler)
 */
@FunctionalInterface
public interface NTConfigWarningHandler {
    /**
     * Receives one warning.
     *
     * @param warning the warning, never null
     */
    void onWarning(@NotNull NTConfigWarning warning);

    /**
     * Returns the default handler, which logs every warning with the {@link System.Logger} named
     * {@code re.neotamia.config}, at {@link System.Logger.Level#WARNING WARNING}, with its cause.
     *
     * @return the logging handler
     */
    static @NotNull NTConfigWarningHandler logging() {
        return Warnings.LOGGING;
    }

    /**
     * Delivers a warning to a handler. An exception thrown by the handler is caught and logged with
     * {@link System.Logger}: it never reaches the caller. Only a {@link VirtualMachineError} goes
     * through.
     *
     * @param handler the handler to notify
     * @param warning the warning to deliver
     */
    static void deliver(@NotNull NTConfigWarningHandler handler, @NotNull NTConfigWarning warning) {
        Warnings.deliver(handler, warning);
    }
}
