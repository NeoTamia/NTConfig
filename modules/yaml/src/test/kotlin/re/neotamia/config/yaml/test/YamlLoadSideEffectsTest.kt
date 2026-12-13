package re.neotamia.config.yaml.test

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.saveable.SaveableCommented
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A load reads the file: it never runs the save of the model nor a private constructor. */
class YamlLoadSideEffectsTest {
    @TempDir
    lateinit var tempDir: Path

    class CountingSaveable : SaveableCommented {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1
        var value: String = "default"

        override fun save(config: CommentedConfig) {
            saveCalls++
            config.set<Int>("version", version)
            config.set<String>("value", value)
        }

        override fun load(config: UnmodifiableCommentedConfig) {
            version = config.getOrElse("version", 1)
            value = config.getOrElse("value", "default")
        }

        companion object {
            @JvmStatic
            var saveCalls = 0
        }
    }

    class PrivateConstructor private constructor() {
        var name: String = "default"

        init {
            constructorCalls++
        }

        constructor(name: String) : this() {
            this.name = name
        }

        companion object {
            @JvmStatic
            var constructorCalls = 0
        }
    }

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun saveableFile(name: String): Path {
        val path = tempDir.resolve(name)
        Files.writeString(path, "version: 1\nvalue: custom\nnmae: typo\n")
        return path
    }

    @BeforeEach
    fun resetCounters() {
        CountingSaveable.saveCalls = 0
        PrivateConstructor.constructorCalls = 0
    }

    @Test
    fun `load never calls the save of a Saveable model`() {
        val ntConfig = newNtConfig()
        val path = saveableFile("load.yml")

        ntConfig.load(path, CountingSaveable::class.java)
        ntConfig.load(path, CountingSaveable())

        assertEquals(0, CountingSaveable.saveCalls)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a strict load never calls the save of a Saveable model`() {
        val ntConfig = newNtConfig()
        val path = saveableFile("strict.yml")

        ntConfig.load(path, CountingSaveable::class.java, Strictness.STRICT)
        ntConfig.load(path, CountingSaveable(), Strictness.STRICT)

        assertEquals(0, CountingSaveable.saveCalls)
    }

    @Test
    fun `migrateAndLoad without a write never calls the save of a Saveable model`() {
        val ntConfig = newNtConfig()
        val path = saveableFile("migrate.yml")

        val result = ntConfig.migrateAndLoad(path, CountingSaveable::class.java, CountingSaveable())

        assertEquals(false, result.wasMigrated())
        assertEquals("custom", result.config.value)
        assertEquals(0, CountingSaveable.saveCalls)
    }

    @Test
    fun `the unknown keys of a Saveable are still reported by the next save`() {
        val ntConfig = newNtConfig()
        val path = saveableFile("save.yml")

        ntConfig.save(path, ntConfig.load(path, CountingSaveable::class.java)).close()

        val warning = warnings.single()
        assertEquals(listOf("$.nmae"), warning.unknownKeys())
        assertTrue(warning.removing())
    }

    @Test
    fun `a strict load into an instance never runs a private constructor`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("private.yml")
        Files.writeString(path, "name: custom\n")
        val instance = PrivateConstructor("given")
        PrivateConstructor.constructorCalls = 0

        ntConfig.load(path, instance, Strictness.STRICT)

        assertEquals("custom", instance.name)
        assertEquals(0, PrivateConstructor.constructorCalls)
    }
}
