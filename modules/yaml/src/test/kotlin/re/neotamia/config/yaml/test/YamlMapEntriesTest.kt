package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The keys of a map are chosen by the code: removing an entry is not an unknown key. */
class YamlMapEntriesTest {
    @TempDir
    lateinit var tempDir: Path

    class Home {
        var x: Int = 0
        var y: Int = 0
    }

    class Homes {
        var homes: Map<String, Home> = mapOf()
    }

    class Worlds {
        var worlds: Map<String, Map<String, Home>> = mapOf()
    }

    class HomeLists {
        var homes: Map<String, List<Home>> = mapOf()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(strict: Boolean = false): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        // Only the save removes the keys: the load before it reports them too.
        ntConfig.setWarningHandler { if (it.removing()) reports.add(it.unknownKeys()) }
        ntConfig.setStrictUnknownKeys(strict)
        return ntConfig
    }

    private fun backups(): Int =
        if (tempDir.resolve("backups").exists()) tempDir.resolve("backups").listDirectoryEntries().size else 0

    private fun removeAlice(strict: Boolean) {
        val ntConfig = newNtConfig(strict)
        val path = tempDir.resolve("homes.yml")
        Files.writeString(path, "homes:\n  alice:\n    x: 1\n    y: 2\n  bob:\n    x: 3\n    y: 4\n")

        val config = ntConfig.load(path, Homes::class.java)
        config.homes = config.homes - "alice"
        ntConfig.save(path, config).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
        assertFalse(path.readText().contains("alice"), path.readText())
        assertTrue(path.readText().contains("bob"), path.readText())
    }

    @Test
    fun `removing a map entry is not an unknown key`() = removeAlice(strict = false)

    @Test
    fun `strict mode can remove a map entry`() = removeAlice(strict = true)

    @Test
    fun `emptying a map is not an unknown key`() {
        val ntConfig = newNtConfig(strict = true)
        val path = tempDir.resolve("empty.yml")
        Files.writeString(path, "homes:\n  alice:\n    x: 1\n    y: 2\n")

        val config = ntConfig.load(path, Homes::class.java)
        config.homes = mapOf()
        ntConfig.save(path, config).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertFalse(path.readText().contains("alice"), path.readText())
    }

    @Test
    fun `a typo inside a remaining map entry is still reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("typo.yml")
        Files.writeString(path, "homes:\n  alice:\n    x: 1\n    y: 2\n  bob:\n    x: 3\n    y: 4\n    yy: 5\n")

        val config = ntConfig.load(path, Homes::class.java)
        config.homes = config.homes - "alice"
        ntConfig.save(path, config).close()

        assertEquals(listOf(listOf("$.homes.bob.yy")), reports)
        assertEquals(1, backups())
    }

    @Test
    fun `removing an entry of a nested map is not an unknown key`() {
        val ntConfig = newNtConfig(strict = true)
        val path = tempDir.resolve("worlds.yml")
        Files.writeString(
            path,
            """
            worlds:
              overworld:
                alice: {x: 1, y: 2}
                bob: {x: 3, y: 4}
              nether:
                carol: {x: 5, y: 6}
            """.trimIndent() + "\n"
        )

        val config = ntConfig.load(path, Worlds::class.java)
        config.worlds = mapOf("overworld" to (config.worlds.getValue("overworld") - "alice"))
        ntConfig.save(path, config).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertFalse(path.readText().contains("alice"), path.readText())
        assertFalse(path.readText().contains("nether"), path.readText())
    }

    @Test
    fun `a typo inside a nested map entry is still reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("worlds-typo.yml")
        Files.writeString(path, "worlds:\n  overworld:\n    alice: {x: 1, y: 2}\n    bob: {x: 3, y: 4, yy: 5}\n")

        val config = ntConfig.load(path, Worlds::class.java)
        config.worlds = mapOf("overworld" to (config.worlds.getValue("overworld") - "alice"))
        ntConfig.save(path, config).close()

        assertEquals(listOf(listOf("$.worlds.overworld.bob.yy")), reports)
    }

    @Test
    fun `removing an entry of a map of lists is not an unknown key`() {
        val ntConfig = newNtConfig(strict = true)
        val path = tempDir.resolve("lists.yml")
        Files.writeString(path, "homes:\n  alice:\n    - {x: 1, y: 2}\n  bob:\n    - {x: 3, y: 4}\n")

        val config = ntConfig.load(path, HomeLists::class.java)
        config.homes = config.homes - "alice"
        ntConfig.save(path, config).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertFalse(path.readText().contains("alice"), path.readText())
    }

    @Test
    fun `a typo inside a list held by a remaining map entry is still reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("lists-typo.yml")
        Files.writeString(path, "homes:\n  alice:\n    - {x: 1, y: 2}\n  bob:\n    - {x: 3, y: 4, yy: 5}\n")

        val config = ntConfig.load(path, HomeLists::class.java)
        config.homes = config.homes - "alice"
        ntConfig.save(path, config).close()

        assertEquals(listOf(listOf("$.homes.bob[0].yy")), reports)
    }
}
