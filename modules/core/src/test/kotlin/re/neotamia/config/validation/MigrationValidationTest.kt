package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.core.MergeStrategy
import re.neotamia.nightconfig.core.serde.ObjectDeserializer
import re.neotamia.nightconfig.core.serde.ObjectSerializer
import re.neotamia.nightconfig.core.serde.ValueDeserializer
import re.neotamia.nightconfig.core.serde.ValueDeserializerProvider
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Category
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A migrating call validates the migrated content and writes nothing when it fails (FR-006, R13 of spec 002). */
class MigrationValidationTest {
    @TempDir
    lateinit var tempDir: Path

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun ntConfig(base: NTConfig = NTConfig()): NTConfig {
        base.registerFormat(YamlFormat.defaultInstance(), "yml")
        base.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        base.setWarningHandler { warnings.add(it) }
        base.registerMigrationSteps(CurrentV2::class.java, RenameNameStep())
        return base
    }

    private fun validation(): List<re.neotamia.schema.validate.Anomaly> =
        warnings.filter { it.kind() == NTConfigWarning.Kind.VALIDATION }.flatMap { it.report().anomalies() }

    /** A model whose missing version is its current version. */
    class SameVersion {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2

        var name: String = "same"
        var port: Int = 25565
    }

    @Test
    fun aRenamedKeyIsNotUnknownAfterTheMigration() {
        val file = writeFile(tempDir, "v1.yml", "version: 1\nname: a\nport: 1\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2())

        assertEquals("a", result.config().serverName)
        assertTrue(validation().none { it.category() == Category.UNKNOWN_KEY }, validation().toString())
        assertEquals(listOf(), result.unknownKeys())
    }

    @Test
    fun aWrongTypeInAMigratedFileIsRefusedAtThePathOfTheCurrentVersionAndNothingIsWritten() {
        val text = "version: 1\nname: a\nport: abc\n"
        val file = writeFile(tempDir, "v1-wrong.yml", text)

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2()) }

