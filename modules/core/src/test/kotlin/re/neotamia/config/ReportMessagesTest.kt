package re.neotamia.config

import re.neotamia.schema.validate.Anomaly
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Severity
import re.neotamia.schema.validate.ValidationReport
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The hints NTConfig adds to the messages of a report (research R19 of spec 002, contract report). */
class ReportMessagesTest {
    private val root = Path.root()

    private val defaultFilled = NTConfigCategories.DEFAULT_FILLED

    private fun anomaly(
        path: Path,
        category: Category,
        expected: String,
        found: String,
        message: String,
        severity: Severity = category.defaultSeverity(),
    ): Anomaly =
        Anomaly
            .builder(path, category)
            .severity(severity)
            .expected(expected)
            .found(found)
            .message(message)
            .build()

    private fun unknown(
        path: Path,
        suggestion: String? = null,
    ): Anomaly {
        val key = (path.segments().last() as re.neotamia.schema.validate.PathSegment.Key).name()
        return anomaly(
            path,
            Category.UNKNOWN_KEY,
            "one of: keys",
            "\"$key\"",
            "Unknown key \"$key\"" + (suggestion?.let { "; did you mean \"$it\"?" } ?: "."),
            Severity.WARNING,
        )
    }

    private fun filled(
        path: Path,
        value: String,
    ): Anomaly {
        val key = (path.segments().last() as re.neotamia.schema.validate.PathSegment.Key).name()
        return anomaly(
            path,
            defaultFilled,
            "key \"$key\"",
            "<absent>",
            "Key \"$key\" is missing; the default value $value is used.",
        )
    }

    private fun rewrite(
        vararg anomalies: Anomaly,
        fills: List<ReportMessages.FilledKey> = listOf(),
        keys: Map<Path, List<String>> = mapOf(),
        yaml: Boolean = true,
    ): List<Anomaly> = ReportMessages.rewrite(ValidationReport.of(anomalies.toList()), fills, { keys[it] ?: listOf() }, yaml).anomalies()

    private fun fill(
        path: Path,
        value: String,
        source: String = "(from the defaults of Root)",
    ) = ReportMessages.FilledKey(path, "default value $value", source)

    private fun assertSameExceptMessage(
        before: Anomaly,
        after: Anomaly,
    ) {
        assertEquals(before.path(), after.path())
        assertEquals(before.category(), after.category())
        assertEquals(before.severity(), after.severity())
        assertEquals(before.expected(), after.expected())
        assertEquals(before.found(), after.found())
    }

    @Test
    fun aMissingValueTellsHowToUseTheDefault() {
        val before = anomaly(root.key("port"), Category.MISSING_VALUE, "integer", "null", "Expected integer, found null.")

        val after = rewrite(before).single()

        assertSameExceptMessage(before, after)
        assertTrue(after.message().contains("remove the key to use the default value, or accept null with @Nullable"), after.message())
        assertTrue(after.message().startsWith("Expected integer, found null"), after.message())
    }

    @Test
    fun aYamlOneOneBooleanGetsTheYamlOneTwoHint() {
        val before = anomaly(root.key("flag"), Category.WRONG_TYPE, "boolean", "\"Yes\"", "Expected boolean, found \"Yes\".")

        val after = rewrite(before).single()

        assertSameExceptMessage(before, after)
        assertTrue(after.message().contains("YAML 1.2 reads yes/no/on/off as text; write true or false"), after.message())
        for (word in listOf("no", "ON", "Off")) {
            val other = anomaly(root.key("flag"), Category.WRONG_TYPE, "boolean", "\"$word\"", "Expected boolean, found \"$word\".")
            assertTrue(rewrite(other).single().message().contains("YAML 1.2"), word)
        }
    }

    @Test
    fun theYamlBooleanHintIsForYamlFilesOnly() {
        val before = anomaly(root.key("flag"), Category.WRONG_TYPE, "boolean", "\"yes\"", "Expected boolean, found \"yes\".")

        assertEquals(before.message(), rewrite(before, yaml = false).single().message())
    }

