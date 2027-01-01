package re.neotamia.config.schema

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ConfigMigrationStep
import re.neotamia.config.saveable.SaveableCommented
import re.neotamia.config.schemaJsonValue
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.ConfigFormat
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Validator
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A model with a version and a section, saved with a root-key reference. */
class RootKeyModel {
    @ConfigVersion
    var version: Int = 3
    var name: String = "root"
    var nested: RootKeySection = RootKeySection()
}

class RootKeySection {
    var flag: Boolean = true
}

/** A field that a naming strategy turns into `$schema`. */
class StrategySchemaModel {
    var schemaRef: String = "strategy"
    var name: String = "n"
}

/** Turns the field `schemaRef` into the key `$schema`, and keeps the others. */
object SchemaRefStrategy : NamingStrategy {
    override fun transformName(fieldName: String): String = if (fieldName == "schemaRef") "\$schema" else fieldName
}

/** A Saveable whose default instance does not write `$schema`. */
class PlainSaveable : SaveableCommented {
    var name: String = "plain"
    var seen: Any? = null

    override fun save(config: CommentedConfig) {
        config.set<String>("name", name)
    }

    override fun load(config: UnmodifiableCommentedConfig) {
        name = config.getOrElse("name", "plain")
        seen = config.get<Any>("\$schema")
    }
}

/** A Saveable whose default instance writes a root `$schema`: it owns the key. */
class OwningSaveable : SaveableCommented {
    var name: String = "owning"
    var schema: String? = "own.json"

    override fun save(config: CommentedConfig) {
        schema?.let { config.set<String>("\$schema", it) }
        config.set<String>("name", name)
    }

    override fun load(config: UnmodifiableCommentedConfig) {
        name = config.getOrElse("name", "owning")
        schema = config.get("\$schema")
    }
}

