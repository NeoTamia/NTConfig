package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.LoadSettings
import re.neotamia.config.NTConfig
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.file.FormatDetector
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertSame
import kotlin.test.assertTrue

class YamlExtensionsTest {
    @TempDir
    lateinit var tempDir: Path

    class Nested {
        var flag: String = "on"
    }

    class SampleConfig {
        var name: String = "value"
        var nested: Nested = Nested()
    }

    // `defaultInstance()` is what `registerYaml()` uses, so it would hide an ignored argument.
    // A dump indent of 4 makes the format observable in the written file.
    private val indentedYaml = YamlFormat.configuredInstance(
        LoadSettings.builder().build(),
        DumpSettings.builder().setIndent(4).build()
    )

    private fun save(ntConfig: NTConfig, fileName: String): String {
        val path = tempDir.resolve(fileName)
        val saved = ntConfig.save(path, SampleConfig())
        saved.close()

        return Files.readString(path)
    }

    @Test
    fun `registerYaml with a custom format keeps the default extensions`() {
        val ntConfig = NTConfig()
        ntConfig.registerYaml(indentedYaml)

        val content = save(ntConfig, "custom.yaml")

        assertTrue(content.contains("nested:\n    flag"), "expected a 4-space indent in: $content")
    }

    @Test
    fun `registerYaml with a custom format and an explicit extension`() {
        val ntConfig = NTConfig()
        ntConfig.registerYaml(indentedYaml, "yamlx")

        assertSame(indentedYaml, FormatDetector.detectByName("sample.yamlx"))

        val content = save(ntConfig, "custom.yamlx")
        assertTrue(content.contains("nested:\n    flag"), "expected a 4-space indent in: $content")
    }
}
