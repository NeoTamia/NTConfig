package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.nio.file.Path
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The conversions NTConfig checks beside the schema (FR-010, FR-011, FR-014, R8 of spec 002). */
class ImplicitConversionTest {
    @TempDir
    lateinit var tempDir: Path

    /** A date-time the fork reads from a TOML native value, never from a text. */
    class TemporalModel {
        var moment: OffsetDateTime = OffsetDateTime.of(2026, 12, 30, 10, 0, 0, 0, ZoneOffset.UTC)
    }

    /** `valid.yml` with the line of [key] replaced by `key: value`. */
    private fun yamlWith(
        key: String,
        value: String,
    ): Path {
        val text = fixture("valid.yml").lines().joinToString("\n") { if (it.startsWith("$key:")) "$key: $value" else it }
        return writeFile(tempDir, "$key.yml", text)
    }

    private fun warningsOf(file: Path): List<Anomaly> {
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig()
        ntConfig.setWarningHandler { warnings.add(it) }
        ntConfig.load(file, Root::class.java)
        return warnings.flatMap { it.report().anomalies() }
    }

    private fun errorsOf(
        file: Path,
        strict: Boolean = false,
    ): List<Anomaly> {
        val ntConfig = validationNtConfig().also { it.setStrictMode(strict) }
        return assertFailsWith<NTConfigValidationException> { ntConfig.load(file, Root::class.java) }.report().errors()
    }

    @Test
    fun aWholeDecimalForAnIntegerIsAWarningAndLoads() {
        val file = yamlWith("ratio", "2.0")

        val anomaly = warningsOf(file).single()

        assertEquals(Category.DECIMAL_FOR_INTEGER, anomaly.category())
        assertEquals(2, validationNtConfig().load(file, Root::class.java).ratio)
    }

    @Test
    fun anIntegerADoubleCannotHoldExactlyIsAWarningAndLoads() {
        val file = yamlWith("precise", "9007199254740993")

        val anomaly = warningsOf(file).single()

        assertEquals(NTConfigCategories.PRECISION_LOSS, anomaly.category())
        assertEquals(Severity.WARNING, anomaly.severity())
        assertEquals("$.precise", anomaly.path().toString())
        assertEquals("9007199254740993", anomaly.found())
        assertEquals(9007199254740992.0, validationNtConfig().load(file, Root::class.java).precise)
    }

    @Test
    fun aYamlIntegerBeyondSixtyFourBitsIsAnErrorInBothModes() {
        val cases = listOf("9223372036854775808" to "9223372036854775808", "18446744073709551617" to "18446744073709551617", "1" + "0".repeat(400) to "<integer of 1329 bits>")
        for ((value, found) in cases) {
            for (strict in listOf(false, true)) {
                val error = errorsOf(yamlWith("precise", value), strict).single()
                assertEquals(NTConfigCategories.PRECISION_LOSS, error.category(), value)
                assertEquals(Severity.ERROR, error.severity(), value)
                assertEquals("$.precise", error.path().toString(), value)
                assertEquals(found, error.found(), value)
            }
        }
    }

