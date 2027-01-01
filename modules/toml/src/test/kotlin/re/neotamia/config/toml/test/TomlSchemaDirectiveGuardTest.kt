package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigHeader
import re.neotamia.config.schema.SchemaReference
import re.neotamia.config.toml.TomlModule
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A guard (research R17): TOML files carry the root `"$schema"` key only. The `#:schema` directive waits
 * for a night-config spec; this test fails the day it is written without its contract update.
 */
class TomlSchemaDirectiveGuardTest {
    @TempDir
    lateinit var dir: Path

    @ConfigHeader("A TOML header")
    class HeaderedConfig {
        var name: String = "toml"
        var port: Int = 1
    }

    @Test
    fun `the first key is the schema key, and no directive is written`() {
        val ntConfig = NTConfig()
        TomlModule.register(ntConfig)
        ntConfig.setSchemaReference(HeaderedConfig::class.java, SchemaReference.of("https://example.org/schemas", "toml"))
        val file = dir.resolve("config.toml")
        ntConfig.save(file, HeaderedConfig()).close()

        val lines = file.readLines()
        val firstKey = lines.first { it.isNotBlank() && !it.trimStart().startsWith("#") }
        assertEquals("\"\$schema\" = \"https://example.org/schemas/toml.schema.json\"", firstKey.trim())
        assertTrue(lines.none { it.startsWith("#:schema") || it.startsWith("# :schema") }, lines.joinToString("\n"))
    }
}
