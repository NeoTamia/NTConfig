package re.neotamia.config.validation

import re.neotamia.config.NTConfigWarning
import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Severity
import re.neotamia.schema.validate.ValidationReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import java.nio.file.Path as FilePath

/** The report a warning carries (data-model of spec 002, `NTConfigWarning.report` and `.kind`). */
class NTConfigWarningReportTest {
    private val file = FilePath.of("config.yml")

    @Test
    fun aNullReportBecomesTheEmptyReport() {
        val warning = NTConfigWarning(file, NTConfigWarning.Kind.UNKNOWN_KEYS, listOf("$.prot"), null, false, "message", null, null)

        assertEquals(ValidationReport.empty().anomalies(), warning.report().anomalies())
        assertEquals(true, warning.report().isSuccess)
    }

    @Test
    fun theValidationKindExists() {
        assertEquals(NTConfigWarning.Kind.VALIDATION, NTConfigWarning.Kind.valueOf("VALIDATION"))
    }

    @Test
    fun aValidationWarningKeepsItsReport() {
        val report =
            ValidationReport.of(
                listOf(
                    Anomaly
                        .builder(Path.root().key("prot"), Category.UNKNOWN_KEY)
                        .severity(Severity.WARNING)
                        .expected("one of: port")
                        .foundValue("prot")
                        .message("Unknown key \"prot\".")
                        .build(),
                ),
            )

        val warning = NTConfigWarning(file, NTConfigWarning.Kind.VALIDATION, listOf("$.prot"), null, false, "message", null, report)

        assertSame(report, warning.report())
    }
}
