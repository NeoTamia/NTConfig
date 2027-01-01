package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.schema.validate.Category
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** An explicit null on a field that refuses it, and the files the previous version loads (R21, SC-004 of spec 002). */
class ExplicitNullTest {
    @TempDir
    lateinit var tempDir: Path

    class IntModel {
        var port: Int = 25565
    }

    @Test
    fun anExplicitNullTellsHowToUseTheDefault() {
        val file = copyFixture(tempDir, "explicit-null.yml")

        val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, NullableModel::class.java) }

        val error = exception.report().errors().single()
        assertEquals(Category.MISSING_VALUE, error.category())
        assertEquals("$.port", error.path().toString())
        assertTrue(error.message().contains("remove the key to use the default value"), error.message())
    }

    @Test
    fun aJsonNullForAnIntIsAMissingValue() {
        val file = writeFile(tempDir, "null.json", "{\"port\": null}")

        val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, IntModel::class.java) }

        assertEquals(Category.MISSING_VALUE, exception.report().errors().single().category())
    }

    @Test
    fun aNullForANullableFieldIsAccepted() {
        val file = writeFile(tempDir, "nullable.yml", "maybe:\nnothing:\nport: 1\n")
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }

        val loaded = ntConfig.load(file, NullableModel::class.java)

        assertEquals(null, loaded.maybe)
        assertEquals(null, loaded.nothing)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun anAbsentKeyIsFilledNotAnError() {
        val file = writeFile(tempDir, "absent.yml", "maybe: 7\nnothing: 3\n")
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }

        assertEquals(25565, ntConfig.load(file, NullableModel::class.java).port)
        val anomaly = warnings.single().report().anomalies().single()
        assertEquals(NTConfigCategories.DEFAULT_FILLED, anomaly.category())
        assertEquals("$.port", anomaly.path().toString())
    }

    @Test
    fun aTypoAndTheKeyItFilledNameEachOther() {
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }

        ntConfig.load(copyFixture(tempDir, "typo.yml"), Root::class.java)

        val anomalies = warnings.single().report().anomalies()
        val unknown = anomalies.single { it.category() == Category.UNKNOWN_KEY }
        val filled = anomalies.single { it.category() == NTConfigCategories.DEFAULT_FILLED }
        assertTrue(unknown.message().contains("did you mean \"port\"? if so, \"port\" took its default value 25565"), unknown.message())
        assertTrue(filled.message().contains("\"prot\" may be a typo of it"), filled.message())
    }

    @Test
    fun theFilesThePreviousVersionLoadsStillLoad() {
        for (name in listOf("valid.yml", "lenient.yml", "conversions.yml")) {
            validationNtConfig().load(copyFixture(tempDir, name), Root::class.java)
        }
    }
}
