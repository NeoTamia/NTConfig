package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.saveable.Saveable
import re.neotamia.config.saveable.SaveableCommented
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A Saveable only fills an in-memory tree: the file is written by NTConfig, after the backup. */
class SaveableUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class TreeConfig : Saveable {
        var value: String = "new"
        var receivedFileConfig = false

        override fun save(config: Config) {
            receivedFileConfig = config is FileConfig
            config.set<String>("value", value)
        }

        override fun load(config: UnmodifiableConfig) {
            receivedFileConfig = config is FileConfig
            value = config.getOrElse("value", "missing")
        }
    }

    class CommentedTreeConfig : SaveableCommented {
        var value: String = "new"
        var receivedFileConfig = false

        override fun save(config: CommentedConfig) {
            receivedFileConfig = config is FileConfig
            config.set<String>("value", value)
            config.setComment("value", "The value")
        }

        override fun load(config: UnmodifiableCommentedConfig) {
            receivedFileConfig = config is FileConfig
            value = config.getOrElse("value", "missing")
        }
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yaml", "yml")
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `a Saveable never receives a file configuration`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.yml")
        val saved = TreeConfig()
        val savedCommented = CommentedTreeConfig()
        ntConfig.save(path, saved).close()
        ntConfig.save(tempDir.resolve("commented.yml"), savedCommented).close()

        val loaded = ntConfig.load(path, TreeConfig())!!
        val loadedCommented = ntConfig.load(tempDir.resolve("commented.yml"), CommentedTreeConfig())!!

        assertFalse(saved.receivedFileConfig)
        assertFalse(savedCommented.receivedFileConfig)
        assertFalse(loaded.receivedFileConfig)
        assertFalse(loadedCommented.receivedFileConfig)
        assertEquals("new", loaded.value)
        assertEquals("new", loadedCommented.value)
    }

    @Test
    fun `the backup holds the original file when a Saveable drops unknown keys`() {
        val ntConfig = newNtConfig()
        var backup: Path? = null
        ntConfig.setUnknownKeyHandler { _, _, backupPath -> backup = backupPath }
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "value: old\nprot: 8080\n")
        val original = path.readBytes()

        ntConfig.save(path, CommentedTreeConfig()).close()

        assertContentEquals(original, requireNotNull(backup).readBytes())
        assertTrue(path.readText().contains("value: new"), path.readText())
        assertFalse(path.readText().contains("prot"), path.readText())
    }

    @Test
    fun `strict mode leaves the file untouched for a Saveable`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictUnknownKeys(true)
        val path = tempDir.resolve("strict.yml")
        Files.writeString(path, "value: old\nprot: 8080\n")
        val original = path.readBytes()

        assertFailsWith<NTConfigException> { ntConfig.save(path, TreeConfig()) }

        assertContentEquals(original, path.readBytes())
        assertEquals(listOf(path), tempDir.listDirectoryEntries())
    }
}
