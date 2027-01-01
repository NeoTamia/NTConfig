@file:Suppress("unused")

package re.neotamia.config.validation

import re.neotamia.config.TestAnnotations.Nullable
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.saveable.Saveable
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import java.lang.reflect.Type
import java.math.BigInteger
import java.net.URI
import java.net.URL
import java.nio.file.Path
import java.time.LocalDate

// Test models of spec 002 (tasks T002). Every property of every model has a valid default, so Kotlin
// generates a no-argument constructor and the first use of a model (research R15) passes.

/** One server of [Root]. */
class Server(
    var host: String = "localhost",
    var port: Int = 25565,
)

/** The difficulty of [Root]: the report suggests the case of a wrong-case value. */
enum class Difficulty { EASY, NORMAL, HARD }

/** The main model: a list of sections, an enumeration, integers, the text types, a map and a version. */
class Root {
    @ConfigVersion
    var version: Int = 1

    var servers: List<Server> = listOf(Server(), Server("backup", 25566))
    var difficulty: Difficulty = Difficulty.NORMAL
    var port: Int = 25565
    var ratio: Int = 1
    var big: BigInteger = BigInteger.ONE
    var precise: Double = 1.5
    var small: Float = 0.5f
    var day: LocalDate = LocalDate.of(2026, 1, 1)
    var path: Path = Path.of("data")
    var uri: URI = URI("https://example.com/config")
    var url: URL = URI("https://example.com").toURL()
    var names: Map<String, String> = mapOf("a" to "alpha")
}

/**
 * Null handling: a field accepting null through a runtime `Nullable` annotation (the rule of spec B reads
 * the simple name, as for JSpecify), a field whose default is null, and an `Integer` with a default.
 */
class NullableModel {
    @field:Nullable
    var maybe: Int? = 5

    var nothing: Int? = null

    var port: Int? = 25565
}

/** A value converted by [TokenAdapter]. */
class Token(
    val value: String,
)

/** Writes a [Token] as its text and refuses the text `bad` with an [IllegalArgumentException]. */
class TokenAdapter : TypeAdapter<Token, String> {
    override fun canHandle(type: Type): Boolean = type == Token::class.java

    override fun serialize(
        value: Token,
        type: Type,
        ctx: SerializerContext,
    ): String = value.value

    override fun deserialize(
        value: String,
        type: Type,
        ctx: DeserializerContext,
    ): Token {
        require(value != "bad") { "the token adapter refuses \"bad\"" }
        return Token(value)
    }
}

/** Two fields converted by [TokenAdapter]. */
class AdaptedModel {
    var first: Token = Token("one")
    var second: Token = Token("two")
}

/**
 * Two texts with a `CUSTOM` assertion refusing a blank text, never exported to the schema (research R25),
 * with defaults valid in both phases.
 */
class AssertedModel {
    @SerdeAssert(SerdeAssert.AssertThat.CUSTOM, customCheck = "notBlank")
    var first: String = "a"

    @SerdeAssert(SerdeAssert.AssertThat.CUSTOM, customCheck = "notBlank")
    var second: String = "b"

    /** The predicate of the assertions. */
    fun notBlank(value: String): Boolean = value.isNotBlank()
}

/**
 * A default the schema of spec B refuses: an address with a space, which its `uri` format refuses (B leaves
 * the `default` out, with a `DEFAULT_REFUSED` warning). A null item would not do: B makes the items of a list
 * nullable when the written default holds a null item.
 */
class BadDefaultModel {
    @Suppress("DEPRECATION")
    var site: URL = URL("https://example.com/a b")
}

/** A `Saveable` root: not validated (research R18). */
class SaveableRoot : Saveable {
    var name: String = "saveable"

    override fun save(config: Config) {
        config.set<Any>("name", name)
    }

    override fun load(config: UnmodifiableConfig) {
        name = config.getOrElse("name", name)
    }
}

/** The first version of a model whose key `name` is renamed `server-name` in [CurrentV2]. */
class LegacyV1 {
    @ConfigVersion
    var version: Int = 1

    var name: String = "server"
    var port: Int = 25565
}

/** The current version of [LegacyV1]. */
class CurrentV2 {
    @ConfigVersion
    var version: Int = 2

    var serverName: String = "server"
    var port: Int = 25565
}

/** The migration of [LegacyV1] to [CurrentV2]: renames `name` to `server-name`. */
class RenameNameStep : IConfigMigrationStep {
    override fun fromVersion(): MigrationVersion = MigrationVersion("1")

    override fun toVersion(): MigrationVersion = MigrationVersion("2")

    override fun migrate(config: Config) {
        ConfigMigrationHelpers.rename(config, "name", "server-name")
    }
}

/** The base class of [InheritedModel], declaring `host`. */
open class BaseModel {
    var host: String = "localhost"
}

/** A model whose superclass declares a key. */
class InheritedModel : BaseModel() {
    var port: Int = 25565
}

/** A model that declares the root key `$schema` itself (spec B research R16). */
class SchemaOwnerModel {
    @SerdeKey("\$schema")
    var schema: String = "https://example.com/schema.json"

    var name: String = "owner"
}

/** An item with no default instance: a record has no no-argument constructor. */
@JvmRecord
data class Entry(
    val host: String,
    val port: Int,
)

/** A list of items that have no default instance, for the `missing-key` case. */
class ItemWithoutDefault {
    var entries: List<Entry> = listOf(Entry("localhost", 25565))
}
