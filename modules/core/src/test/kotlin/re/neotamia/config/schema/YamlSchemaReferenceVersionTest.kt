package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ConfigMigrationStep
import re.neotamia.config.schemaJsonValue
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Validator
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Version 2 of a model. */
class ServerV2 {
    @ConfigVersion
    var version: Int = 2
    var name: String = "server"
}

/**
 * Version 3 of the same model: one key more. The key is skipped while null, so that a plain `load` of a
 * version 2 file (which lacks it) succeeds, as a load without migration does for such keys.
 */
class ServerV3 {
    @ConfigVersion(defaultVersion = "2")
    var version: Int = 3
    var name: String = "server"

    @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
    var port: Int? = null
}

/** A version text that is neither an integer nor major.minor.patch. */
class BadVersionModel {
    @ConfigVersion
    var version: String = "1.2"
}

/** A negative version. */
class NegativeVersionModel {
    @ConfigVersion
    var version: Int = -1
}

/** A version with leading zeros, kept as written. */
class LeadingZeroVersionModel {
    @ConfigVersion
    var version: String = "007"
}

class YamlSchemaReferenceVersionTest {
    @TempDir
    lateinit var dir: Path

    private val yaml = YamlFormat.defaultInstance()
    private val prefix = "yaml-language-server: \$schema="
    private val reference = SchemaReference.of("https://example.org/schemas", "server")
    private val v2Line = "# yaml-language-server: \$schema=https://example.org/schemas/server-v2.schema.json"
    private val v3Line = "# yaml-language-server: \$schema=https://example.org/schemas/server-v3.schema.json"

    private fun ntConfig(): NTConfig =
        NTConfig().also {
            it.registerFormat(yaml, SchemaReferenceStyle.headerLine(prefix), "yml")
            it.migrationManager = ConfigMigrationManager(BackupManager(dir.resolve("backups")))
        }

    private fun v2Config(): NTConfig = ntConfig().also { it.setSchemaReference(ServerV2::class.java, reference) }

    private fun v3Config(): NTConfig =
        ntConfig().also {
            it.setSchemaReference(ServerV3::class.java, reference)
            it.registerMigrationSteps(ServerV3::class.java, ConfigMigrationStep("2", "3") { config -> config.set<Any>("port", 25566) })
        }

    private fun referenceLines(file: Path): List<String> = file.readLines().filter { it.contains(prefix) }

    /** Whether the file, read back with night-config, validates against the schema of [type] with no anomaly. */
    private fun <T : Any> validates(
        file: Path,
        ntConfig: NTConfig,
        type: Class<T>,
    ): List<Any> {
        val read = FileConfig.of(file, yaml).also { it.load() }
        try {
            return Validator.of(ntConfig.generateSchema(type, yaml).document()).validate(schemaJsonValue(read)).anomalies()
        } finally {
            read.close()
        }
    }

    @Test
    fun `the reference names the version of the model`() {
        val ntConfig =
            ntConfig().also {
                it.setSchemaReference(VersionedModel::class.java, reference)
                it.setSchemaReference(SemanticVersionedModel::class.java, reference)
                it.setSchemaReference(PlainModel::class.java, reference)
            }
        val int = dir.resolve("int.yml").also { ntConfig.save(it, VersionedModel()).close() }
        val semantic = dir.resolve("semantic.yml").also { ntConfig.save(it, SemanticVersionedModel()).close() }
        val plain = dir.resolve("plain.yml").also { ntConfig.save(it, PlainModel()).close() }
        assertEquals("# yaml-language-server: \$schema=https://example.org/schemas/server-v3.schema.json", int.readLines()[0])
        assertEquals("# yaml-language-server: \$schema=https://example.org/schemas/server-v1.2.0.schema.json", semantic.readLines()[0])
        assertEquals("# yaml-language-server: \$schema=https://example.org/schemas/server.schema.json", plain.readLines()[0])
    }

    @Test
    fun `a file written by version 2 and never rewritten keeps its v2 reference`() {
        val file = dir.resolve("server.yml")
        v2Config().save(file, ServerV2()).close()
        assertEquals(v2Line, file.readLines()[0])
        assertEquals(emptyList(), validates(file, v2Config(), ServerV2::class.java))
    }

