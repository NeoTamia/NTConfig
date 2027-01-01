package re.neotamia.config

import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.NullObject
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.math.BigInteger
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The read tree as the JSON value NTSchema validates (research R5 of spec 002). */
class ReadTreeValuesTest {
    private fun yaml(text: String): Config = YamlFormat.defaultInstance().createParser().parse(text)

    private fun toml(text: String): Config = TomlFormat.instance().createParser().parse(text)

    @Test
    fun sectionsBecomeMapsInFileOrder() {
        val json = ReadTreeValues.toJson(yaml("zeta: 1\nalpha:\n  second: 2\n  first: 1\nmiddle: 3\n"))

        val root = assertIs<LinkedHashMap<*, *>>(json)
        assertEquals(listOf("zeta", "alpha", "middle"), root.keys.toList())
        val nested = assertIs<LinkedHashMap<*, *>>(root["alpha"])
        assertEquals(listOf("second", "first"), nested.keys.toList())
    }

    @Test
    fun listsStayListsWithTheirSectionsConverted() {
        val json = ReadTreeValues.toJson(yaml("servers:\n  - host: a\n  - host: b\n")) as Map<*, *>

        val servers = assertIs<List<*>>(json["servers"])
        assertEquals(2, servers.size)
        assertEquals<Map<*, *>>(mapOf("host" to "a"), assertIs<LinkedHashMap<*, *>>(servers[0]))
    }

    @Test
    fun nullsBecomeNull() {
        val json = ReadTreeValues.toJson(yaml("port:\nlist:\n  - null\n")) as Map<*, *>

        assertEquals(true, json.containsKey("port"))
        assertNull(json["port"])
        assertEquals(listOf(null), json["list"])
        assertNull(ReadTreeValues.toJson(NullObject.NULL_OBJECT))
        assertNull(ReadTreeValues.toJson(null))
    }

    @Test
    fun numbersAreKeptAsRead() {
        val json = ReadTreeValues.toJson(yaml("decimal: 25565.0\nhuge: 18446744073709551617\nsmall: 12\n")) as Map<*, *>

        assertEquals(25565.0, assertIs<Double>(json["decimal"]))
        assertEquals(BigInteger("18446744073709551617"), assertIs<BigInteger>(json["huge"]))
        assertEquals(12, assertIs<Int>(json["small"]))
    }

    @Test
    fun anotherCollectionBecomesAListInItsOrder() {
        assertEquals(listOf("a", "b"), ReadTreeValues.toJson(linkedSetOf("a", "b")))
    }

    @Test
    fun aCharacterBecomesAOneCharacterText() {
        assertEquals("x", ReadTreeValues.toJson('x'))
    }

    @Test
    fun tomlTemporalsBecomeIsoTextsWithSeconds() {
        val json =
            ReadTreeValues.toJson(
                toml("day = 2026-12-30\ntime = 12:00:00\nlocal = 2026-12-30T12:00:00\nmoment = 2026-12-30T10:00:00Z\n"),
            ) as Map<*, *>

        assertEquals("2026-12-30", json["day"])
        assertEquals("12:00:00", json["time"])
        assertEquals("2026-12-30T12:00:00", json["local"])
        assertEquals("2026-12-30T10:00:00Z", json["moment"])
    }

    @Test
    fun temporalValuesAreFormattedWithTheirSeconds() {
        assertEquals("12:00:00", ReadTreeValues.toJson(LocalTime.of(12, 0)))
        assertEquals("2026-12-30", ReadTreeValues.toJson(LocalDate.of(2026, 12, 30)))
        assertEquals("2026-12-30T12:00:00", ReadTreeValues.toJson(LocalDateTime.of(2026, 12, 30, 12, 0)))
        assertEquals(
            "2026-12-30T10:00:00+02:00",
            ReadTreeValues.toJson(OffsetDateTime.of(2026, 12, 30, 10, 0, 0, 0, ZoneOffset.ofHours(2))),
        )
    }

    @Test
    fun anotherObjectIsKeptAsItIs() {
        val other = Any()

        assertSame(other, ReadTreeValues.toJson(other))
    }
}
