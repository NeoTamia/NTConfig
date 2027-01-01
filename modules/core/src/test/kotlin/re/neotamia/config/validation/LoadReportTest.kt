package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigValidationException
import re.neotamia.schema.validate.Category
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A load reports every error of the file before deserializing anything (US1, SC-001 of spec 002). */
class LoadReportTest {
    @TempDir
    lateinit var tempDir: Path

    private fun assertThreeErrors(
        exception: NTConfigValidationException,
        extension: String,
    ) {
        // The order of the report is the order of the data: TOML writes its tables last.
        val byPath = exception.report().errors().associateBy { it.path().toString() }
        assertEquals(setOf("$.servers[2].port", "$.difficulty", "$.port"), byPath.keys, extension)
        assertEquals(3, exception.report().errors().size, extension)

        val port = byPath.getValue("$.servers[2].port")
        assertEquals(Category.WRONG_TYPE, port.category())
        assertEquals("integer", port.expected())
        assertEquals("\"abc\"", port.found())

        val difficulty = byPath.getValue("$.difficulty")
        assertEquals(Category.NOT_IN_ENUM, difficulty.category())
        for (constant in listOf("\"EASY\"", "\"NORMAL\"", "\"HARD\"")) assertTrue(difficulty.expected().contains(constant), difficulty.expected())
        assertTrue(difficulty.message().contains("\"EASY\""), difficulty.message())

        val range = byPath.getValue("$.port")
        assertEquals(Category.OUT_OF_RANGE, range.category())
        assertEquals(">= -2147483648 and <= 2147483647", range.expected())
        assertEquals(NTConfigValidationException.Operation.LOAD, exception.operation())
    }

    @Test
    fun aLoadOfAClassReportsEveryError() {
        for (extension in FORMATS) {
            val file = copyFixture(tempDir, "three-errors.$extension")

            val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, Root::class.java) }

            assertThreeErrors(exception, extension)
            assertEquals(file, exception.file())
        }
    }

    @Test
    fun aLoadIntoAnInstanceReportsEveryErrorAndLeavesItUntouched() {
        for (extension in FORMATS) {
            val file = copyFixture(tempDir, "three-errors.$extension")
            val instance = Root()

            val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, instance) }

            assertThreeErrors(exception, extension)
            val fresh = Root()
            assertEquals(fresh.servers.map { it.host to it.port }, instance.servers.map { it.host to it.port })
            assertEquals(fresh.difficulty, instance.difficulty)
            assertEquals(fresh.port, instance.port)
            assertEquals(fresh.names, instance.names)
        }
    }

    @Test
    fun aValidFileLoads() {
        for (extension in FORMATS) {
            val file = copyFixture(tempDir, "valid.$extension")

            val root = validationNtConfig().load(file, Root::class.java)

            assertEquals(listOf(25565, 25566, 25567), root.servers.map { it.port })
            assertEquals(Difficulty.NORMAL, root.difficulty)
            assertEquals(mapOf("a" to "alpha", "b" to "beta"), root.names)
        }
    }

    @Test
    fun theFileIsLeftAsItWas() {
        for (extension in FORMATS) {
            val file = copyFixture(tempDir, "three-errors.$extension")
            val before = Files.readString(file)

            assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, Root::class.java) }

            assertEquals(before, Files.readString(file))
        }
    }
}
