package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigHeader
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ICommentedConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.readBytes
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YamlCommentsTest {
    @TempDir
    lateinit var tempDir: Path

    @ConfigHeader("model header")
    class CommentedData {
        @SerdeComment("model name comment")
        var name: String = "default"

        @SerdeComment("model port comment")
        var port: Int = 8080
    }

    class RenamedData {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2

        @SerdeComment("model name comment")
        var newName: String = "default"
    }

    @ConfigHeader("model header")
    class HeaderedData {
        @SerdeComment("model name comment")
        var name: String = "default"

        var port: Int = 8080
    }

    class ServerEntry {
        var name: String = "unnamed"
        var port: Int = 25565
    }

    class ServersConfig {
        var servers: List<ServerEntry> = emptyList()
    }

    class RenameStep : ICommentedConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: CommentedConfig) {
            ConfigMigrationHelpers.rename(config, "old-name", "new-name")
        }
    }

    class RenameAndResetCommentStep : ICommentedConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: CommentedConfig) {
            ConfigMigrationHelpers.rename(config, "old-name", "new-name")
            ConfigMigrationHelpers.resetComment(config, "new-name")
        }
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `user comment above a known key survives save`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "# user name comment\nname: custom\nport: 1\n")

        ntConfig.save(path, CommentedData()).close()

        val content = path.readText()
        assertTrue(content.contains("# user name comment"), content)
        assertTrue(content.contains("name: default"), content)
    }

    @Test
    fun `file comment wins over the model comment`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "# user name comment\nname: custom\nport: 1\n")

        ntConfig.save(path, CommentedData()).close()

        val content = path.readText()
        assertTrue(content.contains("# user name comment"), content)
        assertFalse(content.contains("model name comment"), content)
    }

    @Test
    fun `new key keeps the comment of the model`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "name: custom\n")

        ntConfig.save(path, CommentedData()).close()

        assertTrue(path.readText().contains("# model port comment"))
    }

    @Test
    fun `file header wins over the config header`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "# user header\n\nname: custom\nport: 1\n")

        ntConfig.save(path, CommentedData()).close()

        val content = path.readText()
        assertTrue(content.contains("# user header"), content)
        assertFalse(content.contains("model header"), content)
    }

    @Test
    fun `migrateAndLoad keeps user comments`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(RenamedData::class.java, RenameStep())
        val path = tempDir.resolve("migrated.yml")
        Files.writeString(path, "version: 1\n# user name comment\nold-name: legacy\n")

        val result = ntConfig.migrateAndLoad(path, RenamedData::class.java, RenamedData())

        assertEquals("legacy", result.config.newName)
        assertFalse(result.hasUnknownKeys())
        val content = path.readText()
        assertTrue(content.contains("# user name comment"), content)
        assertTrue(content.contains("new-name: legacy"), content)
    }

    @Test
    fun `resetComment in a migration step brings the model comment back`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(RenamedData::class.java, RenameAndResetCommentStep())
        val path = tempDir.resolve("reset.yml")
        Files.writeString(path, "version: 1\n# user name comment\nold-name: legacy\n")

        ntConfig.migrateAndLoad(path, RenamedData::class.java, RenamedData())

        val content = path.readText()
        assertTrue(content.contains("# model name comment"), content)
        assertFalse(content.contains("# user name comment"), content)
    }

    @Test
    fun `saving repeatedly keeps the file identical with a model header`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("header.yml")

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
        val path = tempDir.resolve("indented-header.yml")
        Files.writeString(path, "#   indented header\n# plain header\n\n# user name comment\nname: custom\nport: 1\n")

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
        val path = tempDir.resolve("user-header.yml")
        Files.writeString(path, "# user header\n\n# user name comment\nname: custom\nport: 1\n")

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
    fun `list element comments are folded above the key when the model changed the list size`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("list.yml")
        Files.writeString(
            path,
            """
            servers:
              - name: alpha # alpha inline
                # alpha port comment
                port: 1
              - name: beta
                # beta port comment
                port: 2
                # beta footer
            """.trimIndent() + "\n"
        )

        val kept = ServerEntry().also { it.name = "beta" }
        ntConfig.save(path, ServersConfig().also { it.servers = listOf(kept) }).close()

        val content = path.readText()
        assertTrue(
            content.startsWith("# alpha inline\n# alpha port comment\n# beta port comment\n# beta footer\nservers:\n"),
            content
        )
        assertEquals(1, content.split("alpha port comment").size - 1, content)

        // The folded comments are now the comment of the key: a later save keeps them as they are.
        ntConfig.save(path, ServersConfig().also { it.servers = listOf(kept) }).close()
        assertEquals(content, path.readText())
    }
}
