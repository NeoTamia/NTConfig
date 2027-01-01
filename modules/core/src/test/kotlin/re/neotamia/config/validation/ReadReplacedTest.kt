package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf.SkipDeIf
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A value night-config replaces or ignores on read is never refused by the validation (SC-004, research R28 of
 * spec 002): the validation schema describes such a field permissively, and night-config's own read decides.
 */
class ReadReplacedTest {
    @TempDir
    lateinit var tempDir: Path

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun <T> load(
        name: String,
        text: String,
        type: Class<T>,
    ): T {
        val ntConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }
        return ntConfig.load(writeFile(tempDir, name, text), type)
    }

    /** `{"key": value}` in the syntax of each format, the value given as YAML/JSON/TOML texts. */
    private fun files(
        key: String,
        yaml: String,
        json: String,
        toml: String,
    ): Map<String, String> = mapOf("yml" to "$key: $yaml\n", "json" to "{\"$key\": $json}", "toml" to "$key = $toml\n")

    class Section {
        var a: Int = 1
    }

    class CustomSkip {
        @SerdeSkipDeserializingIf(SkipDeIf.CUSTOM, customCheck = "isAuto")
        var v: Int = 3

        fun isAuto(value: Any?): Boolean = value == "auto"
    }

    @Test
    fun aValueACustomReadSkipIgnoresIsNotTypeChecked() {
        for ((extension, text) in files("v", "auto", "\"auto\"", "\"auto\"")) {
            assertEquals(3, load("custom.$extension", text, CustomSkip::class.java).v, extension)
        }
    }

    class EmptyDefault {
        @SerdeDefault(provider = "seven", whenValue = [SerdeDefault.WhenValue.IS_EMPTY])
        var w: Int = 4

        fun seven(): Int = 7
    }

    @Test
    fun anEmptyValueAReadDefaultReplacesIsNotTypeChecked() {
        val empties = listOf(Triple("\"\"", "\"\"", "\"\""), Triple("[]", "[]", "[]"), Triple("{}", "{}", "{}"))
        for ((yaml, json, toml) in empties) {
            for ((extension, text) in files("w", yaml, json, toml)) {
                assertEquals(7, load("empty-default.$extension", text, EmptyDefault::class.java).w, "$extension: $yaml")
            }
        }
    }

    class EmptySkips {
        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var count: Int = 5

        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var names: List<String> = listOf("n")

        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var section: Section = Section()
    }

    @Test
    fun anEmptyValueOfAnotherKindAReadSkipIgnoresIsNotTypeChecked() {
        val texts =
            mapOf(
                "yml" to "count: \"\"\nnames: {}\nsection: []\n",
                "json" to """{"count": "", "names": {}, "section": []}""",
                "toml" to "count = \"\"\nnames = {}\nsection = []\n",
            )
        for ((extension, text) in texts) {
            val loaded = load("empty-skips.$extension", text, EmptySkips::class.java)
            assertEquals(5, loaded.count, extension)
            assertEquals(listOf("n"), loaded.names, extension)
            assertEquals(1, loaded.section.a, extension)
        }
    }

    class AlwaysSkips {
        @SerdeSkipDeserializingIf(SkipDeIf.ALWAYS)
        var text: String = "t"

        @SerdeSkipDeserializingIf(SkipDeIf.ALWAYS)
        var count: Int = 6

        @SerdeSkipDeserializingIf(SkipDeIf.ALWAYS)
        var section: Section = Section()
    }

    @Test
    fun anyValueAReadSkipAlwaysIgnoresIsNotTypeChecked() {
        val texts =
            mapOf(
                "yml" to "text: [1]\ncount: x\nsection: 3\n",
                "json" to """{"text": [1], "count": "x", "section": 3}""",
                "toml" to "text = [1]\ncount = \"x\"\nsection = 3\n",
            )
        for ((extension, text) in texts) {
            val loaded = load("always.$extension", text, AlwaysSkips::class.java)
            assertEquals("t", loaded.text, extension)
            assertEquals(6, loaded.count, extension)
            assertEquals(1, loaded.section.a, extension)
        }
        for ((extension, text) in mapOf("yml" to "text:\ncount:\nsection:\n", "json" to """{"text": null, "count": null, "section": null}""")) {
            assertEquals(6, load("always-null.$extension", text, AlwaysSkips::class.java).count, extension)
        }
    }

    class SectionDefault {
        @SerdeDefault(provider = "provided", whenValue = [SerdeDefault.WhenValue.IS_EMPTY])
        var v: Section = Section()

        fun provided(): Section = Section().also { it.a = 77 }
    }

    @Test
    fun anEmptySectionAReadDefaultReplacesTakesTheValueOfTheProvider() {
        for ((extension, text) in files("v", "{}", "{}", "{}")) {
            assertEquals(77, load("section-default.$extension", text, SectionDefault::class.java).v.a, extension)
            assertTrue(warnings.none { it.kind() == NTConfigWarning.Kind.VALIDATION }, warnings.toString())
        }
    }

    class DecimalDefaultVersion {
        @ConfigVersion(defaultVersion = "1.0")
        var version: String = "2.0.0"

        var name: String = "n"
    }

    @Test
    fun aDefaultVersionThatIsNoVersionNamesTheFileAndTheClass() {
        val file = writeFile(tempDir, "no-version.yml", "name: a\n")

        val exception =
            assertFailsWith<NTConfigException> { validationNtConfig().load(file, DecimalDefaultVersion::class.java) }

        assertTrue(exception.message!!.contains(file.toString()), exception.message)
        assertTrue(exception.message!!.contains(DecimalDefaultVersion::class.java.name), exception.message)
    }

    class Inner {
        var a: Int = 1
        var b: Int = 2
    }

    class MissingOrNullDefault {
        @SerdeDefault(provider = "provided", whenValue = [SerdeDefault.WhenValue.IS_MISSING, SerdeDefault.WhenValue.IS_NULL])
        var v: Inner = Inner()

        fun provided(): Inner = Inner().also { it.a = 77 }
    }

    class NullSkip {
        @SerdeSkipDeserializingIf(SkipDeIf.IS_NULL)
        var v: Inner = Inner()
    }

    class EmptySkip {
        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var v: Inner = Inner()
    }

    class EmptyDefaultSection {
        @SerdeDefault(provider = "provided", whenValue = [SerdeDefault.WhenValue.IS_EMPTY])
        var v: Inner = Inner()

        fun provided(): Inner = Inner().also { it.a = 77 }
    }

    class EmptySkipList {
        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var v: List<Inner> = listOf()
    }

    class EmptyDefaultList {
        @SerdeDefault(provider = "provided", whenValue = [SerdeDefault.WhenValue.IS_EMPTY])
        var v: List<Inner> = listOf()

        fun provided(): List<Inner> = listOf()
    }

    @Test
    fun aValueNightConfigKeepsIsFilledAsUsual() {
        val sections = files("v", "{a: 5}", "{\"a\": 5}", "{a = 5}")
        val models = listOf(MissingOrNullDefault::class.java, NullSkip::class.java, EmptySkip::class.java, EmptyDefaultSection::class.java)
        for (model in models) {
            for ((extension, text) in sections) {
                val loaded = load("kept-${model.simpleName}.$extension", text, model)
                val inner = model.getMethod("getV").invoke(loaded) as Inner
                assertEquals(5, inner.a, "${model.simpleName} $extension")
                assertEquals(2, inner.b, "${model.simpleName} $extension")
            }
        }
        val lists = files("v", "[{a: 5}]", "[{\"a\": 5}]", "[{a = 5}]")
        for (model in listOf(EmptySkipList::class.java, EmptyDefaultList::class.java)) {
            for ((extension, text) in lists) {
                @Suppress("UNCHECKED_CAST")
                val items = model.getMethod("getV").invoke(load("kept-list-${model.simpleName}.$extension", text, model)) as List<Inner>
                assertEquals(listOf(5 to 2), items.map { it.a to it.b }, "${model.simpleName} $extension")
            }
        }
    }

    class NeverSkip {
        @SerdeSkipDeserializingIf(SkipDeIf.CUSTOM, customCheck = "never")
        var v: Int = 3

        fun never(value: Any?): Boolean = false
    }

    class NeverSkipHolder {
        var s: NeverSkip = NeverSkip()
    }

    @Test
    fun aValueNightConfigRefusesInAPermissiveFieldIsReportedAtItsKey() {
        val root =
            assertFailsWith<re.neotamia.config.NTConfigValidationException> {
                load("never.yml", "v: auto\n", NeverSkip::class.java)
            }.report().errors().single()
        assertEquals("$.v", root.path().toString(), root.message())

        val nested =
            assertFailsWith<re.neotamia.config.NTConfigValidationException> {
                load("never-nested.yml", "s:\n  v: auto\n", NeverSkipHolder::class.java)
            }.report().errors().single()
        assertEquals("$.s.v", nested.path().toString(), nested.message())
    }

    class SkippedSibling {
        @SerdeSkipDeserializingIf(SkipDeIf.ALWAYS)
        var a: Int = 1

        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var b: Int = 2
    }

    @Test
    fun aSiblingNightConfigSkipsIsNeverNamedForARefusal() {
        val error =
            assertFailsWith<re.neotamia.config.NTConfigValidationException> {
                load("sibling.yml", "a: auto\nb: auto\n", SkippedSibling::class.java)
            }.report().errors().single()

        assertEquals("$.b", error.path().toString(), error.message())
    }

    /** A value whose adapter is never written: its conversion fails with an Error. */
    class Gizmo

    class GizmoAdapter : re.neotamia.nightconfig.core.serde.TypeAdapter<Gizmo, String> {
        override fun canHandle(type: java.lang.reflect.Type): Boolean = type == Gizmo::class.java

        override fun serialize(
            value: Gizmo,
            type: java.lang.reflect.Type,
            ctx: re.neotamia.nightconfig.core.serde.SerializerContext,
        ): String = "gizmo"

        override fun deserialize(
            value: String,
            type: java.lang.reflect.Type,
            ctx: re.neotamia.nightconfig.core.serde.DeserializerContext,
        ): Gizmo = TODO("never converted")
    }

    class SkippedGizmo {
        @SerdeSkipDeserializingIf(SkipDeIf.ALWAYS)
        var gizmo: Gizmo = Gizmo()

        @SerdeSkipDeserializingIf(SkipDeIf.IS_EMPTY)
        var b: Int = 2
    }

    @Test
    fun theSearchOfTheKeyNeverConvertsASkippedMember() {
        val ntConfig = validationNtConfig().also { it.registerTypeAdapter(GizmoAdapter()) }
        val file = writeFile(tempDir, "gizmo.yml", "gizmo: x\nb: auto\n")

        val error =
            assertFailsWith<re.neotamia.config.NTConfigValidationException> { ntConfig.load(file, SkippedGizmo::class.java) }
                .report()
                .errors()
                .single()

        assertEquals("$.b", error.path().toString(), error.message())
    }
}
