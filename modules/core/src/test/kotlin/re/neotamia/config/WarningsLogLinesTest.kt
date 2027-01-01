package re.neotamia.config

import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Severity
import re.neotamia.schema.validate.ValidationReport
import kotlin.test.Test
import kotlin.test.assertEquals
import java.nio.file.Path as FilePath

/** The default handler logs one record per anomaly of a validation warning (FR-021 of spec 002). */
class WarningsLogLinesTest {
    private val file = FilePath.of("config.yml")

    private fun warning(
        path: Path,
        category: Category,
        found: String,
    ): Anomaly =
        Anomaly
            .builder(path, category)
            .severity(Severity.WARNING)
            .expected("integer")
            .found(found)
            .message("Expected integer, found $found.")
            .build()

    @Test
    fun aValidationWarningGivesOneLinePerAnomaly() {
        val ratio = warning(Path.root().key("ratio"), Category.DECIMAL_FOR_INTEGER, "2.0")
        val prot = warning(Path.root().key("prot"), Category.UNKNOWN_KEY, "\"prot\"")
        val report = ValidationReport.of(listOf(ratio, prot))
        val validation = NTConfigWarning(file, NTConfigWarning.Kind.VALIDATION, listOf("$.prot"), null, false, "message", null, report)

        val lines = Warnings.logLines(validation)

        assertEquals(
            listOf(
                "config.yml: " + ValidationReport.of(listOf(ratio)).format().trimEnd('\n'),
                "config.yml: " + ValidationReport.of(listOf(prot)).format().trimEnd('\n'),
            ),
            lines,
        )
        assertEquals("config.yml: WARNING $.ratio [decimal-for-integer] Expected integer, found 2.0.", lines[0])
    }

    @Test
    fun anotherKindGivesOneLine() {
        val unknown = NTConfigWarning(file, NTConfigWarning.Kind.UNKNOWN_KEYS, listOf("$.prot"), null, true, "Unknown keys.", null, null)

        assertEquals(listOf("Unknown keys."), Warnings.logLines(unknown))
    }
}
