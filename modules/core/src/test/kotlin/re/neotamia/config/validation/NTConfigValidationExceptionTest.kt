package re.neotamia.config.validation

import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigValidationException
import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Severity
import re.neotamia.schema.validate.ValidationReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import java.nio.file.Path as FilePath

/** The exception of a refused file or object, with its report (data-model of spec 002). */
class NTConfigValidationExceptionTest {
    private val file = FilePath.of("config.yml")

    private val report =
        ValidationReport.of(
            listOf(
                Anomaly
                    .builder(Path.root().key("port"), Category.WRONG_TYPE)
                    .expected("integer")
                    .foundValue("abc")
                    .message("Expected integer, found \"abc\".")
                    .build(),
                Anomaly
                    .builder(Path.root().key("difficulty"), Category.NOT_IN_ENUM)
                    .expected("one of: \"EASY\"")
                    .foundValue("easy")
                    .message("Expected one of: \"EASY\", found \"easy\".")
                    .build(),
                Anomaly
                    .builder(Path.root().key("prot"), Category.UNKNOWN_KEY)
                    .severity(Severity.WARNING)
                    .expected("one of: port")
                    .foundValue("prot")
                    .message("Unknown key \"prot\".")
                    .build(),
            ),
        )

    @Test
    fun itIsAnNTConfigException() {
        val exception = NTConfigValidationException(file, report, NTConfigValidationException.Operation.LOAD)

        assertIs<NTConfigException>(exception)
    }

    @Test
    fun itKeepsWhatItWasGiven() {
        val exception = NTConfigValidationException(file, report, NTConfigValidationException.Operation.SAVE)

        assertEquals(file, exception.file())
        assertSame(report, exception.report())
        assertEquals(NTConfigValidationException.Operation.SAVE, exception.operation())
    }

    @Test
    fun theMessageOfALoadNamesTheFileAndTheErrors() {
        val exception = NTConfigValidationException(file, report, NTConfigValidationException.Operation.LOAD)

        assertEquals("config.yml is not a valid configuration: 2 error(s)\n" + report.format(), exception.message)
    }

    @Test
    fun theMessageOfASaveSaysNothingWasWritten() {
        val exception = NTConfigValidationException(file, report, NTConfigValidationException.Operation.SAVE)

        assertEquals(
            "The object to save to config.yml is not valid: 2 error(s); nothing was written\n" + report.format(),
            exception.message,
        )
    }

    @Test
    fun itIsNotSerializableSinceItsReportIsNot() {
        val exception = NTConfigValidationException(file, report, NTConfigValidationException.Operation.LOAD)

        assertFailsWith<java.io.NotSerializableException> {
            java.io.ObjectOutputStream(java.io.ByteArrayOutputStream()).use { it.writeObject(exception) }
        }
    }
}
