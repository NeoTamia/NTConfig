package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.toml.registerToml
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/**
 * The comments a user writes besides the one above a key: end of line comments, the footer of the
 * file, the comments of list items and the blank lines between entries.
 */
class TomlCommentLayoutTest {
    @TempDir
    lateinit var tempDir: Path

    class Server {
        var name: String = "unnamed"
        var port: Int = 1
    }

    class ServersConfig {
        var servers: List<Server> = emptyList()
    }

    class LayoutConfig {
        var name: String = "custom"
        var port: Int = 1
        var tags: List<String> = listOf("a", "b")
    }

    class VersionedLayoutConfig {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1
        var name: String = "custom"
        var port: Int = 1
        var tags: List<String> = listOf("a", "b")
        var extra: String = "added"
    }

    private val body = """
        # name comment
        name = "custom" # inline name

        # port comment
        port = 1 # inline port
        tags = [
          # above first tag
          "a", # inline a
          "b",
        ]
        # footer comment
    """.trimIndent() + "\n"

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    private fun assertLayoutKept(content: String) {
        assertTrue(content.contains("# name comment"), content)
        assertTrue(content.contains("name = \"custom\" # inline name"), content)
        assertTrue(content.contains("port = 1 # inline port"), content)
        assertTrue(content.contains("\n\n# port comment\n"), content)
        // TOML keeps no comment per list item: night-config folds them above the key.
        assertTrue(content.contains("above first tag"), content)
        assertTrue(content.contains("inline a"), content)
        assertTrue(content.trimEnd().endsWith("# footer comment"), content)
    }

    @Test
    fun `end of line, footer, list item comments and blank lines survive save`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("layout.toml")
        Files.writeString(path, body)

        ntConfig.save(path, LayoutConfig()).close()

        assertLayoutKept(path.readText())
    }

    @Test
    fun `saving three times gives identical bytes`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("stable.toml")
        Files.writeString(path, body)

        ntConfig.save(path, LayoutConfig()).close()
        val first = path.readBytes()
        ntConfig.save(path, LayoutConfig()).close()
        assertContentEquals(first, path.readBytes())
        ntConfig.save(path, LayoutConfig()).close()
        assertContentEquals(first, path.readBytes())
        assertLayoutKept(path.readText())
    }

    @Test
    fun `migrateAndLoad keeps the comment layout when it writes the file`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("migrate.toml")
        // extra is missing: the merge writes the file.
        Files.writeString(path, "version = 1\n$body")

        val result = ntConfig.migrateAndLoad(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())

        assertTrue(result.wasMigrated(), result.toString())
        val content = path.readText()
        assertTrue(content.contains("extra = \"added\""), content)
        assertLayoutKept(content)
    }

    @Test
    fun `loadAndUpdate keeps the comment layout`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("update.toml")
        Files.writeString(path, "version = 1\n$body")

        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())
        val first = path.readBytes()
        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())
        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())

        assertContentEquals(first, path.readBytes())
        assertLayoutKept(path.readText())
    }

    @Test
    fun `section list comments and the trailing footer are folded above the key when the list size changes`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("tables.toml")
        Files.writeString(
            path,
            """
            [[servers]]
            name = "alpha" # alpha inline
            # alpha port comment
            port = 1

            [[servers]]
            name = "beta"
            port = 2
            # trailing footer
            """.trimIndent() + "\n"
        )
        val kept = Server().also { it.name = "beta"; it.port = 2 }

        ntConfig.save(path, ServersConfig().also { it.servers = listOf(kept) }).close()

        val content = path.readText()
        assertTrue(content.contains("# alpha inline\n# alpha port comment\n# trailing footer\n"), content)
        val first = path.readBytes()
        ntConfig.save(path, ServersConfig().also { it.servers = listOf(kept) }).close()
        assertContentEquals(first, path.readBytes())
    }
}