        val error = exception.report().errors().single()
        assertEquals("$.port", error.path().toString())
        assertEquals(Category.WRONG_TYPE, error.category())
        assertEquals(text, Files.readString(file))
    }

    @Test
    fun aKeyNoneProvidesIsFilledFromTheTemplateAndWarnedOnce() {
        val file = writeFile(tempDir, "v1-partial.yml", "version: 1\nname: a\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2().also { it.port = 1234 })

        assertEquals(1234, result.config().port)
        val filled = validation().filter { it.category() == NTConfigCategories.DEFAULT_FILLED }
        assertEquals(listOf("$.port"), filled.map { it.path().toString() })
        assertTrue(filled.single().message().contains("1234"), filled.single().message())
    }

    @Test
    fun aFileLackingAKeyIsRewrittenOnceWithTheTemplateValue() {
        val file = writeFile(tempDir, "v2-partial.yml", "version: 2\nserver-name: a\n")
        val ntConfig = ntConfig()

        val first = ntConfig.migrateAndLoad(file, CurrentV2::class.java, CurrentV2().also { it.port = 1234 }, MergeStrategy.MERGE_MISSING_ONLY)

        assertTrue(first.wasWritten())
        assertTrue(Files.readString(file).contains("port: 1234"), Files.readString(file))
        warnings.clear()
        ntConfig.migrateAndLoad(file, CurrentV2::class.java, CurrentV2().also { it.port = 1234 }, MergeStrategy.MERGE_MISSING_ONLY)
        assertTrue(validation().none { it.category() == NTConfigCategories.DEFAULT_FILLED }, validation().toString())
    }

    @Test
    fun anUnversionedFileIsMigratedFromItsDefaultVersion() {
        val file = writeFile(tempDir, "unversioned.yml", "name: a\nport: 1\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2())

        assertTrue(result.wasMigrated())
        assertEquals("a", result.config().serverName)
        assertEquals(2, result.config().version)
    }

    @Test
    fun anUnversionedFileAtItsCurrentVersionGetsItsVersionAndTheTemplateValues() {
        val file = writeFile(tempDir, "same.yml", "name: a\n")
        val template = SameVersion().also { it.port = 1234 }

        val result = ntConfig().migrateAndLoad(file, SameVersion::class.java, template, MergeStrategy.MERGE_MISSING_ONLY)

        assertEquals(1234, result.config().port)
        assertEquals(2, result.config().version)
        val anomalies = validation()
        assertTrue(anomalies.none { it.category() == Category.MISSING_KEY || it.category() == NTConfigCategories.DEFAULT_FILLED && it.severity().name == "ERROR" })
        assertTrue(anomalies.none { it.category() == NTConfigCategories.DESERIALIZATION }, anomalies.toString())
        assertTrue(anomalies.single { it.path().toString() == "$.port" }.message().contains("1234"))
        assertTrue(Files.readString(file).contains("port: 1234"), Files.readString(file))
    }

    @Test
    fun anOverrideIsNotRefusedByTheContentItReplaces() {
        val file = writeFile(tempDir, "override.yml", "version: 1\nname: a\nport: abc\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2(), MergeStrategy.OVERRIDE)

        assertEquals(25565, result.config().port)
        assertTrue(Files.readString(file).contains("port: 25565"), Files.readString(file))
        assertTrue(warnings.none { it.kind() == NTConfigWarning.Kind.VALIDATION }, warnings.toString())
        assertTrue(Files.list(tempDir.resolve("backups")).use { it.count() } > 0)
    }

    /** A versioned model holding a section that the refusing provider claims. */
    class GadgetV2 {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2

        var gadget: AdapterAndBackstopTest.Port = AdapterAndBackstopTest.Port()
    }

    @Test
    fun aRefusalOfTheMergedLoadIsReportedByTheBackstop() {
        val provider =
            ValueDeserializerProvider<Any, Any> { _, type ->
                if (type.satisfyingRawType.orElse(null) != AdapterAndBackstopTest.Port::class.java) {
                    null
                } else {
                    ValueDeserializer<Any, Any> { _, _, _ -> throw IllegalStateException("refused gadget") }
                }
            }
        val ntConfig = ntConfig(NTConfig(ObjectSerializer.builder(), ObjectDeserializer.builder().withDeserializerProvider(provider)))
        val text = "version: 2\ngadget:\n  value: 1\n"
        val file = writeFile(tempDir, "refused.yml", text)

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.migrateAndLoad(file, GadgetV2::class.java, GadgetV2()) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$.gadget", error.path().toString(), error.message())
        assertEquals(text, Files.readString(file))
    }

    @Test
    fun aSavedMigrationWithAnUnknownKeyReportsItOnLoadAndOnSave() {
        val file = writeFile(tempDir, "unknown.yml", "version: 1\nname: a\nport: 1\nprot: 2\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2())

        assertEquals(listOf(NTConfigWarning.Kind.VALIDATION, NTConfigWarning.Kind.UNKNOWN_KEYS), warnings.map { it.kind() })
        assertEquals(listOf("$.prot"), warnings[0].unknownKeys())
        assertEquals(listOf("$.prot"), warnings[1].unknownKeys())
        assertTrue(warnings[1].removing())
        assertEquals(listOf("$.prot"), result.unknownKeys())
        assertFalse(Files.readString(file).contains("prot"))
    }

    @Test
    fun loadAndUpdateValidatesTheSameWay() {
        val text = "version: 1\nname: a\nport: abc\n"
        val file = writeFile(tempDir, "update.yml", text)

        assertFailsWith<NTConfigValidationException> { ntConfig().loadAndUpdate(file, CurrentV2::class.java, CurrentV2()) }
        assertEquals(text, Files.readString(file))

        val partial = writeFile(tempDir, "update-partial.yml", "version: 2\nserver-name: a\n")
        ntConfig().loadAndUpdate(partial, CurrentV2::class.java, CurrentV2())
        assertEquals(listOf("$.port"), validation().filter { it.category() == NTConfigCategories.DEFAULT_FILLED }.map { it.path().toString() })
    }

    @Test
    fun aMigrationWithWarningsOnlyDeliversOneValidationWarningAndSaves() {
        val file = writeFile(tempDir, "lenient.yml", "version: 1\nname: a\nport: 2.0\n")

        val result = ntConfig().migrateAndLoad(file, CurrentV2::class.java, CurrentV2())

        assertEquals(2, result.config().port)
        assertTrue(result.wasWritten())
        assertEquals(1, warnings.count { it.kind() == NTConfigWarning.Kind.VALIDATION })
        assertEquals(Category.DECIMAL_FOR_INTEGER, validation().single().category())
    }
}
