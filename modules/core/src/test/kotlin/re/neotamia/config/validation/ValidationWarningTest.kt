package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigWarning
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The warnings of a load reach the receiver once, as one report (US2 of spec 002). */
class ValidationWarningTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun theWarningsOfALoadArriveAsOneValidationWarning() {
        val file = copyFixture(tempDir, "lenient.yml")
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig()
        ntConfig.setWarningHandler { warnings.add(it) }

        val root = ntConfig.load(file, Root::class.java)

        assertEquals(2, root.ratio)
        val warning = warnings.single()
        assertEquals(NTConfigWarning.Kind.VALIDATION, warning.kind())
        assertEquals(file, warning.file())
        val anomalies = warning.report().anomalies()
        assertEquals(listOf("$.ratio", "$.prot"), anomalies.map { it.path().toString() })
        assertEquals(listOf(Category.DECIMAL_FOR_INTEGER, Category.UNKNOWN_KEY), anomalies.map { it.category() })
        assertTrue(anomalies.all { it.severity() == Severity.WARNING })
        assertEquals(listOf("$.prot"), warning.unknownKeys())
        assertFalse(warning.removing())
        assertNull(warning.backupPath())
        assertTrue(warnings.none { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS })
        assertEquals(fixture("lenient.yml"), Files.readString(file))
    }

    @Test
    fun aLoadIntoAnInstanceSendsTheSameWarning() {
        val file = copyFixture(tempDir, "lenient.yml")
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig()
        ntConfig.setWarningHandler { warnings.add(it) }

        ntConfig.load(file, Root())

        assertEquals(listOf(NTConfigWarning.Kind.VALIDATION), warnings.map { it.kind() })
        assertEquals(2, warnings.single().report().anomalies().size)
    }

    @Test
    fun aValidFileGivesNoWarning() {
        val file = copyFixture(tempDir, "valid.yml")
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig()
        ntConfig.setWarningHandler { warnings.add(it) }

        ntConfig.load(file, Root::class.java)

        assertEquals(listOf(), warnings)
    }

    @Test
    fun aHandlerThatThrowsDoesNotFailTheLoad() {
        val file = copyFixture(tempDir, "lenient.yml")
        val ntConfig = validationNtConfig()
        ntConfig.setWarningHandler { throw IllegalStateException("handler failure") }

        val root = ntConfig.load(file, Root::class.java)

        assertEquals(2, root.ratio)
    }
}
