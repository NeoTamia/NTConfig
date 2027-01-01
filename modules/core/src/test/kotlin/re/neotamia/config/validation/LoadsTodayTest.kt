package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Files the previous version loads keep loading (SC-004 of spec 002): the cases of the review of phase 2 where
 * the validation refused, or the fill broke, what night-config converts.
 */
class LoadsTodayTest {
    @TempDir
    lateinit var tempDir: Path

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun ntConfig() =
        validationNtConfig().also {
            it.setWarningHandler { warning -> warnings.add(warning) }
            it.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        }

    private fun anomalies() = warnings.filter { it.kind() == NTConfigWarning.Kind.VALIDATION }.flatMap { it.report().anomalies() }

    class SetModel {
        var v: Set<String> = setOf("a")
        var nums: Set<Int> = setOf(1)
        var modes: Set<Difficulty> = setOf(Difficulty.EASY)
    }

    @Test
    fun aDuplicateInASetIsAWarningAndLoadsDeduplicated() {
        val files =
            mapOf(
                "yml" to "v: [a, b, a]\nnums: [1, 1.0]\nmodes: [EASY, EASY]\n",
                "json" to """{"v": ["a", "b", "a"], "nums": [1, 1], "modes": ["EASY", "EASY"]}""",
                "toml" to "v = [\"a\", \"b\", \"a\"]\nnums = [1, 1]\nmodes = [\"EASY\", \"EASY\"]\n",
            )
        for ((extension, text) in files) {
            warnings.clear()
            val file = writeFile(tempDir, "set.$extension", text)

            val loaded = ntConfig().load(file, SetModel::class.java)

            assertEquals(setOf("a", "b"), loaded.v, extension)
            assertEquals(setOf(1), loaded.nums, extension)
            assertEquals(setOf(Difficulty.EASY), loaded.modes, extension)
            val duplicates = anomalies().filter { it.category() == Category.DUPLICATE }
            assertEquals(3, duplicates.size, "$extension: ${anomalies()}")
            assertTrue(duplicates.all { it.severity() == Severity.WARNING })

            val strict = assertFailsWith<NTConfigValidationException> { ntConfig().load(file, SetModel::class.java, Strictness.STRICT) }
            assertTrue(strict.report().errors().any { it.category() == Category.DUPLICATE }, extension)
        }
    }

    class AdaptedNullable {
        var v: Token? = null
    }

    @Test
    fun anExplicitNullForANullableAdaptedFieldLoads() {
        val file = writeFile(tempDir, "adapted-null.json", """{"v": null}""")
        val ntConfig = ntConfig().also { it.registerTypeAdapter(TokenAdapter()) }

        assertNull(ntConfig.load(file, AdaptedNullable::class.java).v)
        assertTrue(anomalies().isEmpty(), anomalies().toString())
    }

    class ConfigFields {
        var extra: CommentedConfig = CommentedConfig.inMemory()
        var plain: Config = Config.inMemory()
        var free: Any? = null
    }

    @Test
    fun aConfigFieldReceivesTheSectionOfTheFile() {
        for ((extension, text) in mapOf("yml" to "extra:\n  a: 1\nplain:\n  b: 2\nfree:\n  c: 3\n", "toml" to "[extra]\na = 1\n[plain]\nb = 2\n[free]\nc = 3\n")) {
            val loaded = ntConfig().load(writeFile(tempDir, "configs.$extension", text), ConfigFields::class.java)

            assertEquals(1, loaded.extra.getInt("a"), extension)
            assertEquals(2, loaded.plain.getInt("b"), extension)
            assertEquals(3, (loaded.free as Config).getInt("c"), extension)
        }
    }

    class TextVersion {
        @ConfigVersion
        var version: String = "1.0"

        var name: String = "text"
    }

    @Test
    fun aModelWhoseVersionNamesNoSchemaLoadsAndSaves() {
        val file = writeFile(tempDir, "text-version.yml", "version: \"1.0\"\nname: given\n")
        val ntConfig = ntConfig()

        val loaded = ntConfig.load(file, TextVersion::class.java)
        ntConfig.save(file, loaded).close()

        assertEquals("given", loaded.name)
        assertTrue(Files.readString(file).contains("name: given"))
    }

    class Sub {
        var a: String = "a"
        var b: String = "b"
    }

    class SubsModel {
        @ConfigVersion
        var version: Int = 1

        var subs: List<Sub> = listOf(Sub())
        var byName: Map<String, Sub> = mapOf("x" to Sub())
    }

    @Test
    fun aMigratingLoadDeserializesTheItemsItFilled() {
        val text = "version: 1\nsubs:\n  - a: z\nby-name:\n  y:\n    a: w\n"
        for (update in listOf(false, true)) {
            warnings.clear()
            val file = writeFile(tempDir, "subs-$update.yml", text)
            val ntConfig = ntConfig()

            val result =
                if (update) {
                    ntConfig.loadAndUpdate(file, SubsModel::class.java, SubsModel())
                } else {
                    ntConfig.migrateAndLoad(file, SubsModel::class.java, SubsModel())
                }

            assertEquals("b", result.config().subs[0].b)
            assertEquals("b", result.config().byName.getValue("y").b)
            val filled = anomalies().filter { it.category() == NTConfigCategories.DEFAULT_FILLED }.map { it.path().toString() }
            assertEquals(setOf("$.subs[0].b", "$['by-name'].y.b"), filled.toSet())
        }
    }

    class NullRead {
        @SerdeSkipDeserializingIf(SerdeSkipDeserializingIf.SkipDeIf.IS_NULL)
        var skipped: Int = 3

        @SerdeDefault(provider = "fallback", whenValue = [SerdeDefault.WhenValue.IS_NULL])
        var defaulted: Int = 4

        fun fallback(): Int = 9
    }

    @Test
    fun anExplicitNullANullDeclarationOfTheReadHandlesLoads() {
        val file = writeFile(tempDir, "null-read.yml", "skipped:\ndefaulted:\n")

        val loaded = ntConfig().load(file, NullRead::class.java)

        assertEquals(3, loaded.skipped)
        assertEquals(9, loaded.defaulted)
        assertTrue(anomalies().isEmpty(), anomalies().toString())
    }

    class Labelled {
        @SerdeAssert(SerdeAssert.AssertThat.NOT_EMPTY)
        var label: String = "x"
    }

    class LabelledHolder {
        var sub: Labelled = Labelled()
    }

    @Test
    fun aNestedFailedAssertionIsAnAssertionAtItsPath() {
        val file = writeFile(tempDir, "labelled.yml", "sub:\n  label: \"\"\n")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig().load(file, LabelledHolder::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.ASSERTION, error.category())
        assertEquals("$.sub.label", error.path().toString())
    }
}