    @Test
    fun `a v2 file loaded and saved by version 3 without migration references v3 and validates against it`() {
        val file = dir.resolve("server.yml")
        v2Config().save(file, ServerV2()).close()
        val ntConfig = v3Config()
        val loaded = ntConfig.load(file, ServerV3::class.java)
        assertEquals(2, loaded.version)
        // A key version 3 added: the v2 schema, closed, refuses it; the reference names v3 (R19).
        loaded.port = 25566
        ntConfig.save(file, loaded).close()
        assertEquals(listOf(v3Line), referenceLines(file))
        assertEquals(v3Line, file.readLines()[0])
        assertTrue(file.readText().contains("version: 2"), file.readText())
        assertEquals(emptyList(), validates(file, ntConfig, ServerV3::class.java))
        assertTrue(validates(file, v2Config(), ServerV2::class.java).isNotEmpty(), "the v2 schema refuses the key v3 added")
    }

    @Test
    fun `loadAndUpdate writes the reference of the current version`() {
        val file = dir.resolve("updated.yml")
        v2Config().save(file, ServerV2()).close()
        v3Config().loadAndUpdate(file, ServerV3::class.java, ServerV3())
        assertEquals(listOf(v3Line), referenceLines(file))
        assertEquals(v3Line, file.readLines()[0])
    }

    @Test
    fun `an invalid or negative version is refused, naming the model, and leading zeros are kept`() {
        for (model in listOf(BadVersionModel(), NegativeVersionModel())) {
            @Suppress("UNCHECKED_CAST")
            val type = model.javaClass as Class<Any>
            val reference = assertThrows<NTConfigException> { ntConfig().setSchemaReference(type, model, reference) }
            assertTrue(reference.message!!.contains(type.name), reference.message)
            val generation = assertThrows<NTConfigException> { ntConfig().generateSchema(type, model, yaml) }
            assertTrue(generation.message!!.contains(type.name), generation.message)
        }
        val ntConfig = ntConfig().also { it.setSchemaReference(LeadingZeroVersionModel::class.java, reference) }
        val file = dir.resolve("zeros.yml")
        ntConfig.save(file, LeadingZeroVersionModel()).close()
        assertEquals("# yaml-language-server: \$schema=https://example.org/schemas/server-v007.schema.json", file.readLines()[0])
    }

    @Test
    fun `after a migration the reference names v3, on one line, over ten cycles`() {
        val file = dir.resolve("server.yml")
        v2Config().save(file, ServerV2()).close()
        v3Config().migrateAndLoad(file, ServerV3::class.java, ServerV3())
        assertEquals(listOf(v3Line), referenceLines(file))
        assertEquals(v3Line, file.readLines()[0])
        repeat(10) {
            val ntConfig = v3Config()
            val result = ntConfig.migrateAndLoad(file, ServerV3::class.java, ServerV3())
            ntConfig.save(file, result.config).close()
        }
        assertEquals(listOf(v3Line), referenceLines(file))
        assertEquals(emptyList(), validates(file, v3Config(), ServerV3::class.java))
    }

    @Test
    fun `a file without a version key references the current version`() {
        val file = dir.resolve("server.yml")
        file.writeText("name: old\n")
        v3Config().migrateAndLoad(file, ServerV3::class.java, ServerV3())
        assertEquals(v3Line, file.readLines()[0])
    }

    @Test
    fun `absolute and relative locations give the references of the contract`() {
        val cases =
            listOf(
                Triple(SchemaReference.of("https://example.org/schemas", "myplugin"), VersionedModel(), "https://example.org/schemas/myplugin-v3.schema.json"),
                Triple(
                    SchemaReference.of("https://example.org/schemas/", "myplugin"),
                    SemanticVersionedModel(),
                    "https://example.org/schemas/myplugin-v1.2.0.schema.json",
                ),
                Triple(SchemaReference.of("../schemas", "myplugin"), PlainModel(), "../schemas/myplugin.schema.json"),
            )
        for ((index, case) in cases.withIndex()) {
            val (location, model, expected) = case
            val ntConfig = ntConfig()
            @Suppress("UNCHECKED_CAST")
            ntConfig.setSchemaReference(model.javaClass as Class<Any>, model, location)
            val file = dir.resolve("case-$index.yml")
            ntConfig.save(file, model).close()
            assertEquals("# $prefix$expected", file.readLines()[0])
        }
    }
}
