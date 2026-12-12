package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.toml.registerToml
import re.neotamia.nightconfig.core.file.FormatDetector
import re.neotamia.nightconfig.toml.TomlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TomlExtensionsTest {
    @TempDir
    lateinit var tempDir: Path

    class SampleConfig {
        var name: String = "value"
    }

    // `TomlFormat` is a final singleton with a single `instance()` factory, so it cannot be
    // configured into a distinguishable instance. The format is proven two ways instead: the
    // registered instance for the extension is the one passed in, and the file is TOML syntax.
    private val toml = TomlFormat.instance()

    private fun save(ntConfig: NTConfig, fileName: String): String {
        val path = tempDir.resolve(fileName)
        val saved = ntConfig.save(path, SampleConfig())
        saved.close()

        return Files.readString(path)
    }

    @Test
    fun `registerToml with a custom format keeps the default extensions`() {
        val ntConfig = NTConfig()
        ntConfig.registerToml(toml)

        val content = save(ntConfig, "custom.toml")

        assertTrue(content.contains("name = \"value\""), "expected TOML syntax in: $content")
    }

    @Test
    fun `registerToml with a custom format and an explicit extension`() {
        val ntConfig = NTConfig()
        ntConfig.registerToml(toml, "tomlx")

        assertSame(toml, FormatDetector.detectByName("sample.tomlx"))

        val content = save(ntConfig, "custom.tomlx")
        assertTrue(content.contains("name = \"value\""), "expected TOML syntax in: $content")
    }
}
