package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.Strictness
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import java.lang.reflect.Type
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A type written by a type adapter has the keys the adapter writes, not the keys of its fields. */
class YamlTypeAdapterUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class Loc(var x: Int = 0, var y: Int = 0)

    class LocAdapter : TypeAdapter<Loc, Config> {
        override fun canHandle(type: Type): Boolean = type == Loc::class.java

        override fun serialize(value: Loc, type: Type, ctx: SerializerContext): Config =
            ctx.createConfig().also { it.set<String>("pos", "${value.x},${value.y}") }

        override fun deserialize(value: Config, type: Type, ctx: DeserializerContext): Loc {
            val parts = value.get<String>("pos")!!.split(",")
            return Loc(parts[0].toInt(), parts[1].toInt())
        }
    }

    class World {
        var name: String = "w"

        @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
        var spawn: Loc? = null

        var homes: List<Loc> = emptyList()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.registerTypeAdapter(LocAdapter())
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { reports.add(it.unknownKeys()) }
        return ntConfig
    }

    private fun worldFile(name: String): Path {
        val path = tempDir.resolve(name)
        Files.writeString(path, "name: w\nspawn:\n  pos: \"1,2\"\nhomes:\n  - pos: \"3,4\"\n")
        return path
    }

    @Test
    fun `an omitted section and an emptied list of an adapted type report nothing`() {
        val ntConfig = newNtConfig()
        val path = worldFile("world.yml")

        ntConfig.save(path, World()).close()

        assertTrue(reports.isEmpty(), reports.toString())
        assertFalse(tempDir.resolve("backups").exists())
    }

    @Test
    fun `strict mode saves an omitted section and an emptied list of an adapted type`() {
        val ntConfig = newNtConfig()
        val path = worldFile("world-strict.yml")

        ntConfig.save(path, World(), Strictness.STRICT).close()

        assertTrue(reports.isEmpty(), reports.toString())
    }

    @Test
    fun `a typo next to an adapted section is still reported`() {
        val ntConfig = newNtConfig()
        val path = worldFile("world-typo.yml")
        Files.writeString(path, Files.readString(path) + "nmae: typo\n")

        ntConfig.save(path, World()).close()

        assertEquals(listOf(listOf("$.nmae")), reports)
    }
}
