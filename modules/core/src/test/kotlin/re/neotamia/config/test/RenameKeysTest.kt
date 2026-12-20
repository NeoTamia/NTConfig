package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ConfigMigrationStep
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords
import re.neotamia.nightconfig.yaml.YamlFormat
import java.lang.reflect.Type
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ConfigMigrationHelpers.renameKeys moves a file from one naming convention to another. */
class RenameKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class Server {
        var hostName: String = "localhost"
        var maxPlayers: Int = 10
    }

    class Rank {
        var displayName: String = "member"
        var sortOrder: Int = 0
    }

    class Coords(var posX: Int = 0, var posY: Int = 0)

    /** Writes the coordinates as a section whose keys are its own, not those of the fields. */
    class CoordsAdapter : TypeAdapter<Coords, Config> {
        override fun canHandle(type: Type): Boolean = type == Coords::class.java

        override fun serialize(value: Coords, type: Type, ctx: SerializerContext): Config =
            ctx.createConfig().also {
                it.set<Int>("posX", value.posX)
                it.set<Int>("posY", value.posY)
            }

        override fun deserialize(value: Config, type: Type, ctx: DeserializerContext): Coords =
            Coords(value.get<Int>("posX")!!, value.get<Int>("posY")!!)
    }

    class Network {
        @ConfigVersion(defaultVersion = "2")
        var configVersion: Int = 2

        var serverName: String = "main"
        var mainServer: Server = Server()
        var rankList: List<Rank> = listOf(Rank())
        var playerHomes: Map<String, Server> = mapOf()
        var welcomeTexts: Map<String, String> = mapOf()

        @SerdeKey("legacyId")
        var legacyIdentifier: String = "none"

        var spawnPoint: Coords = Coords()
    }

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerTypeAdapter(CoordsAdapter())
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        ntConfig.registerMigrationSteps(
            Network::class.java,
            ConfigMigrationStep("1", "2", { config ->
                ConfigMigrationHelpers.renameKeys(config, Network::class.java, NamingStrategy.CAMEL_CASE, NamingStrategy.KEBAB_CASE, ntConfig::hasTypeAdapter)
            }, "camelCase to kebab-case"),
        )
        return ntConfig
    }

    private fun readTree(path: Path): Map<String, Any?> = FileConfig.builder(path).sync().build().use { file ->
        file.load()
        toMap(file)
    }

    private fun toMap(value: Any?): Any? = when (value) {
        is UnmodifiableConfig -> value.valueMap().mapValues { (_, item) -> toMap(item) }
        is List<*> -> value.map { toMap(it) }
        else -> value
    }

    @Suppress("UNCHECKED_CAST")
    private fun toMap(config: UnmodifiableConfig): Map<String, Any?> = toMap(config as Any?) as Map<String, Any?>

    @Test
    fun `a camelCase file migrates to kebab-case with its values and comments`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("network.yml")
        Files.writeString(
            path,
            """
            configVersion: 1
            # the name shown in the list
            serverName: lobby
            mainServer:
              # where to connect
              hostName: example.org
              maxPlayers: 50
            rankList:
              - displayName: admin
                sortOrder: 1
              - displayName: guest
                sortOrder: 2
            playerHomes:
              aliceHome:
                hostName: alice.example.org
                maxPlayers: 2
            welcomeTexts:
              firstJoin: Hello
            legacyId: abc
            spawnPoint:
              posX: 3
              posY: 4
            """.trimIndent() + "\n",
        )

        val result = ntConfig.migrateAndLoad(path, Network::class.java, Network())

        assertTrue(result.wasMigrated())
        val network = result.config()
        assertEquals("lobby", network.serverName)
        assertEquals("example.org", network.mainServer.hostName)
        assertEquals(50, network.mainServer.maxPlayers)
        assertEquals(listOf("admin", "guest"), network.rankList.map { it.displayName })
        assertEquals(listOf(1, 2), network.rankList.map { it.sortOrder })
        assertEquals("alice.example.org", network.playerHomes.getValue("aliceHome").hostName)
        assertEquals(mapOf("firstJoin" to "Hello"), network.welcomeTexts)
        assertEquals("abc", network.legacyIdentifier)
        assertEquals(3, network.spawnPoint.posX)

        assertEquals(
            mapOf(
                "config-version" to 2,
                "server-name" to "lobby",
                "main-server" to mapOf("host-name" to "example.org", "max-players" to 50),
                "rank-list" to listOf(
                    mapOf("display-name" to "admin", "sort-order" to 1),
                    mapOf("display-name" to "guest", "sort-order" to 2),
                ),
                "player-homes" to mapOf("aliceHome" to mapOf("host-name" to "alice.example.org", "max-players" to 2)),
                "welcome-texts" to mapOf("firstJoin" to "Hello"),
                "legacyId" to "abc",
                "spawn-point" to mapOf("posX" to 3, "posY" to 4),
            ),
            readTree(path),
        )
        val text = path.readText()
        assertTrue(text.contains("# the name shown in the list\nserver-name: lobby"), text)
        assertTrue(text.contains("  # where to connect\n  host-name: example.org"), text)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `an existing target key is kept and the source is left in place`() {
        val config = Config.inMemory()
        config.set<String>(listOf("serverName"), "old")
        config.set<String>(listOf("server-name"), "new")
        config.set<String>(listOf("unknownKey"), "kept")

        val renamed = ConfigMigrationHelpers.renameKeys(config, Network::class.java, NamingStrategy.CAMEL_CASE, NamingStrategy.KEBAB_CASE)

        assertEquals(0, renamed)
        assertEquals(mapOf("serverName" to "old", "server-name" to "new", "unknownKey" to "kept"), toMap(config))
    }

    class Skipping {
        var keptField: String = "a"

        @Transient
        var transientField: String = "b"

        @SerdeSkip
        var skippedField: String = "c"
    }

    class Worded {
        @SerdeWords("max", "hp", "value")
        var maxHPValue: Int = 5

        @SerdeConfig(comments = [SerdeComment("a blank key follows the strategy")])
        var serverName: String = "main"

        @SerdeKey("legacyId")
        var legacyIdentifier: String = "none"
    }

    @Test
    fun `the words of SerdeWords and a blank SerdeConfig key are renamed`() {
        val config = Config.inMemory()
        config.set<Int>(listOf("maxHpValue"), 5)
        config.set<String>(listOf("serverName"), "main")
        config.set<String>(listOf("legacyId"), "abc")

        val renamed = ConfigMigrationHelpers.renameKeys(config, Worded::class.java, NamingStrategy.CAMEL_CASE, NamingStrategy.KEBAB_CASE)

        // `@SerdeWords` and a blank `@SerdeConfig` key follow the strategy; `@SerdeKey` does not.
        assertEquals(2, renamed)
        assertEquals(mapOf("max-hp-value" to 5, "server-name" to "main", "legacyId" to "abc"), toMap(config))
    }

    @Test
    fun `fields serde ignores are not renamed`() {
        val config = Config.inMemory()
        for (key in listOf("keptField", "transientField", "skippedField")) config.set<String>(listOf(key), key)

        val renamed = ConfigMigrationHelpers.renameKeys(config, Skipping::class.java, NamingStrategy.CAMEL_CASE, NamingStrategy.SNAKE_CASE)

        assertEquals(1, renamed)
        assertEquals(setOf("kept_field", "transientField", "skippedField"), config.valueMap().keys)
    }

    @Test
    fun `without the predicate the value of an adapted type is walked`() {
        val config = Config.inMemory()
        val spawn = Config.inMemory()
        spawn.set<Int>(listOf("posX"), 1)
        config.set<Config>(listOf("spawnPoint"), spawn)

        // IDENTITY, the strategy the file was written with: its keys are the field names as they are.
        ConfigMigrationHelpers.renameKeys(config, Network::class.java, NamingStrategy.IDENTITY, NamingStrategy.KEBAB_CASE)

        assertEquals(mapOf("spawn-point" to mapOf("pos-x" to 1)), toMap(config))
    }

    @Test
    fun `comments move with a renamed key of a commented config`() {
        val config = CommentedConfig.inMemory()
        config.set<String>(listOf("serverName"), "lobby")
        config.setComment(listOf("serverName"), " the name")

        val renamed = ConfigMigrationHelpers.renameKeys(config, Network::class.java, NamingStrategy.CAMEL_CASE, NamingStrategy.KEBAB_CASE)

        assertEquals(1, renamed)
        assertEquals(" the name", config.getComment(listOf("server-name")))
        assertEquals("lobby", config.get<String>(listOf("server-name")))
    }
}
