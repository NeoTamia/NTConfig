package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Strict mode turns the questionable content into errors (US4, FR-040, FR-041, FR-043 of spec 002). */
class StrictValidationTest {
    @TempDir
    lateinit var tempDir: Path

    private val questionable = setOf(Category.UNKNOWN_KEY, Category.DECIMAL_FOR_INTEGER, NTConfigCategories.PRECISION_LOSS)

    /** `lenient.yml` with a `precise` that a double cannot hold: an unknown key and two implicit conversions. */
    private fun questionableFile(): Path =
        writeFile(tempDir, "questionable.yml", fixture("lenient.yml").replace("precise: 1.5", "precise: 9007199254740993"))

    @Test
    fun aStrictInstanceRefusesTheImplicitConversionsAndTheUnknownKeys() {
        val file = questionableFile()
        val before = Files.readString(file)
        val ntConfig =
            validationNtConfig().also {
                it.setStrictMode(true)
                it.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
            }
        val instance = Root()

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.load(file, instance) }
        assertFalse(Files.exists(tempDir.resolve("backups")), "no backup is taken")

        assertEquals(questionable, exception.report().errors().map { it.category() }.toSet())
        assertEquals(3, exception.report().errors().size)
        assertEquals(before, Files.readString(file))
        assertEquals(Root().ratio, instance.ratio)
        assertEquals(Root().precise, instance.precise)
    }

    @Test
    fun lenientOnACallBeatsAStrictInstance() {
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig().also { it.setStrictMode(true) }
        ntConfig.setWarningHandler { warnings.add(it) }

        ntConfig.load(questionableFile(), Root::class.java, Strictness.LENIENT)

        val anomalies = warnings.single().report().anomalies()
        assertEquals(questionable, anomalies.map { it.category() }.toSet())
        assertTrue(anomalies.all { it.severity() == Severity.WARNING })
    }

    @Test
    fun strictOnACallBeatsALenientInstance() {
        assertFailsWith<NTConfigValidationException> { validationNtConfig().load(questionableFile(), Root::class.java, Strictness.STRICT) }
    }

    @Test
    fun validateFollowsTheSameRules() {
        val file = questionableFile()
        val strict = validationNtConfig().also { it.setStrictMode(true) }

        assertEquals(questionable, strict.validate(file, Root::class.java).errors().map { it.category() }.toSet())
        assertTrue(strict.validate(file, Root::class.java, Strictness.LENIENT).isSuccess)
        assertEquals(3, validationNtConfig().validate(file, Root::class.java, Strictness.STRICT).errors().size)
    }

    @Test
    fun aFilledKeyStaysAWarningInStrictMode() {
        val ntConfig = validationNtConfig().also { it.setStrictMode(true) }
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }

        ntConfig.load(copyFixture(tempDir, "missing.yml"), Root::class.java)

        assertTrue(warnings.single().report().anomalies().all { it.category() == NTConfigCategories.DEFAULT_FILLED })
    }

    @Test
    fun anUnknownKeyOfAListItemHasItsIndexAndTheKnownKeys() {
        val file = writeFile(tempDir, "items.yml", fixture("valid.yml").replace("  - host: backup\n", "  - host: backup\n    nmae: typo\n"))

        val error = validationNtConfig().validate(file, Root::class.java, Strictness.STRICT).errors().single()

        assertEquals("$.servers[1].nmae", error.path().toString())
        assertTrue(error.expected().contains("host"), error.expected())
    }

    @Test
    fun aTypoSuggestsTheClosestKey() {
        val error = validationNtConfig().validate(copyFixture(tempDir, "typo.yml"), Root::class.java, Strictness.STRICT).errors().single()

        assertEquals("$.prot", error.path().toString())
        assertTrue(error.message().contains("\"port\""), error.message())
        assertFalse(error.message().contains("remove the key"), error.message())
    }
}
