package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.ValidationReport;

import java.util.ArrayList;
import java.util.List;

/**
 * The default warning handler and the guarded delivery of warnings.
 */
final class Warnings {
    private static final System.Logger LOGGER = System.getLogger("re.neotamia.config");

    /**
     * Logs every warning at {@code WARNING}, with its cause; a {@code VALIDATION} warning as one record per
     * anomaly of its report.
     */
    static final NTConfigWarningHandler LOGGING = Warnings::log;

    private Warnings() {}

    private static void log(@NotNull NTConfigWarning warning) {
        final List<String> lines = logLines(warning);
        if (lines.size() == 1 && warning.cause() != null) LOGGER.log(System.Logger.Level.WARNING, lines.getFirst(), warning.cause());
        else for (final String line : lines) LOGGER.log(System.Logger.Level.WARNING, line);
    }

    /**
     * The log records of a warning: for a {@code VALIDATION} warning, one per anomaly of its report,
     * {@code <file>: <the line of format() of that anomaly>}; for the other kinds, its message.
     *
     * @param warning the warning to log
     * @return the lines, one record each
     */
    static @NotNull List<String> logLines(@NotNull NTConfigWarning warning) {
        switch (warning.kind()) {
            case VALIDATION -> {
                final List<String> lines = new ArrayList<>();
                for (final Anomaly anomaly : warning.report().anomalies()) {
                    final String line = ValidationReport.of(List.of(anomaly)).format();
                    lines.add(warning.file() + ": " + (line.endsWith("\n") ? line.substring(0, line.length() - 1) : line));
                }
                return lines.isEmpty() ? List.of(warning.message()) : lines;
            }
            default -> {
                return List.of(warning.message());
            }
        }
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
