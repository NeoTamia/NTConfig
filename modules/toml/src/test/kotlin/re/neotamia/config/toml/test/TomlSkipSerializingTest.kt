package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.toml.registerToml
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TomlSkipSerializingTest {
    @TempDir
    lateinit var tempDir: Path

    class Skippy {
        var name: String = "n"

        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        var nick: String? = null

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var tags: List<String> = emptyList()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { if (it.removing()) reports.add(it.unknownKeys()) }
        return ntConfig
    }

    private fun backups(): Int =
        if (tempDir.resolve("backups").exists()) tempDir.resolve("backups").listDirectoryEntries().size else 0

    @Test
    fun `a key skipped on save is read back as the value its condition implies`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("reload.toml")

        ntConfig.save(path, Skippy()).close()

        assertFalse(path.readText().contains("nick"), path.readText())
        assertFalse(path.readText().contains("tags"), path.readText())

        val loaded = ntConfig.load(path, Skippy::class.java)

        assertNull(loaded.nick)
        assertEquals(emptyList(), loaded.tags)
        assertEquals("n", loaded.name)
        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }
}
