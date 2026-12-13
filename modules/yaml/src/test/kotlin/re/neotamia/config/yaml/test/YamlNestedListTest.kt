package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class YamlNestedListTest {
    @TempDir
    lateinit var tempDir: Path

    class Leaf {
        var a: Int = 0
    }

    class Grid {
        var grid: List<List<Leaf>> = emptyList()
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

    @Test
    fun `an unknown key inside a list of lists is reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("grid.yml")
        Files.writeString(
            path,
            """
            grid:
              - - a: 1
                - a: 2
                  typo1: 1
            """.trimIndent() + "\n"
        )

        ntConfig.save(path, ntConfig.load(path, Grid::class.java)).close()

        assertEquals(listOf(listOf("$.grid[0][1].typo1")), reports)
        assertEquals(1, tempDir.resolve("backups").listDirectoryEntries().size)
        assertFalse(path.readText().contains("typo1"), path.readText())
    }

    @Test
    fun `a list of lists without unknown keys reports nothing`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("clean-grid.yml")
        Files.writeString(
            path,
            """
            grid:
              - - a: 1
                - a: 2
              - - a: 3
            """.trimIndent() + "\n"
        )

        ntConfig.save(path, ntConfig.load(path, Grid::class.java)).close()

        assertEquals(emptyList(), reports)
    }
}
