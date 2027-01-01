package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A key of the model the file lacks takes its default value, with one warning (FR-009, R27 of spec 002). */
class DefaultFillTest {
    @TempDir
    lateinit var tempDir: Path

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun ntConfig(): NTConfig =
        validationNtConfig().also {
            it.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
            it.setWarningHandler { warning -> warnings.add(warning) }
        }

    private fun report(): List<Anomaly> = warnings.single { it.kind() == NTConfigWarning.Kind.VALIDATION }.report().anomalies()

    private fun filled(): List<Anomaly> = report().filter { it.category() == NTConfigCategories.DEFAULT_FILLED }

    /** A model whose version field is at version 3 and whose missing version means version 1. */
    class VersionedModel {
        @ConfigVersion(defaultVersion = "1")
        var configVersion: Int = 3

        var name: String = "versioned"
    }

    /** A list skipped on save when it is empty, with an empty default. */
    class SkipEmptyModel {
        @SerdeSkip(SerdeSkip.SkipIf.IS_EMPTY)
        var tags: List<String> = listOf()

        var name: String = "skip"
    }

    /** A section whose default is null. */
    class NullSectionModel {
        var server: Server? = null
        var name: String = "null-section"
    }

    /** A text whose write assertion refuses more than four characters. */
    class WriteAssertedModel {
        @SerdeAssert(SerdeAssert.AssertThat.CUSTOM, customCheck = "short", phase = SerdePhase.SERIALIZING)
        var motd: String = "ok"

        var port: Int = 25565

        fun short(value: String): Boolean = value.length < 5
    }

    /** A class without a public no-argument constructor, whose `motd` may hold a null default. */
    class NoCtorMotd(
        var motd: String?,
    ) {
        var port: Int = 25565
    }

    /** A class without a public no-argument constructor, with a write assertion and a list of nullable texts. */
    class NoCtorNames(
        var names: List<String?>,
        @SerdeAssert(SerdeAssert.AssertThat.CUSTOM, customCheck = "valid", phase = SerdePhase.SERIALIZING)
        var motd: String,
    ) {
        fun valid(value: String): Boolean = value != "bad"
    }

    /** A root whose default fails its own `NOT_EMPTY` assertion. */
    class EmptyNameRoot {
        @SerdeAssert(SerdeAssert.AssertThat.NOT_EMPTY)
        var name: String = ""

        var port: Int = 1
    }

    @Test
    fun theAbsentKeysTakeTheirDefaultAndAreWarnedOnceEach() {
        for (strict in listOf(false, true)) {
            warnings.clear()
            val file = copyFixture(tempDir, "missing.yml")
            val ntConfig = ntConfig().also { it.setStrictMode(strict) }

            val root = ntConfig.load(file, Root::class.java)

            assertEquals(25565, root.port)
            assertEquals(mapOf("a" to "alpha"), root.names)
            assertEquals(25565, root.servers[1].port)
            assertEquals(setOf("$.port", "$.names", "$.servers[1].port"), filled().map { it.path().toString() }.toSet(), "strict=$strict")
            assertEquals(3, filled().size)
            assertTrue(filled().all { it.severity() == Severity.WARNING })
            val port = filled().single { it.path().toString() == "$.port" }
            assertTrue(port.message().contains("25565"), port.message())
            assertEquals("key \"port\"", port.expected())
            assertEquals("<absent>", port.found())
            assertEquals(fixture("missing.yml"), Files.readString(file))
        }
    }

    @Test
    fun aLoadFromAFileConfigLeavesItWithoutTheFilledKey() {
        val file = copyFixture(tempDir, "missing.yml")

        FileConfig.of(file).use { config ->
            ntConfig().load(config, Root::class.java)
            assertFalse(config.contains("port"))
        }
    }

    @Test
    fun aTypoGivesAnUnknownKeyAndAFilledKeyInOneWarning() {
        val file = copyFixture(tempDir, "typo.yml")

        ntConfig().load(file, Root::class.java)

        val unknown = report().single { it.category() == Category.UNKNOWN_KEY }
        assertEquals("$.prot", unknown.path().toString())
        assertTrue(unknown.message().contains("\"port\""), unknown.message())
        assertEquals(listOf("$.port"), filled().map { it.path().toString() })
    }

