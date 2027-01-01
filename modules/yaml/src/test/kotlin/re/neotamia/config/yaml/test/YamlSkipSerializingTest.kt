package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    /** A primitive is never `null`, so the serializer never skips it: its missing key fails. */
    class SkippedPrimitive {
        var name: String = "n"

        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        var port: Int = 25565
    }

    class TaggedRoot {
        var entries: List<Tagged> = emptyList()
    }

    class Server {
        var name: String = "main"
        var port: Int = 25565
    }

    class OptionalSections {
        var name: String = "n"

        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        var server: Server? = null

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var servers: List<Server> = emptyList()

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var byName: Map<String, Server> = emptyMap()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { reports.add(it.unknownKeys()) }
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
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("skippy-strict.yml")
        Files.writeString(path, "name: x\ntags: []\nnick: ~\n")

        ntConfig.save(path, ntConfig.load(path, Skippy::class.java)).close()

        assertTrue(Files.exists(path))
        assertEquals(0, backups())
    }

    @Test
    fun `a typo inside a section omitted by the render is reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("omitted.yml")
        Files.writeString(
            path,
            """
            name: x
            server:
              name: main
              prot: 8080
            servers:
              - name: a
              - nmae: b
            by-name:
              first:
                name: first
                prot: 1
            """.trimIndent()
        )

        // The model omits every section: they are dropped, the typos inside them are reported.
        ntConfig.save(path, OptionalSections()).close()

        assertEquals(listOf(listOf("$.server.prot", "$.servers[1].nmae", "$['by-name'].first.prot")), reports)
        assertEquals(1, backups())
    }

    @Test
    fun `a section omitted by the render without typo reports nothing`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("omitted-clean.yml")
        Files.writeString(path, "name: x\nserver:\n  name: main\n  port: 1\nservers:\n  - name: a\n")

        ntConfig.save(path, OptionalSections()).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `a key skipped on save is read back as the value its condition implies`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("reload.yml")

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

    @Test
    fun `the missing key of a value the serializer never skips is filled with its default and warned`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("primitive.yml")
        Files.writeString(path, "name: x\n")

        // A pending condition is never met on a primitive: its missing key is a genuinely missing one,
        // which spec 002 (research R27) fills with its default value and reports, instead of failing.
        val loaded = ntConfig.load(path, SkippedPrimitive::class.java)
        assertEquals(25565, loaded.port)
        assertEquals(listOf(listOf<String>()), reports)
        assertEquals("name: x\n", path.readText())
        assertEquals(0, backups())
    }
}