/** The cases of the root-key style, run for JSON and for TOML. */
abstract class RootKeyCases(
    protected val format: ConfigFormat<*>,
    private val extension: String,
) {
    @TempDir
    lateinit var dir: java.nio.file.Path

    protected val reference = SchemaReference.of("https://example.org/schemas", "root")
    protected val v3 = "https://example.org/schemas/root-v3.schema.json"
    protected val warnings = mutableListOf<NTConfigWarning>()

    protected fun ntConfig(
        withReference: Boolean = true,
        key: String = "\$schema",
    ): NTConfig =
        NTConfig().also {
            it.registerFormat(format, SchemaReferenceStyle.rootKey(key), extension)
            it.migrationManager = ConfigMigrationManager(BackupManager(dir.resolve("backups")))
            it.setWarningHandler { warning -> warnings += warning }
            if (withReference) it.setSchemaReference(RootKeyModel::class.java, reference)
        }

    protected fun file(name: String): java.nio.file.Path = dir.resolve("$name.$extension")

    /** A target the save writes to at once (FileConfig.of writes asynchronously). */
    private fun syncTarget(file: java.nio.file.Path): FileConfig = FileConfig.builder(file, format).sync().build()

    protected fun read(file: java.nio.file.Path): Config = FileConfig.of(file, format).use { it.load(); Config.copy(it) }

    protected fun firstKey(file: java.nio.file.Path): String = read(file).entrySet().first().key

    /** A file with the root key holding [value], written in the syntax of the format. */
    protected fun handWritten(
        file: java.nio.file.Path,
        value: String,
        key: String = "\$schema",
    ) {
        val text =
            if (extension == "json") {
                "{\"$key\": \"$value\", \"version\": 3, \"name\": \"hand\", \"nested\": {\"flag\": false}}\n"
            } else {
                "\"$key\" = \"$value\"\nversion = 3\nname = \"hand\"\n\n[nested]\nflag = false\n"
            }
        file.writeText(text)
    }

    /** A file with the root key and a name only, the keys of the Saveables. */
    protected fun handWrittenName(
        file: java.nio.file.Path,
        value: String,
    ) {
        file.writeText(if (extension == "json") "{\"\$schema\": \"$value\", \"name\": \"hand\"}\n" else "\"\$schema\" = \"$value\"\nname = \"hand\"\n")
    }

    private fun backups(): List<java.nio.file.Path> = dir.resolve("backups").let { if (it.exists()) it.listDirectoryEntries() else emptyList() }

    @Test
    fun `a saved file has the versioned reference as its first key`() {
        val file = file("saved")
        ntConfig().save(file, RootKeyModel()).close()
        assertEquals("\$schema", firstKey(file))
        assertEquals(v3, read(file).get<String>("\$schema"))
        if (extension == "toml") {
            val first = file.readText().lines().first { it.isNotBlank() && !it.startsWith("#") }
            assertTrue(first.startsWith("\"\$schema\" = "), file.readText())
        }
    }

    @Test
    fun `an existing reference is replaced, one key after ten cycles`() {
        val file = file("cycles")
        handWritten(file, "https://example.org/schemas/root-v1.schema.json")
        repeat(10) { ntConfig().save(file, ntConfig().load(file, RootKeyModel::class.java)).close() }
        assertEquals(v3, read(file).get<String>("\$schema"))
        assertEquals(1, Regex("\\\$schema").findAll(file.readText()).count())
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a second save changes nothing`() {
        val file = file("idempotent")
        handWritten(file, "https://example.org/schemas/root-v1.schema.json")
        ntConfig().save(file, ntConfig().load(file, RootKeyModel::class.java)).close()
        val first = file.readText()
        ntConfig().save(file, ntConfig().load(file, RootKeyModel::class.java)).close()
        assertEquals(first, file.readText())
    }

    @Test
    fun `loadAndUpdate writes the reference first`() {
        val file = file("updated")
        handWritten(file, "old.json")
        ntConfig().loadAndUpdate(file, RootKeyModel::class.java, RootKeyModel())
        assertEquals("\$schema", firstKey(file))
        assertEquals(v3, read(file).get<String>("\$schema"))
    }

    @Test
    fun `a model with a fixed key on the reference key cannot be saved with a reference, nothing written`() {
        val ntConfig = ntConfig(withReference = false).also { it.setSchemaReference(DeclaresSchemaKeyModel::class.java, reference) }
        val file = file("fixed")
        assertThrows<NTConfigException> { ntConfig.save(file, DeclaresSchemaKeyModel()) }
        assertFalse(file.exists())
    }

    @Test
    fun `the ownership of a Saveable follows the defaults given to its reference`() {
        val ntConfig = ntConfig(withReference = false)
        val file = file("owning-then-not")
        ntConfig.save(file, OwningSaveable()).close()
        val notWriting = OwningSaveable().also { it.schema = null }
        ntConfig.setSchemaReference(OwningSaveable::class.java, notWriting, reference)
        ntConfig.save(file, OwningSaveable()).close()
        assertEquals("https://example.org/schemas/root.schema.json", read(file).get<String>("\$schema"))
    }

    @Test
    fun `with no reference set, a hand-written reference is kept`() {
        val file = file("hand")
        handWritten(file, "hand.json")
        ntConfig(withReference = false).save(file, RootKeyModel()).close()
        assertEquals("hand.json", read(file).get<String>("\$schema"))
        assertEquals("\$schema", firstKey(file))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `save into a target loaded from a file without the key writes it first`() {
        val file = file("target")
        ntConfig(withReference = false).save(file, RootKeyModel()).close()
        val target = syncTarget(file).also { it.load() }
        ntConfig().save(target, RootKeyModel())
        target.close()
        assertEquals("\$schema", firstKey(file))
        assertEquals(v3, read(file).get<String>("\$schema"))
    }

    @Test
    fun `with no reference set, a value the caller puts on the target is written`() {
        val file = file("memory")
        val target = syncTarget(file)
        target.set<String>("\$schema", "memory.json")
        ntConfig(withReference = false).save(target, RootKeyModel())
        target.close()
        assertEquals("memory.json", read(file).get<String>("\$schema"))
        assertEquals("\$schema", firstKey(file))
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `with no reference set, the file wins over another value in memory, reported`() {
        val file = file("conflict")
        handWritten(file, "file.json")
        val target = syncTarget(file).also { it.load() }
        target.set<String>("\$schema", "memory.json")
        ntConfig(withReference = false).save(target, RootKeyModel())
        target.close()
        assertEquals("file.json", read(file).get<String>("\$schema"))
        val warning = warnings.single()
        assertEquals(NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN, warning.kind())
        assertTrue(warning.unknownKeys().isEmpty())
        assertFalse(warning.removing())
        assertTrue(warning.message().contains("\$['\$schema']"), warning.message())
        assertTrue(warning.message().contains("file.json") && warning.message().contains("memory.json"), warning.message())
        assertTrue(backups().isEmpty(), backups().toString())
    }

    @Test
    fun `a file that holds the key is saved with no unknown key, no backup, and strictly`() {
        val file = file("strict")
        handWritten(file, "old.json")
        ntConfig().save(file, RootKeyModel(), Strictness.STRICT).close()
        assertTrue(warnings.none { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS }, warnings.toString())
        assertTrue(backups().isEmpty(), backups().toString())
        assertEquals(v3, read(file).get<String>("\$schema"))
    }

    @Test
    fun `the schema allows the key at the root only`() {
        val document = ntConfig().generateSchema(RootKeyModel::class.java, format).document()
        assertEquals(setOf("\$schema"), assertIs<ObjectSchema>(document.root()).extraNames())
        val validator = Validator.of(document)
        val root = mapOf("\$schema" to "x", "version" to 3, "name" to "n", "nested" to mapOf("flag" to true))
        assertEquals(emptyList(), validator.validate(root).anomalies())
        val nested = mapOf("version" to 3, "nested" to mapOf("flag" to true, "\$schema" to "x"))
        assertEquals(
            listOf(Path.of("nested", "\$schema") to Category.UNKNOWN_KEY),
            validator.validate(nested).anomalies().map { it.path() to it.category() },
        )
    }

    @Test
    fun `the schema of the saved file holds no anomaly`() {
        val file = file("valid")
        ntConfig().save(file, RootKeyModel()).close()
        val document = ntConfig().generateSchema(RootKeyModel::class.java, format).document()
        assertEquals(emptyList(), Validator.of(document).validate(schemaJsonValue(read(file))).anomalies())
    }

    @Test
    fun `a load neither reports the key nor fails strictly on it`() {
        val file = file("load")
        handWritten(file, "old.json")
        ntConfig().load(file, RootKeyModel::class.java)
        ntConfig().load(file, RootKeyModel::class.java, Strictness.STRICT)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a migration keeps the key`() {
        val file = file("migration")
        val text =
            if (extension == "json") {
                "{\"\$schema\": \"old.json\", \"version\": 2, \"title\": \"t\", \"nested\": {\"flag\": false}}\n"
            } else {
                "\"\$schema\" = \"old.json\"\nversion = 2\ntitle = \"t\"\n\n[nested]\nflag = false\n"
            }
        file.writeText(text)
        val ntConfig = ntConfig(withReference = false)
        ntConfig.registerMigrationSteps(RootKeyModel::class.java, ConfigMigrationStep("2", "3") { it.set<Any>("name", it.remove<Any>("title")) })
        ntConfig.migrateAndLoad(file, RootKeyModel::class.java, RootKeyModel())
        assertEquals("old.json", read(file).get<String>("\$schema"))
        assertEquals("\$schema", firstKey(file))
    }

    @Test
    fun `another root key is written, reserved and allowed, and the other is an ordinary key`() {
        val ntConfig = ntConfig(withReference = false, key = "meta").also { it.setSchemaReference(RootKeyModel::class.java, reference) }
        val file = file("meta")
        ntConfig.save(file, RootKeyModel()).close()
        assertEquals("meta", firstKey(file))
        assertEquals(v3, read(file).get<String>("meta"))
        assertEquals(setOf("meta"), assertIs<ObjectSchema>(ntConfig.generateSchema(RootKeyModel::class.java, format).document().root()).extraNames())

        handWritten(file, "old.json", key = "\$schema")
        ntConfig.load(file, RootKeyModel::class.java)
        // Spec 002: a load reports its unknown keys in a VALIDATION warning.
        val unknown = warnings.single { it.kind() == NTConfigWarning.Kind.VALIDATION }
        assertEquals(listOf("\$['\$schema']"), unknown.unknownKeys())
    }

    @Test
    fun `a value not written under another root key names that key`() {
        val ntConfig = ntConfig(withReference = false, key = "meta")
        val file = file("meta-conflict")
        handWritten(file, "file.json", key = "meta")
        val target = syncTarget(file).also { it.load() }
        target.set<String>("meta", "memory.json")
        ntConfig.save(target, RootKeyModel())
        target.close()
        val warning = warnings.single { it.kind() == NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN }
        assertTrue(warning.message().contains("\$['meta']"), warning.message())
    }

    @Test
    fun `a Saveable sees the root key on load, as before`() {
        val file = file("saveable-load")
        handWrittenName(file, "seen.json")
        val saveable = PlainSaveable()
        ntConfig(withReference = false).load(file, saveable)
        assertEquals("seen.json", saveable.seen)
    }

    @Test
    fun `a Saveable whose defaults do not write the key gets the reserved behaviour`() {
        val ntConfig = ntConfig(withReference = false).also { it.setSchemaReference(PlainSaveable::class.java, reference) }
        val file = file("saveable")
        ntConfig.save(file, PlainSaveable()).close()
        assertEquals("\$schema", firstKey(file))
        assertEquals("https://example.org/schemas/root.schema.json", read(file).get<String>("\$schema"))

        val kept = file("saveable-kept")
        handWrittenName(kept, "hand.json")
        ntConfig(withReference = false).save(kept, PlainSaveable()).close()
        assertEquals("hand.json", read(kept).get<String>("\$schema"))
        assertTrue(warnings.none { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS }, warnings.toString())
    }

    @Test
    fun `a Saveable whose defaults write the key owns it`() {
        val file = file("owning")
        ntConfig(withReference = false).save(file, OwningSaveable()).close()
        assertEquals("own.json", read(file).get<String>("\$schema"))
        assertTrue(warnings.isEmpty(), warnings.toString())

        handWrittenName(file, "hand.json")
        ntConfig(withReference = false).save(file, OwningSaveable().also { it.schema = null }).close()
        val unknown = warnings.single { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS }
        assertEquals(listOf("\$['\$schema']"), unknown.unknownKeys())
        assertTrue(unknown.backupPath() != null)
        assertFalse(read(file).contains("\$schema"))
    }

    @Test
    fun `a Saveable that owns the key cannot be saved with a reference, nothing written`() {
        val ntConfig = ntConfig(withReference = false).also { it.setSchemaReference(OwningSaveable::class.java, reference) }
        val file = file("owning-reference")
        assertThrows<NTConfigException> { ntConfig.save(file, OwningSaveable()) }
        assertFalse(file.exists())
    }

    @Test
    fun `a model that declares the key owns it`() {
        val ntConfig = ntConfig(withReference = false)
        val file = file("declared")
        val text =
            if (extension == "json") "{\"\$schema\": \"from-file\", \"name\": \"n\"}\n" else "\"\$schema\" = \"from-file\"\nname = \"n\"\n"
        file.writeText(text)
        val loaded = ntConfig.load(file, DeclaresSchemaKeyModel::class.java)
        assertEquals("from-file", loaded.schema)
        loaded.schema = "from-field"
        ntConfig.save(file, loaded).close()
        assertEquals("from-field", read(file).get<String>("\$schema"))
        val root = assertIs<ObjectSchema>(ntConfig.generateSchema(DeclaresSchemaKeyModel::class.java, format).document().root())
        assertTrue("\$schema" in root.properties())
        assertTrue(root.extraNames().isEmpty())
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a field a naming strategy turns into the key cannot be saved with a reference, nothing written`() {
        val ntConfig = ntConfig(withReference = false)
        @Suppress("UNCHECKED_CAST")
        ntConfig.setNamingStrategy(format.javaClass as Class<out ConfigFormat<*>>, SchemaRefStrategy)
        ntConfig.setSchemaReference(StrategySchemaModel::class.java, reference)
        val file = file("strategy")
        assertThrows<NTConfigException> { ntConfig.save(file, StrategySchemaModel()) }
        assertFalse(file.exists())
    }
}

class RootKeySchemaReferenceTest {
    @Nested
    inner class Json : RootKeyCases(JsonFormat.fancyInstance(), "json")

    @Nested
    inner class Toml : RootKeyCases(TomlFormat.instance(), "toml") {
        @Test
        fun `a comment on the key is kept, with or without a reference`() {
            for (withReference in listOf(false, true)) {
                val file = file("commented-$withReference")
                file.writeText("name = \"hand\"\n# about schema\n\"\$schema\" = \"hand.json\"\nversion = 3\n\n[nested]\nflag = false\n")
                val ntConfig = ntConfig(withReference = withReference)
                ntConfig.save(file, ntConfig.load(file, RootKeyModel::class.java)).close()
                val lines = file.readText().lines()
                val key = lines.indexOfFirst { it.startsWith("\"\$schema\"") }
                assertEquals("# about schema", lines[key - 1].trim(), file.readText())
            }
        }
    }

    @Test
    fun `the YAML schema does not allow the key`() {
        val yaml = YamlFormat.defaultInstance()
        val ntConfig = NTConfig().also { it.registerFormat(yaml, SchemaReferenceStyle.headerLine("yaml-language-server: \$schema="), "yml") }
        val document = ntConfig.generateSchema(RootKeyModel::class.java, yaml).document()
        assertTrue(assertIs<ObjectSchema>(document.root()).extraNames().isEmpty())
        val anomalies = Validator.of(document).validate(mapOf("\$schema" to "x")).anomalies()
        assertEquals(listOf(Path.of("\$schema") to Category.UNKNOWN_KEY), anomalies.map { it.path() to it.category() })
    }
}
