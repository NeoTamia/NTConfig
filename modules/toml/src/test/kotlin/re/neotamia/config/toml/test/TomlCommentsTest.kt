package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigHeader
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.toml.registerToml
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TomlCommentsTest {
    @TempDir
    lateinit var tempDir: Path

    @ConfigHeader("model header")
    class HeaderedData {
        @SerdeComment("model name comment")
        var name: String = "default"

        var port: Int = 8080
    }

    class PlainData {
        var name: String = "default"
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `saving repeatedly keeps the file identical with a model header`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("header.toml")

        ntConfig.save(path, HeaderedData()).close()
        val first = path.readBytes()
        ntConfig.save(path, HeaderedData()).close()
        assertContentEquals(first, path.readBytes())
        ntConfig.save(path, HeaderedData()).close()
        assertContentEquals(first, path.readBytes())
    }

    @Test
    fun `a user header of several lines keeps the indentation of its lines`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("indented-header.toml")
        Files.writeString(path, "#   indented header\n# plain header\n\n# user name comment\nname = \"custom\"\nport = 1\n")

        ntConfig.save(path, HeaderedData()).close()
        ntConfig.save(path, HeaderedData()).close()

        val content = path.readText()
        assertTrue(content.startsWith("#   indented header\n# plain header\n"), content)
        assertEquals(1, content.split("indented header").size - 1, content)
        assertEquals(1, content.split("# user name comment").size - 1, content)
    }

    @Test
    fun `saving repeatedly keeps the user header and the first key comment`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("user-header.toml")
        Files.writeString(path, "# user header\n\n# user name comment\nname = \"custom\"\nport = 1\n")

        ntConfig.save(path, HeaderedData()).close()
        val first = path.readText()
        ntConfig.save(path, HeaderedData()).close()
        val second = path.readText()
        ntConfig.save(path, HeaderedData()).close()

        assertEquals(first, second)
        assertEquals(second, path.readText())
        assertEquals(1, first.split("# user header").size - 1, first)
        assertEquals(1, first.split("# user name comment").size - 1, first)
    }

    @Test
    fun `saving repeatedly keeps a file without header identical`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("plain.toml")
        Files.writeString(path, "# user name comment\nname = \"custom\"\n")

        ntConfig.save(path, PlainData()).close()
        val first = path.readBytes()
        ntConfig.save(path, PlainData()).close()

        assertContentEquals(first, path.readBytes())
        assertTrue(path.readText().contains("# user name comment"))
    }
}
