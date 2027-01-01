package re.neotamia.config

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.config.validation.AdaptedModel
import re.neotamia.config.validation.AssertedModel
import re.neotamia.config.validation.BadDefaultModel
import re.neotamia.config.validation.CurrentV2
import re.neotamia.config.validation.DefaultFillTest
import re.neotamia.config.validation.InheritedModel
import re.neotamia.config.validation.ItemWithoutDefault
import re.neotamia.config.validation.LegacyV1
import re.neotamia.config.validation.NullableModel
import re.neotamia.config.validation.Root
import re.neotamia.config.validation.SchemaOwnerModel
import re.neotamia.config.validation.Server
import re.neotamia.config.validation.TokenAdapter
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.ConfigFormat
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Category
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The unknown keys of the report of a load and those the save removes agree (research R10, FR-042 of spec
 * 002). The save reports them through [UnknownKeyDetector], with the rules of a save (the version keys, the
 * root key of the reference style). An accepted exception to principle V: it pins two existing mechanisms.
 */
class UnknownKeysDifferentialTest {
    @TempDir
    lateinit var tempDir: Path

    private val yaml = YamlFormat.defaultInstance()
    private val json = JsonFormat.fancyInstance()
    private val warnings = mutableListOf<NTConfigWarning>()

    /** A model with a section and a map of sections, for the unknown keys at every depth. */
    class Nested {
        var server: Server = Server()
        var servers: List<Server> = listOf(Server(), Server("b", 2))
        var byName: Map<String, Server> = mapOf("main" to Server())
        var groups: Map<String, List<Server>> = mapOf("g" to listOf(Server(), Server("c", 3)))
    }

    private fun ntConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(yaml, "yml")
        ntConfig.registerFormat(json, SchemaReferenceStyle.rootKey("\$schema"), "json")
        ntConfig.registerTypeAdapter(TokenAdapter())
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    /** The defaults of [model] as saved, with [edit] applied, written as a file of [format]. */
    private fun file(
        name: String,
        model: Any,
        format: ConfigFormat<*>,
        extension: String,
        edit: (Config) -> Unit,
    ): Path {
        val saved = tempDir.resolve("defaults-$name.$extension")
        ntConfig().save(saved, model).close()
        warnings.clear()
        val tree = format.createParser().parse(Files.readString(saved))
        edit(tree)
        val file = tempDir.resolve("$name.$extension")
        Files.writeString(file, format.createWriter().writeToString(tree))
        return file
    }

    /** The unknown keys of the report of `validate`, and those of the save of the loaded object. */
    private fun <T : Any> compare(
        file: Path,
        type: Class<T>,
    ): Pair<List<String>, List<String>> {
        val ntConfig = ntConfig()
        val report = ntConfig.validate(file, type, Strictness.LENIENT)
        val reported = report.anomalies().filter { it.category() == Category.UNKNOWN_KEY }.map { it.path().toString() }
        val copy = Files.copy(file, tempDir.resolve("copy-" + file.fileName))
        val loaded = ntConfig.load(copy, type, Strictness.LENIENT)
        warnings.clear()
        ntConfig.save(copy, loaded).close()
        val removed = warnings.filter { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS }.flatMap { it.unknownKeys() }
        return reported to removed
    }

    private fun assertAgree(
        file: Path,
        type: Class<*>,
        expected: List<String>,
    ) {
        @Suppress("UNCHECKED_CAST")
        val pair = compare(file, type as Class<Any>)
        val (reported, removed) = pair
        assertEquals(expected.sorted(), reported.sorted(), "report of $file")
        assertEquals(reported.sorted(), removed.sorted(), "save of $file")
    }

    @Test
    fun everyModelAgreesOnAnUnknownRootKey() {
        val models: List<Any> =
            listOf(
                Root(),
                NullableModel(),
                AdaptedModel(),
                AssertedModel(),
                // Its default address is refused by design: the file holds a valid one.
                BadDefaultModel().also { it.site = java.net.URI("https://example.com").toURL() },
                LegacyV1(),
                CurrentV2(),
                InheritedModel(),
                SchemaOwnerModel(),
                ItemWithoutDefault(),
            )
        for (model in models) {
            val file = file(model.javaClass.simpleName, model, yaml, "yml") { it.set<Any>("stray", 1) }
            assertAgree(file, model.javaClass, listOf("$.stray"))
        }
    }

