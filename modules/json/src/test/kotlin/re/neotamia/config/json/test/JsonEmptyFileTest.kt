package re.neotamia.config.json.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.json.JsonModule
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.json.JsonFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals

/** The JSON module reads an empty file as a file with every key absent (research R27 of spec 002). */
class JsonEmptyFileTest {
    @TempDir
    lateinit var tempDir: Path

    class SampleConfig {
        var name: String = "value"
        var port: Int = 25565
    }

    @Test
    fun `an empty json file loads every default`() {
        val ntConfig = NTConfig()
        JsonModule.register(ntConfig)
        val path = tempDir.resolve("empty.json")
        Files.writeString(path, "")

        val loaded = ntConfig.load(path, SampleConfig::class.java)

        assertEquals("value", loaded.name)
        assertEquals(25565, loaded.port)
        assertEquals("", Files.readString(path))
    }

    @Test
    fun `a save writes what the fancy json writer writes`() {
        val ntConfig = NTConfig()
        JsonModule.register(ntConfig)
        val path = tempDir.resolve("saved.json")

        ntConfig.save(path, SampleConfig()).close()

        val expected = Config.inMemory()
        expected.set<Any>("name", "value")
        expected.set<Any>("port", 25565)
        assertEquals(JsonFormat.fancyInstance().createWriter().writeToString(expected), Files.readString(path))
    }
}
