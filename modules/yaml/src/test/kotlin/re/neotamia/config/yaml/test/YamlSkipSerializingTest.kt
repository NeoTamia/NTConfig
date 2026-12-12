package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YamlSkipSerializingTest {
    @TempDir
    lateinit var tempDir: Path

    class Skippy {
        var name: String = "n"

        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        var nick: String? = null

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var tags: List<String> = emptyList()
    }

    class Tagged {
        var name: String = "a"

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var tags: List<String> = emptyList()
    }

    class TaggedRoot {
        var entries: List<Tagged> = emptyList()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setUnknownKeyHandler { _, paths, _ -> reports.add(paths) }
        return ntConfig
    }

    private fun backups(): Int =
        if (tempDir.resolve("backups").exists()) tempDir.resolve("backups").listDirectoryEntries().size else 0

    @Test
    fun `keys omitted by skip predicates are not unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("skippy.yml")
        Files.writeString(path, "name: x\ntags: []\nnick: ~\n")

        ntConfig.save(path, ntConfig.load(path, Skippy::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
        assertFalse(path.readText().contains("tags"), path.readText())
    }

    @Test
    fun `keys omitted by skip predicates are not unknown inside a list element`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("tagged.yml")
        Files.writeString(path, "entries:\n  - name: a\n    tags: []\n")

        ntConfig.save(path, ntConfig.load(path, TaggedRoot::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `strict mode can still save a config using skip predicates`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictUnknownKeys(true)
        val path = tempDir.resolve("skippy-strict.yml")
        Files.writeString(path, "name: x\ntags: []\nnick: ~\n")

        ntConfig.save(path, ntConfig.load(path, Skippy::class.java)).close()

        assertTrue(Files.exists(path))
        assertEquals(0, backups())
    }
}
