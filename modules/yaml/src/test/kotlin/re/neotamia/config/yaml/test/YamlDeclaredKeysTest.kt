package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip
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

class YamlDeclaredKeysTest {
    @TempDir
    lateinit var tempDir: Path

    /**
     * A blank `@SerdeConfig` key does not stop the key lookup: the naming strategy applies, so these
     * fields are `allowed-ips` and `banned-ips` in the kebab-case of YAML.
     */
    class BlankSerdeConfigKey {
        var name: String = "n"

        @SerdeConfig(comments = [SerdeComment("allowed ips")])
        var allowedIps: List<String> = listOf("a")

        @SerdeConfig(skipSerializingIf = [SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)])
        var bannedIps: List<String> = listOf()
    }

    /** Serde reads and writes neither a transient field nor a field skipped with ALWAYS. */
    class IgnoredFields {
        var name: String = "n"

        @Transient
        var cacheDir: String = "c"

        @SerdeSkip
        var secret: String = "s"
    }

    /** The skipped key of a value lives in the entry of the map, not in the map itself. */
    class Service {
        var name: String = "s"

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var extraTags: List<String> = listOf()
    }

    class ServiceByName {
        var byName: Map<String, Service> = mapOf()
    }

    class ServiceGroups {
        var groups: Map<String, List<Service>> = mapOf()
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
    fun `a blank key in SerdeConfig resolves through the naming strategy`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("blank-key.yml")
        Files.writeString(path, "name: x\nallowed-ips: [a]\nbanned-ips: []\nallowedIps: [typo]\n")

        ntConfig.save(path, ntConfig.load(path, BlankSerdeConfigKey::class.java)).close()

        assertEquals(listOf(listOf("$.allowedIps")), reports)
        assertFalse(path.readText().contains("allowedIps"), path.readText())
    }

    @Test
    fun `a blank key in SerdeConfig is known even when a skip predicate omits it`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("blank-key-skipped.yml")
        Files.writeString(path, "name: x\nallowed-ips: [a]\nbanned-ips: []\n")

        ntConfig.save(path, ntConfig.load(path, BlankSerdeConfigKey::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `strict mode can still save a blank SerdeConfig key omitted by a skip predicate`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("blank-key-strict.yml")
        Files.writeString(path, "name: x\nallowed-ips: [a]\nbanned-ips: []\n")

        ntConfig.save(path, ntConfig.load(path, BlankSerdeConfigKey::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertTrue(path.exists())
        assertEquals(0, backups())
    }

    @Test
    fun `fields ignored by serde are unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("ignored.yml")
        Files.writeString(path, "name: x\ncache-dir: /tmp/cache\nsecret: password\n")

        ntConfig.save(path, ntConfig.load(path, IgnoredFields::class.java)).close()

        assertEquals(listOf(listOf("$['cache-dir']", "$.secret")), reports)
        assertEquals(1, backups())
        assertFalse(path.readText().contains("secret"), path.readText())
    }

    @Test
    fun `a key skipped in the values of a map is known`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("map-values.yml")
        Files.writeString(path, "by-name:\n  first:\n    name: a\n    extra-tags: []\n")

        ntConfig.save(path, ntConfig.load(path, ServiceByName::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `a key skipped in the elements of a list held by a map is known`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("map-list-values.yml")
        Files.writeString(path, "groups:\n  g1:\n    - name: b\n      extra-tags: []\n")

        ntConfig.save(path, ntConfig.load(path, ServiceGroups::class.java)).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `a typo inside the values of a map is still reported`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("map-values-typo.yml")
        Files.writeString(path, "by-name:\n  first:\n    name: a\n    extra-tags: []\n    nmae: typo\n")

        ntConfig.save(path, ntConfig.load(path, ServiceByName::class.java)).close()

        assertEquals(listOf(listOf("$['by-name'].first.nmae")), reports)
    }
}
