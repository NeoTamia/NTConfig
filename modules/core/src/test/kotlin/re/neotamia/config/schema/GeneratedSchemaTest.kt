package re.neotamia.config.schema

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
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
import java.nio.file.attribute.PosixFilePermissions
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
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

    @Test
    fun `writeTo leaves no temporary file behind`(
        @TempDir dir: java.nio.file.Path,
    ) {
        val reference = SchemaReference.of("schemas", "myplugin")
        val schema = GeneratedSchema.of(document, null, listOf())
        schema.writeTo(dir, reference)
        schema.writeTo(dir, reference)
        assertEquals(listOf("myplugin.schema.json"), Files.list(dir).use { files -> files.map { it.fileName.toString() }.toList() })
    }

    @Test
    fun `writeTo logs each warning once per call`(
        @TempDir dir: java.nio.file.Path,
    ) {
        val other = SchemaWarning(Path.of("other"), "java.lang.Object", SchemaWarning.Reason.ABSTRACT_TYPE, "other permissive")
        val schema = GeneratedSchema.of(document, null, listOf(warning, other))
        val records = mutableListOf<LogRecord>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() {}

                override fun close() {}
            }
        val logger = Logger.getLogger("re.neotamia.config.schema")
        logger.addHandler(handler)
        try {
            schema.writeTo(dir, SchemaReference.of("schemas", "p"))
            assertEquals(2, records.size)
            schema.writeTo(dir, SchemaReference.of("schemas", "p"))
            assertEquals(4, records.size)
        } finally {
            logger.removeHandler(handler)
        }
        assertTrue(records.all { it.level == Level.WARNING })
        assertTrue(records[0].message.contains("permissive"), records[0].message)
        assertTrue(records[1].message.contains("other permissive"), records[1].message)
    }

    @Test
    fun `a document that already has an id is refused`() {
        val withId = document.toBuilder().id("https://example.org/x.schema.json").build()
        assertThrows<IllegalArgumentException> { GeneratedSchema.of(withId, null, listOf()) }
    }

    private fun assumePosix(dir: java.nio.file.Path) {
        assumeTrue(dir.fileSystem.supportedFileAttributeViews().contains("posix"), "POSIX permissions only")
    }

    @Test
    fun `a new schema file gets the default permissions of the directory`(
        @TempDir dir: java.nio.file.Path,
    ) {
        assumePosix(dir)
        val plain = Files.createFile(dir.resolve("plain.txt"))

        val written = GeneratedSchema.of(document, null, listOf()).writeTo(dir, SchemaReference.of("schemas", "p"))

        assertEquals(Files.getPosixFilePermissions(plain), Files.getPosixFilePermissions(written))
    }

    @Test
    fun `a rewritten schema file keeps its permissions`(
        @TempDir dir: java.nio.file.Path,
    ) {
        assumePosix(dir)
        val existing = dir.resolve("p.schema.json")
        existing.writeText("old")
        val mode = PosixFilePermissions.fromString("rw-r-----")
        Files.setPosixFilePermissions(existing, mode)

        GeneratedSchema.of(document, null, listOf()).writeTo(dir, SchemaReference.of("schemas", "p"))

        assertEquals(mode, Files.getPosixFilePermissions(existing))
    }

    @Test
    fun `a symbolic link is followed, its target replaced and the link kept`(
        @TempDir dir: java.nio.file.Path,
    ) {
        assumePosix(dir)
        val realDir = Files.createDirectory(dir.resolve("real"))
        val target = realDir.resolve("p.schema.json")
        target.writeText("old")
        val schemas = Files.createDirectory(dir.resolve("schemas"))
        val link = Files.createSymbolicLink(schemas.resolve("p.schema.json"), target)
        val schema = GeneratedSchema.of(document, null, listOf())

        val written = schema.writeTo(schemas, SchemaReference.of("schemas", "p"))

        assertEquals(link, written)
        assertTrue(Files.isSymbolicLink(link))
        assertEquals(schema.toJson(), target.readText())
    }

    @Test
    fun `a dangling symbolic link is refused with NoSuchFileException`(
        @TempDir dir: java.nio.file.Path,
    ) {
        assumePosix(dir)
        Files.createSymbolicLink(dir.resolve("p.schema.json"), dir.resolve("missing").resolve("target.json"))
        assertThrows<java.nio.file.NoSuchFileException> { GeneratedSchema.of(document, null, listOf()).writeTo(dir, SchemaReference.of("schemas", "p")) }
    }
}