    @Test
    fun anotherTextForABooleanKeepsItsMessage() {
        val before = anomaly(root.key("flag"), Category.WRONG_TYPE, "boolean", "\"maybe\"", "Expected boolean, found \"maybe\".")

        assertEquals(before.message(), rewrite(before).single().message())
    }

    @Test
    fun aTypoOfAFilledKeyNamesItAndTheFilledKeyNamesTheTypo() {
        val typo = unknown(root.key("prot"), "port")
        val port = filled(root.key("port"), "25565")

        val after =
            rewrite(
                typo,
                port,
                fills = listOf(fill(root.key("port"), "25565")),
                keys = mapOf(root to listOf("host", "port")),
            )

        assertSameExceptMessage(typo, after[0])
        assertSameExceptMessage(port, after[1])
        assertTrue(after[0].message().contains("did you mean \"port\"? if so, \"port\" took its default value 25565"), after[0].message())
        assertEquals(1, Regex("did you mean").findAll(after[0].message()).count(), after[0].message())
        assertTrue(after[1].message().contains("\"prot\" may be a typo of it"), after[1].message())
    }

    /** The link of an unknown key to a filled `port`, or null, under the rule of the suggestions of NTSchema. */
    private fun linkOf(typo: String): String? {
        val unknown = unknown(root.key(typo))
        val port = filled(root.key("port"), "25565")
        val after = rewrite(unknown, port, fills = listOf(fill(root.key("port"), "25565")), keys = mapOf(root to listOf("port", "host")))
        return if (after[0].message() == unknown.message()) null else after[0].message()
    }

    @Test
    fun aTypoIsLinkedOnlyWithinTwoEditsAsNTSchemaSuggests() {
        assertEquals(null, linkOf("timeout"))
        assertEquals(null, linkOf("mode"))
        assertEquals(null, linkOf("motd"))
        assertTrue(linkOf("prot")!!.contains("did you mean \"port\"?"))
    }

    @Test
    fun aTypoInAnotherCaseIsLinked() {
        assertTrue(linkOf("PORT")!!.contains("did you mean \"port\"? if so, \"port\" took its default value 25565"))
    }

    @Test
    fun aCyclicValueKeepsItsFoundValue() {
        val cycle =
            Anomaly
                .builder(root.key("names").key("a"), Category.CYCLIC_VALUE)
                .expected("acyclic value")
                .foundCycle("list (1 items)", root)
                .message("A cycle.")
                .build()

        val after = rewrite(cycle, fills = listOf(fill(root.key("names"), "1"))).single()

        assertEquals(cycle.found(), after.found())
        assertEquals(cycle.cycleTarget(), after.cycleTarget())
        assertTrue(after.message().contains("(from the defaults of Root)"), after.message())
    }

    @Test
    fun twoLongKeysAreComparedWithinTheBoundOnly() {
        val long = "k".repeat(200_000)
        val typo = unknown(root.key(long + "x"))
        val filled = filled(root.key(long + "y"), "1")

        val after: List<Anomaly> =
            assertTimeoutPreemptively<List<Anomaly>>(Duration.ofSeconds(2)) {
                rewrite(typo, filled, fills = listOf(fill(root.key(long + "y"), "1")), keys = mapOf(root to listOf(long + "y")))
            }

        assertTrue(after[0].message().endsWith("took its default value 1."), after[0].message().takeLast(80))
    }

    @Test
    fun keysThatAreNotCloseAreNotLinked() {
        val x = unknown(root.key("x"))
        val y = filled(root.key("y"), "1")

        val after = rewrite(x, y, fills = listOf(fill(root.key("y"), "1")), keys = mapOf(root to listOf("y")))

        assertEquals(x.message(), after[0].message())
        assertEquals(y.message(), after[1].message())
    }

