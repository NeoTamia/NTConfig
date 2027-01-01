package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.schema.validate.ValidationReport;

import java.io.NotSerializableException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.nio.file.Path;
import java.util.Objects;

/**
 * A load or a validation refused a file, or a save refused the object to write: {@link #report()} holds
 * every anomaly, and {@link #operation()} tells which. Nothing was deserialized into an object of the
 * caller, and nothing was written.
 * <p>
 * The message is one header line naming the file and the number of errors, then the lines of
 * {@link ValidationReport#format()}, one per anomaly, warnings included.
 * <p>
 * It is not serializable: its report and its file are not, and a copy without them would break the
 * non-null contract of {@link #report()} and {@link #file()}. Serializing it throws a
 * {@link NotSerializableException}; log its message instead.
 */
public final class NTConfigValidationException extends NTConfigException {
    /** What was refused. */
    public enum Operation {
        /** A load or a validate refused the content of the file. */
        LOAD,
        /** A save refused the object to write; the file was not written. */
        SAVE
    }

    private final transient Path file;
    private final transient ValidationReport report;
    private final Operation operation;

    /**
     * Builds the exception of a refused file or object.
     *
     * @param file      the refused file ({@link Operation#LOAD}), or the file the refused object was to be
     *                  written to ({@link Operation#SAVE})
     * @param report    the complete report, which holds at least one error
     * @param operation what was refused
     */
    public NTConfigValidationException(@NotNull Path file, @NotNull ValidationReport report, @NotNull Operation operation) {
        super(message(Objects.requireNonNull(file, "file"), Objects.requireNonNull(report, "report"),
                Objects.requireNonNull(operation, "operation")));
        this.file = file;
        this.report = report;
        this.operation = operation;
    }

    @Serial
    private void writeObject(@NotNull ObjectOutputStream out) throws NotSerializableException {
        throw new NotSerializableException(NTConfigValidationException.class.getName() + ": its report is not serializable");
    }

    @Serial
    private void readObject(@NotNull ObjectInputStream in) throws NotSerializableException {
        throw new NotSerializableException(NTConfigValidationException.class.getName() + ": its report is not serializable");
    }

    private static @NotNull String message(@NotNull Path file, @NotNull ValidationReport report, @NotNull Operation operation) {
        final int errors = report.errors().size();
        final String header = operation == Operation.LOAD
                ? file + " is not a valid configuration: " + errors + " error(s)"
                : "The object to save to " + file + " is not valid: " + errors + " error(s); nothing was written";
        return header + "\n" + report.format();
    }

    /**
     * Returns the refused file, or the file the refused object was to be written to.
     *
     * @return the file
     */
    public @NotNull Path file() {
        return file;
    }

    /**
     * Returns the complete report; {@link ValidationReport#isSuccess()} is false.
     *
     * @return the report
     */
    public @NotNull ValidationReport report() {
        return report;
    }

    /**
     * Returns what was refused: the content of a file, or an object to save.
     *
     * @return the operation
     */
    public @NotNull Operation operation() {
        return operation;
    }
}
