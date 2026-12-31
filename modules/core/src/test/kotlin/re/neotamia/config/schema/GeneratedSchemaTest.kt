package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.Schemas
import re.neotamia.schema.validate.Path
import re.neotamia.schema.write.Dialect
import re.neotamia.schema.write.SchemaWriter
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeneratedSchemaTest {
    private val document =
        SchemaDocument.of(
            Schemas
                .`object`()
                .property("port", Schemas.integer())
                .closed()
                .build(),
        )
    private val warning = SchemaWarning(Path.of("port"), "java.lang.Object", SchemaWarning.Reason.ABSTRACT_TYPE, "permissive")

    private fun parse(text: String): Config = JsonFormat.minimalInstance().createParser().parse(text)

    @Test
    fun `accessors give the document, the version and the warnings`() {
        val schema = GeneratedSchema.of(document, MigrationVersion(3), listOf(warning))
        assertEquals(document, schema.document())
        assertEquals(MigrationVersion(3), schema.version().get())
        assertEquals(listOf(warning), schema.warnings())

        val unversioned = GeneratedSchema.of(document, null, listOf())
        assertFalse(unversioned.version().isPresent)
        assertTrue(unversioned.warnings().isEmpty())
    }

    @Test
    fun `toJson writes draft-07 by default and the dialect asked`() {
        val schema = GeneratedSchema.of(document, null, listOf())
        assertEquals(SchemaWriter.draft07().toJson(document), schema.toJson())
        assertEquals(SchemaWriter.of(Dialect.DRAFT_2020_12).toJson(document), schema.toJson(Dialect.DRAFT_2020_12))
    }

    @Test
    fun `writeTo creates the directory, names the file and returns it`(
        @TempDir dir: java.nio.file.Path,
    ) {
        val target = dir.resolve("a").resolve("schemas")
        val reference = SchemaReference.of("schemas", "myplugin")
        val schema = GeneratedSchema.of(document, MigrationVersion(3), listOf())

        val written = schema.writeTo(target, reference)

        assertEquals(target.resolve("myplugin-v3.schema.json"), written)
        assertEquals(schema.toJson(), written.readText())
    }

    @Test
    fun `writeTo replaces an existing file and writes the dialect asked`(
        @TempDir dir: java.nio.file.Path,
    ) {
        val reference = SchemaReference.of("schemas", "myplugin")
        dir.resolve("myplugin.schema.json").writeText("old")
        val schema = GeneratedSchema.of(document, null, listOf())

        val written = schema.writeTo(dir, reference, Dialect.DRAFT_2020_12)

        assertEquals(schema.toJson(Dialect.DRAFT_2020_12), written.readText())
        assertEquals(1, Files.list(dir).use { it.count() })
    }

    @Test
    fun `an absolute reference becomes the id of the written file, a relative one gives none`(
        @TempDir dir: java.nio.file.Path,
    ) {
        val schema = GeneratedSchema.of(document, MigrationVersion("1.2.0"), listOf(warning))
        val absolute = SchemaReference.of("https://example.org/schemas", "myplugin")
        val relative = SchemaReference.of("../schemas", "other")

        val absoluteFile = parse(schema.writeTo(dir, absolute).readText())
        val relativeFile = parse(schema.writeTo(dir, relative).readText())

        assertEquals(absolute.resolve(MigrationVersion("1.2.0")), absoluteFile.get<String>("\$id"))
        assertFalse(relativeFile.contains("\$id"))
        assertFalse(schema.document().id().isPresent, "the generated document keeps no id")
    }
}
