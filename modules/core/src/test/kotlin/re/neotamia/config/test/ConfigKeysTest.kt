package re.neotamia.config.test

import org.junit.jupiter.api.Test
import re.neotamia.config.ConfigKeys
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.SerdeException
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The keys `ConfigKeys` gives to the fields, which the serializer must write identically. */
class ConfigKeysTest {
    class Model {
        var plainName: String = ""

        var maxHPValue: String = ""

        @SerdeConfig(comments = [SerdeComment("no key here")])
        var blankConfigKey: String = ""

        @SerdeConfig(key = "fixed-key")
        var fixedKey: String = ""

        @SerdeKey("explicit-key")
        var explicitKey: String = ""

        @SerdeWords("max", "hp", "value")
        var wordsKey: String = ""

        @SerdeKey("key-wins-over-words")
        @SerdeWords("words", "lose")
        var keyWinsOverWords: String = ""

        @SerdeConfig(key = "config-wins")
        @SerdeKey("loses")
        @SerdeWords("loses", "too")
        var precedence: String = ""
    }

    /** Acronyms and digits: the strategy splits them, `ConfigKeys` never does it itself. */
    class Acronyms {
        var HTTPServer: String = ""

        var userIDs: String = ""

        var ipv4Address: String = ""

        var serverURL: String = ""

        var useSSL: String = ""

        var posX: String = ""

        var MAX_PLAYERS: String = ""

        var max_players: String = ""
    }

    class EmptyWords {
        var name: String = ""

        @SerdeWords()
        var noWord: String = ""
    }

    class InvalidWord {
        var name: String = ""

        @SerdeWords("max-hp")
        var dashedWord: String = ""

        @SerdeWords("")
        var emptyWord: String = ""
    }

    /** A letter outside the basic multilingual plane: one letter, two chars. */
    class SupplementaryWord {
        var name: String = ""

        @SerdeWords("𝔸", "server")
        var letterWord: String = ""
    }

    private fun keyOf(name: String, type: Class<*>, strategy: NamingStrategy?): String =
        ConfigKeys.keyOf(type.getDeclaredField(name), strategy)

    @Test
    fun `the key follows the precedence of night-config`() {
        assertEquals("plain-name", keyOf("plainName", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("blank-config-key", keyOf("blankConfigKey", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("fixed-key", keyOf("fixedKey", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("explicit-key", keyOf("explicitKey", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("key-wins-over-words", keyOf("keyWinsOverWords", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("config-wins", keyOf("precedence", Model::class.java, NamingStrategy.KEBAB_CASE))
    }

    @Test
    fun `the words of SerdeWords are joined by the naming strategy`() {
        assertEquals("max-hp-value", keyOf("wordsKey", Model::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("max_hp_value", keyOf("wordsKey", Model::class.java, NamingStrategy.SNAKE_CASE))
        assertEquals("maxHpValue", keyOf("wordsKey", Model::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("MaxHpValue", keyOf("wordsKey", Model::class.java, NamingStrategy.PASCAL_CASE))
        assertEquals("maxHpValue", keyOf("wordsKey", Model::class.java, NamingStrategy.IDENTITY))
    }

    @Test
    fun `a null strategy keeps the field name and joins the words in camelCase`() {
        assertEquals("plainName", keyOf("plainName", Model::class.java, null))
        assertEquals("maxHPValue", keyOf("maxHPValue", Model::class.java, null))
        assertEquals("maxHpValue", keyOf("wordsKey", Model::class.java, null))
        assertEquals("fixed-key", keyOf("fixedKey", Model::class.java, null))
    }

    @Test
    fun `the strategy splits the acronyms of a field name`() {
        assertEquals("http-server", keyOf("HTTPServer", Acronyms::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("user-ids", keyOf("userIDs", Acronyms::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("ipv4-address", keyOf("ipv4Address", Acronyms::class.java, NamingStrategy.KEBAB_CASE))
        assertEquals("http_server", keyOf("HTTPServer", Acronyms::class.java, NamingStrategy.SNAKE_CASE))
        assertEquals("user_ids", keyOf("userIDs", Acronyms::class.java, NamingStrategy.SNAKE_CASE))
    }

    @Test
    fun `camelCase keeps a name that is already camelCase`() {
        assertEquals("maxHPValue", keyOf("maxHPValue", Model::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("plainName", keyOf("plainName", Model::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("serverURL", keyOf("serverURL", Acronyms::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("useSSL", keyOf("useSSL", Acronyms::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("posX", keyOf("posX", Acronyms::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("maxPlayers", keyOf("MAX_PLAYERS", Acronyms::class.java, NamingStrategy.CAMEL_CASE))
        assertEquals("maxPlayers", keyOf("max_players", Acronyms::class.java, NamingStrategy.CAMEL_CASE))
    }

    @Test
    fun `only a non-blank key or SerdeKey fixes the key`() {
        assertFalse(ConfigKeys.hasFixedKey(Model::class.java.getDeclaredField("plainName")))
        assertFalse(ConfigKeys.hasFixedKey(Model::class.java.getDeclaredField("blankConfigKey")))
        assertFalse(ConfigKeys.hasFixedKey(Model::class.java.getDeclaredField("wordsKey")))
        assertTrue(ConfigKeys.hasFixedKey(Model::class.java.getDeclaredField("fixedKey")))
        assertTrue(ConfigKeys.hasFixedKey(Model::class.java.getDeclaredField("explicitKey")))
    }

    @Test
    fun `invalid words fail like the serializer does`() {
        assertFailsWith<SerdeException> { keyOf("noWord", EmptyWords::class.java, NamingStrategy.KEBAB_CASE) }
        assertFailsWith<SerdeException> { keyOf("dashedWord", InvalidWord::class.java, NamingStrategy.KEBAB_CASE) }
        assertFailsWith<SerdeException> { keyOf("emptyWord", InvalidWord::class.java, NamingStrategy.KEBAB_CASE) }
    }

    @Test
    fun `a letter outside the basic multilingual plane is a letter`() {
        // U+1D538 MATHEMATICAL DOUBLE-STRUCK CAPITAL A: `Character.isLetterOrDigit` accepts the code
        // point but not either of its two chars, so this word is valid only because the check reads
        // code points. It has no lower case, so it reaches the key unchanged.
        assertEquals("𝔸-server", keyOf("letterWord", SupplementaryWord::class.java, NamingStrategy.KEBAB_CASE))
    }
}
