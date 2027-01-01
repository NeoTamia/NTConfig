package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SchemaReleaseTest {
    @TempDir
    lateinit var dir: Path

    private val yaml = YamlFormat.defaultInstance()
    private val reference = SchemaReference.of("schemas", "myplugin")

    private fun ntConfig(): NTConfig = NTConfig().also { it.registerFormat(yaml, "yml") }

    @Test
    fun `the version of a generated schema is the version of the default instance`() {
        assertEquals(MigrationVersion(3), ntConfig().generateSchema(VersionedModel::class.java, yaml).version().get())
        assertEquals(MigrationVersion("1.2.0"), ntConfig().generateSchema(SemanticVersionedModel::class.java, yaml).version().get())
        val given = VersionedModel().also { it.version = 7 }
        assertEquals(MigrationVersion(7), ntConfig().generateSchema(VersionedModel::class.java, given, yaml).version().get())
        assertFalse(ntConfig().generateSchema(PlainModel::class.java, yaml).version().isPresent)
    }

    @Test
    fun `writeTo names the file after the version`() {
        val written = ntConfig().generateSchema(VersionedModel::class.java, yaml).writeTo(dir, reference)
        assertEquals(dir.resolve("myplugin-v3.schema.json"), written)
    }

    @Test
    fun `writing version 3 leaves the schema of version 2 untouched`() {
        val v2 = dir.resolve("myplugin-v2.schema.json")
        v2.writeText("{\"version\": 2}\n")
        ntConfig().generateSchema(VersionedModel::class.java, yaml).writeTo(dir, reference)
        assertEquals("{\"version\": 2}\n", v2.readText())
    }
}
