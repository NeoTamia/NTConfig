package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ICommentedConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.config.yaml.registerYaml
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The comments a user writes besides the one above a key: end of line comments, the footer of the
 * file, the comments of list items and the blank lines between entries.
 */
class YamlCommentLayoutTest {
    @TempDir
    lateinit var tempDir: Path

    class ServerEntry {
        var name: String = "alpha"
        var port: Int = 1
    }

    class LayoutConfig {
        var name: String = "custom"
        var port: Int = 1
        var tags: List<String> = listOf("a", "b")
        var servers: List<ServerEntry> = listOf(ServerEntry())
    }

    class VersionedLayoutConfig {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1
        var name: String = "custom"
        var port: Int = 1
        var tags: List<String> = listOf("a", "b")
        var servers: List<ServerEntry> = listOf(ServerEntry())
        var extra: String = "added"
    }

    class RenamedConfig {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2
        var newName: String = "default"
    }

    class RenameStep : ICommentedConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: CommentedConfig) {
            ConfigMigrationHelpers.rename(config, "old-name", "new-name")
        }
    }

    private val body = """
        # name comment
        name: custom # inline name

        # port comment
        port: 1 # inline port
        tags:
          # above first tag
          - a # inline a
          - b
        servers:
          - name: alpha # inline alpha
            port: 1
        # footer comment
    """.trimIndent() + "\n"

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    private fun assertLayoutKept(content: String) {
        assertTrue(content.contains("# name comment"), content)
        assertTrue(content.contains("name: custom # inline name"), content)
        assertTrue(content.contains("port: 1 # inline port"), content)
        assertTrue(content.contains("\n\n# port comment\n"), content)
        assertTrue(content.contains("# above first tag"), content)
        assertTrue(content.contains("a # inline a"), content)
        assertTrue(content.contains("name: alpha # inline alpha"), content)
        assertTrue(content.trimEnd().endsWith("# footer comment"), content)
    }

    @Test
    fun `end of line, footer, list item comments and blank lines survive save`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("layout.yml")
        Files.writeString(path, body)

        ntConfig.save(path, LayoutConfig()).close()

        assertLayoutKept(path.readText())
    }

    @Test
    fun `saving three times gives identical bytes`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("stable.yml")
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
        val path = tempDir.resolve("migrate.yml")
        // extra is missing: the merge writes the file.
        Files.writeString(path, "version: 1\n$body")

        val result = ntConfig.migrateAndLoad(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())

        assertTrue(result.wasMigrated(), result.toString())
        val content = path.readText()
        assertTrue(content.contains("extra: added"), content)
        assertLayoutKept(content)
    }

    @Test
    fun `loadAndUpdate keeps the comment layout`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("update.yml")
        Files.writeString(path, "version: 1\n$body")

        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())
        val first = path.readBytes()
        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())
        ntConfig.loadAndUpdate(path, VersionedLayoutConfig::class.java, VersionedLayoutConfig())

        assertContentEquals(first, path.readBytes())
        assertLayoutKept(path.readText())
    }

    @Test
    fun `a renamed key keeps its end of line comment`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(RenamedConfig::class.java, RenameStep())
        val path = tempDir.resolve("rename.yml")
        Files.writeString(path, "version: 1\n# above old name\nold-name: legacy # inline old name\n")

        ntConfig.migrateAndLoad(path, RenamedConfig::class.java, RenamedConfig())

        val content = path.readText()
        assertTrue(content.contains("# above old name\nnew-name: legacy # inline old name"), content)
    }

    @Test
    fun `a reused FileConfig does not bring back comments the user deleted`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("reused.yml")
        Files.writeString(path, "# above1\nname: custom # inline1\nport: 1\n# footer1\n")

        ntConfig.save(path, LayoutConfig()).use { fileConfig ->
            assertTrue(path.readText().contains("# inline1"), path.readText())
            // The user deletes every comment by hand.
            Files.writeString(path, "name: custom\nport: 1\n")

            ntConfig.save(fileConfig, LayoutConfig())
        }

        val content = path.readText()
        assertFalse(content.contains("above1"), content)
        assertFalse(content.contains("inline1"), content)
        assertFalse(content.contains("footer1"), content)
    }
}