    @Test
    fun aTypoIsNotLinkedToAFilledKeyWhenAPresentKeyIsCloserOrFirst() {
        val typo = unknown(root.key("prot"), "port")
        val post = filled(root.key("post"), "1")

        val tie = rewrite(typo, post, fills = listOf(fill(root.key("post"), "1")), keys = mapOf(root to listOf("port", "post")))
        assertEquals(typo.message(), tie[0].message())
        assertEquals(post.message(), tie[1].message())

        val closer = unknown(root.key("pors"), "port")
        val later = rewrite(closer, post, fills = listOf(fill(root.key("post"), "1")), keys = mapOf(root to listOf("post", "port")))
        assertEquals(closer.message(), later[0].message())
    }

    @Test
    fun aFilledKeyOfAnotherSectionIsNotLinked() {
        val typo = unknown(root.key("prot"), null)
        val port = filled(root.key("server").key("port"), "25565")

        val after =
            rewrite(
                typo,
                port,
                fills = listOf(fill(root.key("server").key("port"), "25565")),
                keys = mapOf(root to listOf("server"), root.key("server") to listOf("port")),
            )

        assertEquals(typo.message(), after[0].message())
        assertEquals(port.message(), after[1].message())
    }

    @Test
    fun anAnomalyBelowAFilledKeyNamesTheSourceOfTheValue() {
        val item = anomaly(root.key("names").index(1), Category.MISSING_VALUE, "string", "null", "Expected string, found null.")
        val elsewhere = anomaly(root.key("port"), Category.WRONG_TYPE, "integer", "\"abc\"", "Expected integer, found \"abc\".")

        val after =
            rewrite(
                item,
                elsewhere,
                fills = listOf(ReportMessages.FilledKey(root.key("names"), "default value [\"a\", null]", "(from the defaults of BadDefaultModel)")),
            )

        assertTrue(after[0].message().contains("(from the defaults of BadDefaultModel)"), after[0].message())
        assertEquals(elsewhere.message(), after[1].message())
    }

    @Test
    fun aMissingValueAtAFilledKeyDoesNotTellToRemoveTheKey() {
        val item = anomaly(root.key("names").index(1), Category.MISSING_VALUE, "string", "null", "Expected string, found null.")

        val after = rewrite(item, fills = listOf(fill(root.key("names"), "[\"a\", null]", "(from the defaults of BadDefaultModel)"))).single()

        assertFalse(after.message().contains("remove the key"), after.message())
        assertTrue(after.message().contains("(from the defaults of BadDefaultModel)"), after.message())
    }

    @Test
    fun withSourcesNamesOnlyTheSourceOfTheFilledValues() {
        val item = anomaly(root.key("names").index(1), Category.MISSING_VALUE, "string", "null", "Expected string, found null.")
        val port = anomaly(root.key("port"), Category.MISSING_VALUE, "integer", "null", "Expected integer, found null.")
        val names = filled(root.key("names"), "[\"a\", null]")

        val after =
            ReportMessages
                .withSources(
                    ValidationReport.of(listOf(item, port, names)),
                    listOf(ReportMessages.FilledKey(root.key("names"), "default value [\"a\", null]", "(from the given instance)")),
                ).anomalies()

        assertEquals("Expected string, found null (from the given instance).", after[0].message())
        assertEquals(port.message(), after[1].message())
        assertEquals(names.message(), after[2].message())
    }

    @Test
    fun otherCategoriesAreUnchanged() {
        val range = anomaly(root.key("port"), Category.OUT_OF_RANGE, ">= 1", "0", "Expected >= 1, found 0.")
        val decimal = anomaly(root.key("ratio"), Category.DECIMAL_FOR_INTEGER, "integer", "2.0", "Expected integer, found 2.0.", Severity.WARNING)

        val after = rewrite(range, decimal)

        assertEquals(range.message(), after[0].message())
        assertEquals(decimal.message(), after[1].message())
        assertFalse(after[1].message().contains(";"))
    }
}
