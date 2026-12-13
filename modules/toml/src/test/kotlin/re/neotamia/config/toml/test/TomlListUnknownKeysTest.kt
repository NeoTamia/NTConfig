package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.toml.registerToml
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TomlListUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class Entry {
        var name: String = "unnamed"
    }

    class EntriesConfig {
        var entries: List<Entry> = emptyList()
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    private fun entry(name: String) = Entry().also { it.name = name }

    @Test
    fun `unknown key of a remaining list element is reported with its file index`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("entries.toml")
        Files.writeString(
            path,
            """
            [[entries]]
            name = "alpha"

            [[entries]]
            name = "beta"
            nmae = "typo"
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, EntriesConfig().also { it.entries = listOf(entry("beta")) }).close()

        assertEquals(listOf(listOf("$.entries[1].nmae")), reported)
        assertEquals(1, tempDir.resolve("backups").listDirectoryEntries().size)
        assertFalse(path.readText().contains("nmae"), path.readText())
    }

    @Test
    fun `reordered list elements report nothing`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("reordered.toml")
        Files.writeString(
            path,
            """
            [[entries]]
            name = "alpha"

            [[entries]]
            name = "beta"
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, EntriesConfig().also { it.entries = listOf(entry("beta"), entry("alpha")) }).close()

        assertTrue(reported.isEmpty(), reported.toString())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `a list emptied by the model reports only the keys its element type does not declare`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("emptied.toml")
        Files.writeString(
            path,
            """
            [[entries]]
            name = "alpha"
            nmae = "typo"

            [[entries]]
            name = "beta"
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, EntriesConfig()).close()

        // The elements removed by the model are not unknown keys, a typo inside them is.
        assertEquals(listOf(listOf("$.entries[0].nmae")), reported)
        assertFalse(path.readText().contains("alpha"), path.readText())
    }

    @Test
    fun `unknown section inside a list element is reported as a whole`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("nested.toml")
        Files.writeString(
            path,
            """
            [[entries]]
            name = "alpha"

            [[entries]]
            name = "beta"

            [entries.meta]
            nmae = "typo"
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, EntriesConfig().also { it.entries = listOf(entry("beta")) }).close()

        assertEquals(listOf(listOf("$.entries[1].meta")), reported)
    }

    class MetaEntry {
        var name: String = "unnamed"
        var meta: Meta = Meta()
    }

    class Meta {
        var label: String = "default"
    }

    class MetaConfig {
        var entries: List<MetaEntry> = emptyList()
    }

    @Test
    fun `known key inside a nested section of a list element is not reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("nested-known.toml")
        Files.writeString(
            path,
            """
            [[entries]]
            name = "beta"

            [entries.meta]
            label = "kept"
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        val data = MetaConfig().also { it.entries = listOf(MetaEntry().also { entry -> entry.name = "beta" }) }
        ntConfig.save(path, data).close()

        assertTrue(reported.isEmpty(), reported.toString())
    }
}
