package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A file written under another naming convention keeps its version: the version key is looked up
 * under the other built-in strategies when neither its key nor the raw field name is present.
 */
class VersionKeyConventionTest {
    @TempDir
    lateinit var tempDir: Path

    open class Profile {
        @ConfigVersion(defaultVersion = "4")
        var configVersion: Int = 4

        var displayName: String = "default"
    }

    class Shadowed {
        @ConfigVersion(defaultVersion = "4")
        var configVersion: Int = 4

        @SerdeKey("config_version")
        var oldSchema: Int = 7

        var displayName: String = "default"
    }

    class Inherited : Profile() {
        var extraName: String = "extra"
    }

    /** Records that it ran, and optionally runs an action. */
    class Step(
        private val from: String,
        private val to: String,
        private val ran: MutableList<String>,
        private val action: (Config) -> Unit = {},
    ) : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion(from)

        override fun toVersion(): MigrationVersion = MigrationVersion(to)

        override fun migrate(config: Config) {
            ran.add("$from->$to")
            action(config)
        }
    }

    private val warnings = mutableListOf<NTConfigWarning>()
    private val ran = mutableListOf<String>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun readKeys(path: Path): Map<String, Any?> = FileConfig.builder(path).sync().build().use { file ->
        file.load()
        file.valueMap().toMap()
    }

    @Test
    fun `a kebab-case version stays found when json switches to identity`() {
        val ntConfig = newNtConfig()
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.IDENTITY)
        ntConfig.registerMigrationSteps(
            Profile::class.java,
            Step("1", "2", ran),
            Step("2", "3", ran),
            Step("3", "4", ran) { ConfigMigrationHelpers.renameKeys(it, Profile::class.java, NamingStrategy.KEBAB_CASE, NamingStrategy.IDENTITY) },
        )
        val path = tempDir.resolve("profile.json")
        Files.writeString(path, """{"config-version": 3, "display-name": "kept"}""")

        val result = ntConfig.migrateAndLoad(path, Profile::class.java, Profile())

        assertEquals(listOf("3->4"), ran)
        assertEquals(MigrationVersion("3"), result.oldVersion())
        assertEquals("kept", result.config().displayName)
        assertEquals(mapOf("configVersion" to 4, "displayName" to "kept"), readKeys(path))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a snake_case version is found and moved by a renameKeys step`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(
            Profile::class.java,
            Step("1", "2", ran),
            Step("2", "3", ran),
            Step("3", "4", ran) { ConfigMigrationHelpers.renameKeys(it, Profile::class.java, NamingStrategy.SNAKE_CASE, NamingStrategy.KEBAB_CASE) },
        )
        val path = tempDir.resolve("profile.yml")
        Files.writeString(path, "config_version: 3\ndisplay_name: kept\n")

        val result = ntConfig.migrateAndLoad(path, Profile::class.java, Profile())

        assertEquals(listOf("3->4"), ran)
        assertEquals(MigrationVersion("3"), result.oldVersion())
        assertEquals("kept", result.config().displayName)
        assertEquals(mapOf("config-version" to 4, "display-name" to "kept"), readKeys(path))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a version found under another convention is moved without a migration step`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("current.yml")
        Files.writeString(path, "config_version: 4\ndisplay-name: kept\n")

        val result = ntConfig.loadAndUpdate(path, Profile::class.java, Profile())

        assertEquals(MigrationVersion("4"), result.oldVersion())
        assertEquals(mapOf("config-version" to 4, "display-name" to "kept"), readKeys(path))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `variants holding different versions fail instead of guessing`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(Profile::class.java, Step("1", "2", ran), Step("2", "3", ran), Step("3", "4", ran))
        val path = tempDir.resolve("conflict.yml")
        Files.writeString(path, "config_version: 2\nConfigVersion: 3\ndisplay-name: kept\n")
        val original = path.readBytes()

        val error = assertFailsWith<NTConfigException> { ntConfig.migrateAndLoad(path, Profile::class.java, Profile()) }

        assertTrue(error.message!!.contains("config_version") && error.message!!.contains("ConfigVersion"), error.message)
        assertTrue(ran.isEmpty())
        assertContentEquals(original, path.readBytes())
    }

    @Test
    fun `a stale variant beside the version key is an unknown key`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("stale.yml")
        Files.writeString(path, "config-version: 4\nconfig_version: 1\ndisplay-name: kept\n")

        val result = ntConfig.migrateAndLoad(path, Profile::class.java, Profile())

        assertEquals(MigrationVersion("4"), result.oldVersion())
        assertEquals(listOf("$.config_version"), result.unknownKeys())
    }

    @Test
    fun `a variant that is the key of another field is not the version`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(Shadowed::class.java, Step("3", "4", ran))
        val path = tempDir.resolve("shadowed.yml")
        Files.writeString(path, "config_version: 3\ndisplay-name: kept\n")

        val result = ntConfig.migrateAndLoad(path, Shadowed::class.java, Shadowed())

        assertTrue(ran.isEmpty(), ran.toString())
        assertEquals(MigrationVersion("4"), result.oldVersion())
        assertEquals(3, result.config().oldSchema)
        assertEquals(mapOf("config-version" to 4, "config_version" to 3, "display-name" to "kept"), readKeys(path))
        // Spec 002 (research R27): the absent version key is filled from the template, and warned.
        val filled = warnings.single().report().anomalies().single()
        assertEquals("ntconfig:default-filled", filled.category().code())
        assertEquals("$['config-version']", filled.path().toString())
    }

    @Test
    fun `an inherited version field is found`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(Inherited::class.java, Step("3", "4", ran))
        val path = tempDir.resolve("inherited.yml")
        Files.writeString(path, "config-version: 3\ndisplay-name: kept\nextra-name: x\n")

        val result = ntConfig.migrateAndLoad(path, Inherited::class.java, Inherited())

        assertEquals(listOf("3->4"), ran)
        assertEquals(MigrationVersion("3"), result.oldVersion())
        assertEquals(4, readKeys(path)["config-version"])
        assertTrue(warnings.isEmpty(), warnings.toString())
    }
}
