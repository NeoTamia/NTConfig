package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.ObjectDeserializer
import re.neotamia.nightconfig.core.serde.ObjectSerializer
import re.neotamia.nightconfig.core.serde.SerdeContext
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.lang.reflect.Type
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A naming strategy per format: YAML stays in kebab-case while JSON is set to camelCase. */
class NamingStrategyPerFormatTest {
    @TempDir
    lateinit var tempDir: Path

    class Section {
        var displayName: String = "lobby"
    }

    class Settings {
        var serverName: String = "main"
        var maxPlayers: Int = 20
        var section: Section = Section()
    }

    class VersionedSettings {
        @ConfigVersion(defaultVersion = "2")
        var configVersion: Int = 2

        var serverName: String = "default"
    }

    class Coords(var x: Int = 0, var y: Int = 0)

    class CoordsAdapter : TypeAdapter<Coords, String> {
        override fun canHandle(type: Type): Boolean = type == Coords::class.java

        override fun serialize(value: Coords, type: Type, ctx: SerializerContext): String = "${value.x},${value.y}"

        override fun deserialize(value: String, type: Type, ctx: DeserializerContext): Coords {
            val parts = value.split(",")
            return Coords(parts[0].toInt(), parts[1].toInt())
        }
    }

    class Spawn {
        var spawnPoint: Coords = Coords(1, 2)
    }