    @Test
    fun theReportAndTheSaveAgreeAtEveryDepth() {
        val file =
            file("nested", Nested(), yaml, "yml") {
                it.set<Any>("stray", 1)
                it.set<Any>(listOf("server", "prot"), 2)
                it.get<List<Config>>("servers")!![1].set<Any>("nmae", "x")
                it.set<Any>(listOf("by-name", "main", "hots"), "y")
                it.set<Any>(listOf("server", "it's"), 3)
                it.get<Config>("groups")!!.get<List<Config>>("g")!![1].set<Any>("porrt", 4)
            }

        assertAgree(
            file,
            Nested::class.java,
            listOf("$.stray", "$.server.prot", "$.servers[1].nmae", "$['by-name'].main.hots", "$.server['it\\'s']", "$.groups.g[1].porrt"),
        )
    }

    @Test
    fun aRootSchemaKeyIsUnknownToNeitherWhenTheModelDoesNotDeclareIt() {
        val file =
            file("schema", Root(), json, "json") {
                it.set<Any>(listOf("\$schema"), "https://example.com/root.json")
                it.set<Any>("stray", 1)
            }

        assertAgree(file, Root::class.java, listOf("$.stray"))
    }

    @Test
    fun aVersionUnderALegacyVariantIsUnknownToNeither() {
        val file = writeFile("legacy.yml", "configVersion: 3\nname: a\nstray: 1\n")

        assertAgree(file, DefaultFillTest.VersionedModel::class.java, listOf("$.stray"))
    }

    @Test
    fun aModelThatDeclaresTheRootSchemaKeyOwnsIt() {
        val file =
            file("owner", SchemaOwnerModel(), json, "json") {
                it.set<Any>(listOf("\$schema"), "https://example.com/own.json")
                it.set<Any>("stray", 1)
            }
        assertAgree(file, SchemaOwnerModel::class.java, listOf("$.stray"))

        val wrong = file("owner-wrong", SchemaOwnerModel(), json, "json") { it.set<Any>(listOf("\$schema"), 3) }
        val error = ntConfig().validate(wrong, SchemaOwnerModel::class.java).errors().single()
        assertEquals(Category.WRONG_TYPE, error.category())
        assertEquals("$['\$schema']", error.path().toString())
    }

    @Test
    fun aLoadThenASaveReportThenRemoveTheKeyAfterABackup() {
        val file = file("cycle", Root(), yaml, "yml") { it.set<Any>("stray", 1) }
        val original = Files.readAllBytes(file)
        val ntConfig = ntConfig()

        val loaded = ntConfig.load(file, Root::class.java)
        ntConfig.save(file, loaded).close()

        assertEquals(listOf(NTConfigWarning.Kind.VALIDATION, NTConfigWarning.Kind.UNKNOWN_KEYS), warnings.map { it.kind() })
        val removal = warnings[1]
        assertTrue(removal.removing())
        assertEquals(listOf("$.stray"), removal.unknownKeys())
        assertTrue(original.contentEquals(Files.readAllBytes(removal.backupPath()!!)))
        assertTrue(!Files.readString(file).contains("stray"))
    }

    @Test
    fun aStrictSaveWritesNothing() {
        val file = file("strict", Root(), yaml, "yml") { it.set<Any>("stray", 1) }
        val original = Files.readString(file)
        val ntConfig = ntConfig()
        val loaded = ntConfig.load(file, Root::class.java)

        assertFailsWith<NTConfigException> { ntConfig.save(file, loaded, Strictness.STRICT) }

        assertEquals(original, Files.readString(file))
        assertTrue(!Files.exists(tempDir.resolve("backups")), "no backup is taken")
    }

    @Test
    fun aSaveableRootIsTheOneModelWhereTheyDivergeByDesign() {
        // Research R18: a Saveable root is not validated, so the report holds no unknown key, while the save
        // compares the trees and removes it. Left out of the comparison of every other model.
        val file = writeFile("saveable.yml", "name: a\nstray: 1\n")
        val ntConfig = ntConfig()

        assertTrue(ntConfig.validate(file, re.neotamia.config.validation.SaveableRoot::class.java).anomalies().isEmpty())
        ntConfig.save(file, ntConfig.load(file, re.neotamia.config.validation.SaveableRoot::class.java)).close()
        assertEquals(listOf("$.stray"), warnings.filter { it.kind() == NTConfigWarning.Kind.UNKNOWN_KEYS }.flatMap { it.unknownKeys() })
    }

    private fun writeFile(
        name: String,
        text: String,
    ): Path {
        val file = tempDir.resolve(name)
        Files.writeString(file, text)
        return file
    }
}
