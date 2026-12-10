package re.neotamia.config.json.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.json.registerJson
import re.neotamia.nightconfig.core.file.FormatDetector
import re.neotamia.nightconfig.json.JsonFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertSame

class JsonExtensionsTest {
    @TempDir
    lateinit var tempDir: Path

    class SampleConfig {
        var name: String = "value"
    }

    // `fancyInstance()` is the default JSON format, so it would pass even if the argument were
    // ignored. The minimal instance writes compact JSON, which makes the format observable.
    private val compactJson = JsonFormat.minimalInstance()

    private fun save(ntConfig: NTConfig, fileName: String): String {
        val path = tempDir.resolve(fileName)
        val saved = ntConfig.save(path, SampleConfig())
        saved.close()

        return Files.readString(path)
    }

    @Test
    fun `registerJson with a custom format keeps the default extensions`() {
        val ntConfig = NTConfig()
        ntConfig.registerJson(compactJson)

        val content = save(ntConfig, "custom.json")

        // Compact JSON: the minimal writer, not the default fancy one.
        assertFalse(content.contains("\n"), "minimal JSON should be written on a single line: $content")
        assertContains(content, "\"name\":\"value\"", message = "unexpected minimal JSON: $content")
    }

    @Test
    fun `registerJson with a custom format and an explicit extension`() {
        val ntConfig = NTConfig()
        ntConfig.registerJson(compactJson, "jsonx")

        assertSame(compactJson, FormatDetector.detectByName("sample.jsonx"))

        val content = save(ntConfig, "custom.jsonx")
        assertFalse(content.contains("\n"), "minimal JSON should be written on a single line: $content")
    }
}
