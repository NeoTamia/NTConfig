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
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YamlListShapeTest {
    @TempDir
    lateinit var tempDir: Path

    class Port {
        var p: Int = 0
    }

    class Srv {
        var name: String = "s"
        var env: Map<String, Int> = emptyMap()
        var ports: List<Port> = emptyList()
        var nick: String? = null
    }

    class Servers {
        var servers: List<Srv> = emptyList()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        // Only the save removes the keys: the load before it reports them too.
        ntConfig.setWarningHandler { if (it.removing()) reports.add(it.unknownKeys()) }
        return ntConfig
    }

    private fun backups(): Int =
        if (tempDir.resolve("backups").exists()) tempDir.resolve("backups").listDirectoryEntries().size else 0

    @Test
    fun `free key maps of different list elements are not unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("u1.yml")
        Files.writeString(
            path,
            """
            servers:
              - name: a
                env: {FOO: 1}
                ports: [{p: 1}]
                nick: ~
              - name: b
                env: {BAR: 2}
                ports: [{p: 2}]
                nick: ~
            """.trimIndent() + "\n"
        )

        ntConfig.save(path, ntConfig.load(path, Servers::class.java)).close()
        val first = path.readBytes()
        ntConfig.save(path, ntConfig.load(path, Servers::class.java)).close()
        ntConfig.save(path, ntConfig.load(path, Servers::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
        assertContentEquals(first, path.readBytes())
        assertTrue(path.readText().contains("BAR"))
    }

    @Test
    fun `unknown key of a nested list is reported when another element has the section`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("u2.yml")
        Files.writeString(
            path,
            """
            servers:
              - name: a
                env: {}
                ports: []
                nick: ~
              - name: b
                env: {}
                ports:
                  - p: 2
                    typo: 9
                nick: ~
            """.trimIndent() + "\n"
        )

        ntConfig.save(path, ntConfig.load(path, Servers::class.java)).close()

        assertEquals(listOf(listOf("$.servers[1].ports[0].typo")), reports)
        assertEquals(1, backups())
        assertFalse(path.readText().contains("typo"), path.readText())
    }

    @Test
    fun `null values in list elements are not unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("u3.yml")
        Files.writeString(
            path,
            """
            servers:
              - name: a
                env: {}
                ports: []
                nick: ~
              - name: b
                env: {}
                ports: []
                nick: bob
            """.trimIndent() + "\n"
        )

        ntConfig.save(path, ntConfig.load(path, Servers::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
    }
}
