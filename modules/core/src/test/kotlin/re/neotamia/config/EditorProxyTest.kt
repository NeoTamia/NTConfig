package re.neotamia.config

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.schema.ExampleModel
import re.neotamia.config.schema.ResourceLocationTypeAdapter
import re.neotamia.config.schema.SchemaReference
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.ValidationReport
import re.neotamia.schema.validate.Validator
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/**
 * The NTSchema validator as a proxy of the editor (research R22, US1 scenarios 2, 4, 5, 7, 9): the
 * saved default file of the example model validates, and each fixture derived from it gives exactly the
 * anomaly an editor would underline.
 */
class EditorProxyTest {
    @TempDir
    lateinit var dir: java.nio.file.Path

    private val yaml = YamlFormat.defaultInstance()

    private val ntConfig =
        NTConfig().also {
            it.registerFormat(yaml, SchemaReferenceStyle.headerLine("yaml-language-server: \$schema="), "yml")
            it.registerTypeAdapter(ResourceLocationTypeAdapter())
            it.setSchemaReference(ExampleModel::class.java, SchemaReference.of("schemas", "config"))
        }

    private val validator by lazy { Validator.of(ntConfig.generateSchema(ExampleModel::class.java, yaml).document()) }

    private val saved: String by lazy {
        val file = dir.resolve("config.yml")
        ntConfig.save(file, ExampleModel()).close()
        file.readText()
    }

    private fun validate(text: String): ValidationReport {
        val json = SchemaJsonValues.toJson(yaml.createParser().parse(text))
        assertNotSame(SchemaJsonValues.NO_VALUE, json, "the saved file holds no non-finite number")
        return validator.validate(json)
    }

    private fun assertOnly(
        text: String,
        category: Category,
        vararg path: Any,
    ) {
        val anomalies = validate(text).anomalies()
        assertEquals(listOf(Path.of(*path) to category), anomalies.map { it.path() to it.category() }, text)
    }

    private fun replaceLine(
        text: String,
        startsWith: String,
        replacement: String,
    ): String {
        val lines = text.lines()
        val index = lines.indexOfFirst { it.startsWith(startsWith) }
        assertTrue(index >= 0, "no line starts with <$startsWith> in\n$text")
        return (lines.take(index) + replacement + lines.drop(index + 1)).joinToString("\n")
    }

    @Test
    fun `the saved default file validates with no anomaly`() {
        assertEquals(emptyList(), validate(saved).anomalies())
    }

    @Test
    fun `a key typo is an unknown key`() {
        assertOnly(replaceLine(saved, "name:", "nmae: Config"), Category.UNKNOWN_KEY, "nmae")
    }

    @Test
    fun `a typo in a nested section is an unknown key at its path`() {
        assertOnly(replaceLine(saved, "  count:", "  cuont: 10"), Category.UNKNOWN_KEY, "nested", "cuont")
    }

    @Test
    fun `a value beyond a 32-bit integer is out of range`() {
        assertOnly(replaceLine(saved, "toto:", "toto: 3000000000"), Category.OUT_OF_RANGE, "toto")
    }

    @Test
    fun `an empty primitive is a missing value`() {
        assertOnly(replaceLine(saved, "toto:", "toto:"), Category.MISSING_VALUE, "toto")
    }

    @Test
    fun `an empty value for a key that accepts it is no anomaly`() {
        assertEquals(emptyList(), validate(saved + "\nmotd:\n").anomalies())
    }

    @Test
    fun `a value outside the enumeration is not in the enum`() {
        assertOnly(replaceLine(saved, "test:", "test: UWUX"), Category.NOT_IN_ENUM, "test")
    }

    @Test
    fun `a removed key is no anomaly`() {
        assertEquals(emptyList(), validate(replaceLine(saved, "decimals:", "")).anomalies())
    }
}