    @Test
    fun jsonAndTomlWrapHugeIntegersKnownNightConfigGap() {
        // A known gap of the night-config parsers (research R8, plan open point 6): JSON and TOML read an
        // integer beyond 64 bits wrapped, so NTConfig cannot see it. Pinned so that a fix of night-config shows.
        val json = writeFile(tempDir, "huge.json", fixture("valid.json").replace("\"precise\": 1.5", "\"precise\": 18446744073709551617"))
        val toml = writeFile(tempDir, "huge.toml", fixture("valid.toml").replace("precise = 1.5", "precise = 18446744073709551617"))
        for (file in listOf(json, toml)) {
            val warnings = mutableListOf<NTConfigWarning>()
            val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }

            assertEquals(1.0, ntConfig.load(file, Root::class.java).precise, file.toString())
            assertTrue(warnings.isEmpty(), warnings.toString())
        }
    }

    /** A boxed float: the fork refuses a lossy integer there, while a primitive float takes it rounded. */
    class BoxedFloatModel {
        var small: Float? = 0.5f
    }

    @Test
    fun anIntegerAPrimitiveFloatRoundsIsAWarningAndLoads() {
        val file = yamlWith("small", "16777217")

        val anomaly = warningsOf(file).single()

        assertEquals(NTConfigCategories.PRECISION_LOSS, anomaly.category())
        assertEquals(Severity.WARNING, anomaly.severity())
        assertEquals("$.small", anomaly.path().toString())
        assertEquals("number exactly representable as a float", anomaly.expected())
        assertEquals(16777216f, validationNtConfig().load(file, Root::class.java).small)
    }

    @Test
    fun anIntegerABoxedFloatCannotHoldIsAnError() {
        val file = writeFile(tempDir, "boxed.yml", "small: 16777217\n")

        val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, BoxedFloatModel::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.PRECISION_LOSS, error.category())
        assertEquals(Severity.ERROR, error.severity())
        assertEquals("$.small", error.path().toString())
    }

    @Test
    fun aDecimalAFloatCannotHoldIsAnError() {
        val error = errorsOf(yamlWith("small", "0.1")).single()

        assertEquals(NTConfigCategories.PRECISION_LOSS, error.category())
        assertEquals(Severity.ERROR, error.severity())
    }

    @Test
    fun nonFiniteNumbersLoadWhereTheForkReadsThem() {
        for ((key, value) in listOf("precise" to ".nan", "precise" to ".inf", "precise" to "-.inf", "small" to ".inf")) {
            val loaded = validationNtConfig().load(yamlWith(key, value), Root::class.java)
            assertTrue(if (key == "precise") !loaded.precise.isFinite() else !loaded.small.isFinite(), "$key: $value")
            assertTrue(warningsOf(yamlWith(key, value)).isEmpty(), "$key: $value")
        }
    }

    @Test
    fun aNanForAFloatOrAnIntegerIsAWrongType() {
        for (key in listOf("small", "port")) {
            val error = errorsOf(yamlWith(key, ".nan")).single()
            assertEquals(Category.WRONG_TYPE, error.category(), key)
            assertEquals("$.$key", error.path().toString())
        }
    }

    @Test
    fun anArbitraryPrecisionIntegerAcceptsATextAndANumber() {
        assertTrue(warningsOf(yamlWith("big", "\"123456789012345678901234567890\"")).isEmpty())
        assertTrue(warningsOf(yamlWith("big", "12")).isEmpty())
        assertEquals(Category.NO_ALTERNATIVE_MATCHES, errorsOf(yamlWith("big", "\"abc\"")).single().category())
    }

    @Test
    fun aMalformedDateIsAnInvalidFormat() {
        val error = errorsOf(yamlWith("day", "\"2026-13-01\"")).single()

        assertEquals(Category.INVALID_FORMAT, error.category())
        assertEquals("$.day", error.path().toString())
    }

    @Test
    fun aTextThePlatformRefusesForAPathIsAnInvalidFormat() {
        val error = errorsOf(yamlWith("path", "\"a\\u0000b\"")).single()

        assertEquals(Category.INVALID_FORMAT, error.category())
        assertEquals("$.path", error.path().toString())
        assertEquals("Path text", error.expected())
    }

    @Test
    fun aMalformedUriIsAnInvalidFormat() {
        val error = errorsOf(yamlWith("uri", "\"a b\"")).single()

        assertEquals(Category.INVALID_FORMAT, error.category())
        assertEquals("URI text", error.expected())
    }

    @Test
    fun aMalformedAddressIsReportedByTheSchemaOnly() {
        val error = errorsOf(yamlWith("url", "\"https://example.com/a b\"")).single()

        assertEquals(Category.INVALID_FORMAT, error.category())
        assertEquals("$.url", error.path().toString())
        assertTrue(error.expected() != "URL text", error.expected())
    }

    @Test
    fun anAbsoluteUriTheAddressClassRefusesIsReportedByTheProbe() {
        val error = errorsOf(yamlWith("url", "\"foo:bar\"")).single()

        assertEquals(Category.INVALID_FORMAT, error.category())
        assertEquals("URL text", error.expected())
    }

    @Test
    fun aTextForATypeTheForkCannotReadFromATextIsAModelError() {
        val file = writeFile(tempDir, "moment.yml", "moment: \"2026-12-30T10:00:00Z\"\n")

        val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, TemporalModel::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$.moment", error.path().toString())
        assertTrue(error.message().contains("type adapter"), error.message())
    }

    @Test
    fun aTomlNativeDateTimeAndDateLoad() {
        val moment = writeFile(tempDir, "moment.toml", "moment = 2026-12-30T10:00:00Z\n")
        assertEquals(2026, validationNtConfig().load(moment, TemporalModel::class.java).moment.year)

        val day = writeFile(tempDir, "day.toml", fixture("valid.toml").replace("day = \"2026-01-01\"", "day = 2026-02-03"))
        val warnings = mutableListOf<NTConfigWarning>()
        val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }
        assertEquals(3, ntConfig.load(day, Root::class.java).day.dayOfMonth)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }
}