    /** Sets the server name under the key of the strategy of the file, which the step is told. */
    class ServerNameStep(private val key: String) : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: Config) {
            config.set<String>(listOf(key), "migrated")
        }
    }

    private val warnings: MutableList<NTConfigWarning> = Collections.synchronizedList(mutableListOf())

    private fun newNtConfig(ntConfig: NTConfig = NTConfig()): NTConfig {
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.CAMEL_CASE)
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun readTree(path: Path): Map<String, Any?> = FileConfig.builder(path).sync().build().use { file ->
        file.load()
        toMap(file)
    }

    private fun toMap(config: UnmodifiableConfig): Map<String, Any?> =
        config.valueMap().mapValues { (_, value) -> if (value is UnmodifiableConfig) toMap(value) else value }

    @Test
    fun `yaml is written in kebab-case and json in camelCase by the same instance`() {
        val ntConfig = newNtConfig()
        val yaml = tempDir.resolve("settings.yml")
        val json = tempDir.resolve("settings.json")

        ntConfig.save(yaml, Settings()).close()
        ntConfig.save(json, Settings()).close()

        assertEquals(
            mapOf("server-name" to "main", "max-players" to 20, "section" to mapOf("display-name" to "lobby")),
            readTree(yaml),
        )
        assertEquals(
            mapOf("serverName" to "main", "maxPlayers" to 20, "section" to mapOf("displayName" to "lobby")),
            readTree(json),
        )
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `both formats round-trip their values`() {
        val ntConfig = newNtConfig()
        val settings = Settings().apply {
            serverName = "survival"
            maxPlayers = 64
            section.displayName = "spawn"
        }
        for (name in listOf("round.yml", "round.json")) {
            val path = tempDir.resolve(name)
            ntConfig.save(path, settings).close()

            val loaded = ntConfig.load(path, Settings::class.java)

            assertEquals("survival", loaded.serverName, name)
            assertEquals(64, loaded.maxPlayers, name)
            assertEquals("spawn", loaded.section.displayName, name)
        }
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `the unknown keys are detected with the strategy of the format`() {
        val ntConfig = newNtConfig()
        val yaml = tempDir.resolve("unknown.yml")
        val json = tempDir.resolve("unknown.json")
        Files.writeString(yaml, "server-name: a\nmax-players: 1\nsection:\n  display-name: b\n  dispaly-name: typo\n")
        Files.writeString(json, """{"serverName": "a", "maxPlayers": 1, "section": {"displayName": "b", "dispalyName": "typo"}}""")

        ntConfig.load(yaml, Settings::class.java)
        ntConfig.load(json, Settings::class.java)

        // Spec 002: a load reports its unknown keys in a VALIDATION warning, as the paths of NTSchema.
        assertEquals(listOf(NTConfigWarning.Kind.VALIDATION, NTConfigWarning.Kind.VALIDATION), warnings.map { it.kind() })
        assertEquals(listOf(listOf("$.section['dispaly-name']"), listOf("$.section.dispalyName")), warnings.map { it.unknownKeys() })
    }

    @Test
    fun `a migration reads and writes the version key of the strategy of the format`() {
        val ntConfig = newNtConfig()
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.SNAKE_CASE)
        val yaml = tempDir.resolve("migrate.yml")
        val json = tempDir.resolve("migrate.json")
        Files.writeString(yaml, "config-version: 1\nserver-name: old\n")
        Files.writeString(json, """{"config_version": 1, "server_name": "old"}""")

        ntConfig.registerMigrationSteps(VersionedSettings::class.java, ServerNameStep("server-name"))
        val yamlResult = ntConfig.migrateAndLoad(yaml, VersionedSettings::class.java, VersionedSettings())
        ntConfig.migrationManager.migrationRegistry.clear(VersionedSettings::class.java)
        ntConfig.registerMigrationSteps(VersionedSettings::class.java, ServerNameStep("server_name"))
        val jsonResult = ntConfig.migrateAndLoad(json, VersionedSettings::class.java, VersionedSettings())

        assertTrue(yamlResult.wasMigrated())
        assertTrue(jsonResult.wasMigrated())
        assertEquals("migrated", yamlResult.config().serverName)
        assertEquals("migrated", jsonResult.config().serverName)
        assertEquals(mapOf("config-version" to 2, "server-name" to "migrated"), readTree(yaml))
        assertEquals(mapOf("config_version" to 2, "server_name" to "migrated"), readTree(json))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `the effective strategy follows the type of the format`() {
        val ntConfig = newNtConfig()

        assertEquals(NamingStrategy.KEBAB_CASE, ntConfig.namingStrategy)
        assertEquals(NamingStrategy.CAMEL_CASE, ntConfig.getNamingStrategy(JsonFormat.fancyInstance()))
        assertEquals(NamingStrategy.CAMEL_CASE, ntConfig.getNamingStrategy(JsonFormat.minimalInstance()))
        assertEquals(NamingStrategy.KEBAB_CASE, ntConfig.getNamingStrategy(YamlFormat.defaultInstance()))
        assertEquals(NamingStrategy.KEBAB_CASE, ntConfig.getNamingStrategy(null))
        assertNotSame(ntConfig.getSerdeContext(JsonFormat.fancyInstance()), ntConfig.getSerdeContext(YamlFormat.defaultInstance()))
        assertSame(ntConfig.serdeContext, ntConfig.getSerdeContext(YamlFormat.defaultInstance()))

        assertTrue(ntConfig.clearNamingStrategy(JsonFormat::class.java))
        assertFalse(ntConfig.clearNamingStrategy(JsonFormat::class.java))

        assertEquals(NamingStrategy.KEBAB_CASE, ntConfig.getNamingStrategy(JsonFormat.fancyInstance()))
    }

    @Test
    fun `the default strategy applies to the formats without their own`() {
        val ntConfig = newNtConfig()
        ntConfig.setNamingStrategy(NamingStrategy.SNAKE_CASE)
        val yaml = tempDir.resolve("snake.yml")
        val json = tempDir.resolve("snake.json")

        ntConfig.save(yaml, Settings()).close()
        ntConfig.save(json, Settings()).close()

        assertEquals(setOf("server_name", "max_players", "section"), readTree(yaml).keys)
        assertEquals(setOf("serverName", "maxPlayers", "section"), readTree(json).keys)
    }

    @Test
    fun `a single serde context refuses a format strategy other than the default`() {
        val ntConfig = NTConfig(SerdeContext.builder().build())

        assertFailsWith<IllegalStateException> { ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.CAMEL_CASE) }
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.KEBAB_CASE)
        assertFailsWith<IllegalStateException> { ntConfig.setNamingStrategy(NamingStrategy.CAMEL_CASE) }
        assertEquals(NamingStrategy.KEBAB_CASE, ntConfig.namingStrategy)
    }

    @Test
    fun `a single serde context follows the default strategy`() {
        val context = SerdeContext.builder().build()
        val ntConfig = NTConfig(context)
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.setNamingStrategy(NamingStrategy.SNAKE_CASE)
        val json = tempDir.resolve("fixed.json")

        ntConfig.save(json, Settings()).close()

        assertSame(context, ntConfig.serdeContext)
        assertEquals(setOf("server_name", "max_players", "section"), readTree(json).keys)
    }

    @Test
    fun `builders are derived per strategy and keep the type adapters`() {
        val ntConfig = newNtConfig(NTConfig(ObjectSerializer.builder(), ObjectDeserializer.builder()))
        ntConfig.registerTypeAdapter(CoordsAdapter())
        val yaml = tempDir.resolve("spawn.yml")
        val json = tempDir.resolve("spawn.json")
        val spawn = Spawn().apply { spawnPoint = Coords(3, 4) }

        ntConfig.save(yaml, spawn).close()
        ntConfig.save(json, spawn).close()

        assertEquals(mapOf("spawn-point" to "3,4"), readTree(yaml))
        assertEquals(mapOf("spawnPoint" to "3,4"), readTree(json))
        assertEquals(4, ntConfig.load(json, Spawn::class.java).spawnPoint.y)
        assertEquals(3, ntConfig.load(yaml, Spawn::class.java).spawnPoint.x)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a type adapter registered after the contexts were built applies to them`() {
        val ntConfig = newNtConfig()
        val yamlContext = ntConfig.getSerdeContext(YamlFormat.defaultInstance())
        val jsonContext = ntConfig.getSerdeContext(JsonFormat.fancyInstance())
        ntConfig.registerTypeAdapter(CoordsAdapter())
        val yaml = tempDir.resolve("late.yml")
        val json = tempDir.resolve("late.json")

        ntConfig.save(yaml, Spawn()).close()
        ntConfig.save(json, Spawn()).close()

        assertSame(yamlContext, ntConfig.getSerdeContext(YamlFormat.defaultInstance()))
        assertSame(jsonContext, ntConfig.getSerdeContext(JsonFormat.fancyInstance()))
        assertEquals(mapOf("spawn-point" to "1,2"), readTree(yaml))
        assertEquals(mapOf("spawnPoint" to "1,2"), readTree(json))
    }

    @Test
    fun `concurrent saves of yaml and json never mix their strategies`() {
        val ntConfig = newNtConfig()
        val threads = 8
        val iterations = 50
        val executor = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val failures: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())
        try {
            val futures = (0 until threads).map { thread ->
                executor.submit {
                    start.await()
                    val extension = if (thread % 2 == 0) "yml" else "json"
                    val expected = if (extension == "yml") setOf("server-name", "max-players", "section") else setOf("serverName", "maxPlayers", "section")
                    val path = tempDir.resolve("concurrent-$thread.$extension")
                    repeat(iterations) { iteration ->
                        try {
                            ntConfig.save(path, Settings().apply { maxPlayers = iteration }).close()
                            assertEquals(expected, readTree(path).keys, "$path at $iteration")
                            assertEquals(iteration, ntConfig.load(path, Settings::class.java).maxPlayers)
                        } catch (e: Throwable) {
                            failures.add(e)
                        }
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(60, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }

        assertTrue(failures.isEmpty(), failures.firstOrNull()?.toString())
        assertTrue(warnings.isEmpty(), warnings.toString())
    }
}