    @Test
    fun anItemWithNoDefaultInstanceGivesAMissingKeyError() {
        val file = writeFile(tempDir, "items.yml", "entries:\n  - host: a\n")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig().load(file, ItemWithoutDefault::class.java) }

        val error = exception.report().errors().single()
        assertEquals(Category.MISSING_KEY, error.category())
        assertEquals("$.entries[0].port", error.path().toString())
    }

    @Test
    fun anExplicitNullIsNotFilled() {
        val file = copyFixture(tempDir, "explicit-null.yml")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig().load(file, NullableModel::class.java) }

        assertEquals(listOf(Category.MISSING_VALUE), exception.report().errors().map { it.category() })
        assertEquals("$.port", exception.report().errors().single().path().toString())
    }

    @Test
    fun aLoadIntoAnInstanceFillsFromThatInstance() {
        val file = copyFixture(tempDir, "missing.yml")
        val ntConfig = ntConfig()

        val first = ntConfig.load(file, Root().also { it.port = 1234 })!!
        val second = ntConfig.load(file, Root().also { it.port = 4321 })!!

        assertEquals(1234, first.port)
        assertEquals(4321, second.port)
    }

    @Test
    fun aMissingFileIsNotCreated() {
        val file = tempDir.resolve("absent.yml")

        val exception = assertFailsWith<NTConfigException> { ntConfig().load(file, Root::class.java) }
        assertTrue(exception.message!!.contains(file.toString()), exception.message)
        assertFalse(Files.exists(file))

        assertFailsWith<NTConfigException> { ntConfig().load(file, Root()) }
        assertFalse(Files.exists(file))
    }

    /** A Saveable root that counts its constructions. */
    class CountingSaveable : re.neotamia.config.saveable.Saveable {
        init {
            built++
        }

        override fun save(config: re.neotamia.nightconfig.core.Config) {}

        override fun load(config: re.neotamia.nightconfig.core.UnmodifiableConfig) {}

        companion object {
            var built = 0
        }
    }

    @Test
    fun aSaveableRootLoadedFromAMissingFileIsBuiltOnce() {
        CountingSaveable.built = 0

        ntConfig().load(tempDir.resolve("absent-saveable.yml"), CountingSaveable::class.java)

        assertEquals(1, CountingSaveable.built)
    }

    @Test
    fun anEmptyFileLoadsEveryDefault() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerFormat(JsonFormat.emptyTolerantInstance(), "json")
        ntConfig.registerFormat(TomlFormat.instance(), "toml")
        ntConfig.setWarningHandler { warnings.add(it) }
        val rootKeys = listOf("version", "servers", "difficulty", "port", "ratio", "big", "precise", "small", "day", "path", "uri", "url", "names")
        for (extension in FORMATS) {
            warnings.clear()
            val file = writeFile(tempDir, "empty.$extension", "")

            val root = ntConfig.load(file, Root::class.java)

            assertEquals(25565, root.port, extension)
            assertEquals(1, root.version, extension)
            assertEquals(2, root.servers.size, extension)
            assertEquals(rootKeys.map { "$.$it" }.toSet(), filled().map { it.path().toString() }.toSet(), extension)
            assertEquals(rootKeys.size, filled().size, extension)
            assertEquals("", Files.readString(file), extension)
        }
    }

    @Test
    fun aJsonFileOfWhitespaceIsStillAParseError() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.emptyTolerantInstance(), "json")
        for (text in listOf("\n", "   ")) {
            val file = writeFile(tempDir, "blank.json", text)

            assertFailsWith<NTConfigException> { ntConfig.load(file, Root::class.java) }

            assertEquals(text, Files.readString(file))
        }
    }

    @Test
    fun aFileWithoutVersionTakesTheDefaultVersionNeverTheCurrentOne() {
        val file = writeFile(tempDir, "unversioned.yml", "name: a\n")

        val loaded = ntConfig().load(file, VersionedModel::class.java)

        assertEquals(1, loaded.configVersion)
        assertEquals(listOf("$['config-version']"), filled().map { it.path().toString() })
    }

    @Test
    fun aVersionUnderALegacyVariantIsReadAndNeverReported() {
        val file = writeFile(tempDir, "legacy.yml", "configVersion: 3\nname: a\n")
        val ntConfig = ntConfig()

        val loaded = ntConfig.load(file, VersionedModel::class.java)

        assertEquals(3, loaded.configVersion)
        assertTrue(warnings.isEmpty(), warnings.toString())

        ntConfig.save(file, loaded).close()
        val saved = Files.readString(file)
        assertTrue(saved.contains("config-version: 3"), saved)
        assertFalse(saved.contains("configVersion"), saved)
        assertTrue(warnings.isEmpty(), warnings.toString())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun twoVariantsWithDifferentVersionsAreRefused() {
        val file = writeFile(tempDir, "conflict.yml", "configVersion: 3\nconfig_version: 2\nname: a\n")

        val exception = assertFailsWith<NTConfigException> { ntConfig().load(file, VersionedModel::class.java) }

        assertTrue(exception.message!!.contains("cannot tell which one is the version"), exception.message)
    }

    @Test
    fun aFieldSkippedOnSaveWhenEmptyIsLeftToNightConfig() {
        val file = writeFile(tempDir, "skip.yml", "name: a\n")

        val loaded = ntConfig().load(file, SkipEmptyModel::class.java)

        assertEquals(listOf(), loaded.tags)
        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun aPresentSectionWithANullDefaultIsFilledFromAFreshInstance() {
        val file = writeFile(tempDir, "section.yml", "server:\n  host: a\nname: b\n")

        val loaded = ntConfig().load(file, NullSectionModel::class.java)

        assertEquals(25565, loaded.server!!.port)
        assertEquals(listOf("$.server.port"), filled().map { it.path().toString() })
    }

    @Test
    fun aLiveInstanceIsNotReadWhenTheFileGivesEveryKey() {
        val file = writeFile(tempDir, "live.yml", "motd: hi\nport: 1\n")
        val live = WriteAssertedModel().also { it.motd = "much too long" }

        val loaded = ntConfig().load(file, live)!!

        assertEquals("hi", loaded.motd)
    }

    @Test
    fun instancesOfAClassWithoutAPublicConstructorHaveTheirOwnModel() {
        val file = writeFile(tempDir, "motd.yml", "motd:\nport: 1\n")
        val ntConfig = ntConfig()

        ntConfig.load(file, NoCtorMotd(null))
        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.load(file, NoCtorMotd("x")) }

        assertEquals("$.motd", exception.report().errors().single().path().toString())
        assertEquals(Category.MISSING_VALUE, exception.report().errors().single().category())
    }

    @Test
    fun theValuesOfAGivenInstanceAreCheckedOnlyWhereTheyAreUsed() {
        val ntConfig = ntConfig()
        val complete = writeFile(tempDir, "complete.yml", "names:\n  - a\nmotd: fine\n")
        ntConfig.load(complete, NoCtorNames(listOf("a", null), "bad"))

        val partial = writeFile(tempDir, "partial.yml", "motd: fine\n")
        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.load(partial, NoCtorNames(listOf("a", null), "bad")) }
        val error = exception.report().errors().single()
        assertEquals("$.names[1]", error.path().toString())
        assertEquals(Category.MISSING_VALUE, error.category())
        assertTrue(error.message().contains("(from the given instance)"), error.message())

        warnings.clear()
        val loaded = ntConfig.load(partial, NoCtorNames(listOf("b"), "bad"))!!
        assertEquals(listOf("b"), loaded.names)
        assertEquals(listOf("$.names"), filled().map { it.path().toString() })
    }

    @Test
    fun aRootWhoseDefaultFailsItsAssertionLoadsAFileThatGivesTheKey() {
        val file = writeFile(tempDir, "named.yml", "name: given\nport: 2\n")

        val loaded = ntConfig().load(file, EmptyNameRoot::class.java)

        assertEquals("given", loaded.name)
    }

    @Test
    fun aDefaultTheSchemaRefusesIsReportedWhereItIsUsed() {
        val ntConfig = ntConfig()
        val without = writeFile(tempDir, "bad-default.yml", "")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.load(without, BadDefaultModel::class.java) }
        val error = exception.report().errors().single()
        assertEquals("$.site", error.path().toString())
        assertEquals(Category.INVALID_FORMAT, error.category())
        assertTrue(error.message().contains("(from the defaults of BadDefaultModel)"), error.message())

        val with = writeFile(tempDir, "good.yml", "site: https://example.com\n")
        assertEquals("https://example.com", ntConfig.load(with, BadDefaultModel::class.java).site.toString())
    }
}
