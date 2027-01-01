package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.Strictness
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.file.FileConfig
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FR-040: strict mode is global on the instance, and a call can override it both ways. */
class YamlStrictnessTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1
        var name: String = "default"
    }

    private val reported = mutableListOf<List<String>>()

    private fun newNtConfig(strict: Boolean): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }
        ntConfig.setStrictMode(strict)
        return ntConfig
    }

    private fun typoFile(name: String): Path {
        val path = tempDir.resolve(name)
        Files.writeString(path, "version: 1\nname: custom\nnmae: typo\n")
        return path
    }

    /** Every overload taking a strictness, each one run on a fresh file. */
    private val calls: Map<String, (NTConfig, Path, Strictness) -> Unit> = mapOf(
        "save(Path)" to { nt, path, s -> nt.save(path, BasicConfig(), s).close() },
        "save(FileConfig)" to { nt, path, s -> FileConfig.of(path).use { nt.save(it, BasicConfig(), s) } },
        "load(Path, Class)" to { nt, path, s -> nt.load(path, BasicConfig::class.java, s) },
        "load(Path, instance)" to { nt, path, s -> nt.load(path, BasicConfig(), s) },
        "load(FileConfig, Class)" to { nt, path, s -> FileConfig.of(path).use { nt.load(it, BasicConfig::class.java, s) } },
        "migrateAndLoad" to { nt, path, s -> nt.migrateAndLoad(path, BasicConfig::class.java, BasicConfig(), null, s) },
        "loadAndUpdate" to { nt, path, s -> nt.loadAndUpdate(path, BasicConfig::class.java, BasicConfig(), null, s) },
    )

    @Test
    fun `strict mode is off by default`() {
        assertFalse(NTConfig().isStrictMode)
    }

    @Test
    fun `STRICT on a call beats a lenient instance`() {
        val ntConfig = newNtConfig(strict = false)
        for ((name, call) in calls) {
            val path = typoFile("strict-$name.yml")
            val original = path.readBytes()

            val exception = assertFailsWith<NTConfigException>(name) { call(ntConfig, path, Strictness.STRICT) }

            assertTrue(requireNotNull(exception.message).contains("$.nmae"), "$name: ${exception.message}")
            assertContentEquals(original, path.readBytes(), name)
        }
        assertTrue(reported.isEmpty(), reported.toString())
    }

    @Test
    fun `LENIENT on a call beats a strict instance`() {
        val ntConfig = newNtConfig(strict = true)
        for ((name, call) in calls) {
            reported.clear()
            val path = typoFile("lenient-$name.yml")

            call(ntConfig, path, Strictness.LENIENT)

            // Spec 002 (research R10): loadAndUpdate reports the key on its load (VALIDATION) and on its save.
            val times = if (name == "loadAndUpdate") 2 else 1
            assertEquals(List(times) { listOf("$.nmae") }, reported, name)
        }
    }

    @Test
    fun `DEFAULT on a call follows the instance`() {
        val strict = newNtConfig(strict = true)
        assertFailsWith<NTConfigException> { strict.save(typoFile("default-strict.yml"), BasicConfig(), Strictness.DEFAULT) }

        val lenient = newNtConfig(strict = false)
        val path = typoFile("default-lenient.yml")
        lenient.save(path, BasicConfig(), Strictness.DEFAULT).close()
        assertFalse(path.readText().contains("nmae"), path.readText())
    }

    @Test
    fun `a null strictness is rejected`() {
        val ntConfig = newNtConfig(strict = false)
        val path = typoFile("null-strictness.yml")
        val original = path.readBytes()
        // Called by reflection, as Java code would: Kotlin refuses null for this parameter.
        val save = NTConfig::class.java.getMethod("save", Path::class.java, Any::class.java, Strictness::class.java)

        val failure = assertFailsWith<InvocationTargetException> { save.invoke(ntConfig, path, BasicConfig(), null) }

        assertTrue(failure.cause is NullPointerException, failure.cause.toString())
        assertContentEquals(original, path.readBytes())
    }
}
