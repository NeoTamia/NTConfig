@file:Suppress("unused")

package re.neotamia.config.schema

import re.neotamia.config.TestAnnotations.Nullable
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import java.io.File
import java.lang.reflect.Type
import java.math.BigDecimal
import java.math.BigInteger
import java.net.URI
import java.net.URL
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID

// Test models of spec 001, one class per row group of data-model "Type mapping".

/** A plain model: one key per field, in declared order. */
class PlainModel {
    var name: String = "server"
    var port: Int = 25565
    var maxPlayers: Long = 20
    var enabled: Boolean = true
}

enum class Mode { FAST, SAFE }

/** Every scalar row: booleans, every integer width and its wrapper, floats, texts, an enumeration. */
class ScalarModel {
    var flag: Boolean = true
    var flagWrapper: Boolean? = false
    var tiny: Byte = 1
    var tinyWrapper: Byte? = 2
    var small: Short = 3
    var smallWrapper: Short? = 4
    var count: Int = 5
    var countWrapper: Int? = 6
    var big: Long = 7
    var bigWrapper: Long? = 8
    var ratio: Float = 0.5f
    var ratioWrapper: Float? = 0.25f
    var precise: Double = 0.125
    var preciseWrapper: Double? = 1.5
    var text: String = "hello"
    var chars: CharSequence = "sequence"
    var mode: Mode = Mode.SAFE
}

/** A `char` field: the render keeps a `Character`, which only YAML can save. */
class CharModel {
    var letter: Char = 'x'
}

/** A model with an integer version. */
class VersionedModel {
    @ConfigVersion
    var version: Int = 3
    var name: String = "versioned"
}

/** A model with a semantic version text. */
class SemanticVersionedModel {
    @ConfigVersion
    var version: String = "1.2.0"
    var name: String = "semantic"
}

/** The text-format rows: big numbers, dates and times, identifiers, addresses, paths. */
class TextFormatsModel {
    var bigInteger: BigInteger = BigInteger("123456789012345678901234567890")
    var bigDecimal: BigDecimal = BigDecimal("12345.678901234567890")
    var date: LocalDate = LocalDate.of(2026, 1, 1)
    var time: LocalTime = LocalTime.of(10, 0)
    var dateTime: LocalDateTime = LocalDateTime.of(2026, 1, 1, 10, 0)
    var instant: Instant = Instant.parse("2026-01-01T10:00:00Z")
    var offsetDateTime: OffsetDateTime = OffsetDateTime.of(2026, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours(2))
    var zonedDateTime: ZonedDateTime = ZonedDateTime.of(2026, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC)
    var id: UUID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
    var address: URL = URI("https://example.com/a").toURL()
    var relative: URI = URI("relative/path")
    var path: Path = Path.of("data", "file.txt")
    var file: File = File("logs")
}

/** A section with a public no-argument constructor. */
class Point {
    var x: Int = 0
    var y: Int = 0

    companion object {
        fun of(
            x: Int,
            y: Int,
        ): Point = Point().also {
            it.x = x
            it.y = y
        }
    }
}

/** A section without a public no-argument constructor. */
class Fixed(
    val label: String,
)

/** A record, described from its components. */
@JvmRecord
data class RecordPoint(
    val a: Int = 1,
    val b: String = "b",
)

/** The model-class rows: sections, two fields of one class, null sections, a record. */
class SectionsModel {
    var first: Point = Point.of(1, 2)
    var second: Point = Point.of(3, 4)
    var missing: Point? = null
    var missingFixed: Fixed? = null
    var record: RecordPoint = RecordPoint()
}

/** A base class that declares keys of its own. */
open class BaseModel {
    var baseName: String = "base"
    var baseCount: Int = 1
}

/** A subclass: every inherited key is described, the class first. */
class DerivedModel : BaseModel() {
    var own: Boolean = true
}

/** A generic holder, used as `Holder<String>`. */
class Holder<T> {
    var value: T? = null
}

/** A model holding a resolved generic holder. */
class HolderModel {
    var holder: Holder<String> = Holder<String>().also { it.value = "held" }
}

/** An item of a list, with a public no-argument constructor. */
class Item {
    var id: String = "item"
    var amount: Int = 1
}

/** The container rows: sets, lists, iterables, arrays (primitive ones too), nested lists, text-key maps. */
class ContainersModel {
    var tags: Set<String> = setOf("a", "b")
    var names: List<String> = listOf("x", "y")
    var collection: Collection<Int> = listOf(1, 2)
    var iterable: Iterable<String> = listOf("i")
    var array: Array<String> = arrayOf("p", "q")
    var ints: IntArray = intArrayOf(1, 2)
    var bytes: ByteArray = byteArrayOf(1)
    var grid: List<List<Int>> = listOf(listOf(1, 2), listOf(3))
    var settings: Map<String, Int> = mapOf("k" to 1)
    var items: List<Item> = listOf(Item().also { it.id = "first" })
    var noItems: List<Item> = emptyList()
    var fixedItems: List<Fixed> = listOf(Fixed("only"))
}

/** A map with non-text keys: the serializer refuses it with entries, so it defaults to empty. */
class NonTextMapModel {
    var byId: Map<Int, String> = emptyMap()
}

/** The address rows (research R25). */
class AddressModel {
    var homepage: URL = URI("https://example.com/home").toURL()
    var mirrors: List<URL> = listOf(URI("https://a.example.com/").toURL())
    var uniqueMirrors: Set<URL> = setOf(URI("https://b.example.com/").toURL())
    var arrayMirrors: Array<URL> = arrayOf(URI("https://c.example.com/").toURL())
    var namedMirrors: Map<String, URL> = mapOf("main" to URI("https://d.example.com/").toURL())
    var mirrorGroups: List<List<URL>> = listOf(listOf(URI("https://e.example.com/").toURL()))
    var section: AddressSection = AddressSection()
    var reference: URI = URI("relative/path")
}

/** A section with an address of its own. */
class AddressSection {
    var url: URL = URI("https://f.example.com/").toURL()
}

/** A `URL` default the `uri` format refuses (an unencoded space). */
class RefusedAddressModel {
    @Suppress("DEPRECATION")
    var homepage: URL = URL("https://example.com/a b")
}

/** A list of `URL` whose default holds addresses the `uri` format refuses. */
class RefusedAddressListModel {
    @Suppress("DEPRECATION")
    var mirrors: List<URL> = listOf(URI("https://ok.example.com/").toURL(), URL("https://example.com/a b"), URL("https://example.com/c d"))
}

/** An interface and an abstract class with their implementation. */
interface Named {
    val name: String
}

class NamedImpl : Named {
    override var name: String = "impl"
}

abstract class AbstractShape {
    var sides: Int = 0
}

class Square : AbstractShape() {
    init {
        sides = 4
    }
}

/** The permissive rows: `Object`, an interface, an abstract class, a wildcard. */
class PermissiveModel {
    var anything: Any = "free"
    var named: Named = NamedImpl()
    var shape: AbstractShape = Square()
    var wild: List<*> = listOf("w")
}

/** A generic root: its type variable is unresolved when the root is generated from its class. */
class GenericRoot<T> {
    var item: T? = null
    var name: String = "generic"
}

/** A self-recursive model. */
class SelfNode {
    var value: String = "node"
    var next: SelfNode? = null
    var children: List<SelfNode> = emptyList()
}

/** A mutually recursive pair. */
class MutualA {
    var name: String = "a"
    var b: MutualB? = MutualB()
}

class MutualB {
    var label: String = "b"
    var a: MutualA? = null
}

/** A generic recursive node, used as `Node<String>` and `Node<Integer>`. */
class Node<T> {
    var value: T? = null
    var next: Node<T>? = null
}

/** Two resolved types of one generic recursive class. */
class GenericNodesModel {
    var texts: Node<String> = Node<String>().also { it.value = "t" }
    var numbers: Node<Int> = Node<Int>().also { it.value = 1 }
}

/** A generic node whose arguments grow at each level. */
class GrowingNode<T> {
    var value: T? = null
    var inner: GrowingNode<List<T>>? = null
}

class GrowingModel {
    var root: GrowingNode<String> = GrowingNode<String>().also { it.value = "g" }
}

/** Two recursive classes with the same simple name. */
object FirstTrees {
    class Tree {
        var leaf: String = "first"
        var sub: Tree? = null
    }
}

object SecondTrees {
    class Tree {
        var size: Int = 2
        var sub: Tree? = null
    }
}

class SameNameModel {
    var first: FirstTrees.Tree = FirstTrees.Tree()
    var second: SecondTrees.Tree = SecondTrees.Tree()
}

/** Written by an adapter as a text. */
class Coords(
    var x: Int = 0,
    var y: Int = 0,
)

/** Written by an adapter as an integer. */
class Level(
    var value: Int = 0,
)

/** Written by an adapter as a boolean. */
class Toggle(
    var on: Boolean = false,
)

/** Written by an adapter as a list. */
class Pair2(
    var left: String = "l",
    var right: String = "r",
)

/** Written by an adapter as a section. */
class Bag(
    var content: String = "c",
)

class CoordsAdapter : TypeAdapter<Coords, String> {
    override fun canHandle(type: Type): Boolean = type == Coords::class.java

    override fun serialize(
        value: Coords,
        type: Type,
        ctx: SerializerContext,
    ): String = "${value.x},${value.y}"

    override fun deserialize(
        value: String,
        type: Type,
        ctx: DeserializerContext,
    ): Coords = value.split(",").let { Coords(it[0].toInt(), it[1].toInt()) }
}

class LevelAdapter : TypeAdapter<Level, Int> {
    override fun canHandle(type: Type): Boolean = type == Level::class.java

    override fun serialize(
        value: Level,
        type: Type,
        ctx: SerializerContext,
    ): Int = value.value

    override fun deserialize(
        value: Int,
        type: Type,
        ctx: DeserializerContext,
    ): Level = Level(value)
}

class ToggleAdapter : TypeAdapter<Toggle, Boolean> {
    override fun canHandle(type: Type): Boolean = type == Toggle::class.java

    override fun serialize(
        value: Toggle,
        type: Type,
        ctx: SerializerContext,
    ): Boolean = value.on

    override fun deserialize(
        value: Boolean,
        type: Type,
        ctx: DeserializerContext,
    ): Toggle = Toggle(value)
}

class PairAdapter : TypeAdapter<Pair2, List<String>> {
    override fun canHandle(type: Type): Boolean = type == Pair2::class.java

    override fun serialize(
        value: Pair2,
        type: Type,
        ctx: SerializerContext,
    ): List<String> = listOf(value.left, value.right)

    override fun deserialize(
        value: List<String>,
        type: Type,
        ctx: DeserializerContext,
    ): Pair2 = Pair2(value[0], value[1])
}

class BagAdapter : TypeAdapter<Bag, Config> {
    override fun canHandle(type: Type): Boolean = type == Bag::class.java

    override fun serialize(
        value: Bag,
        type: Type,
        ctx: SerializerContext,
    ): Config = Config.inMemory().also { it.set<Any>("stuff", value.content) }

    override fun deserialize(
        value: Config,
        type: Type,
        ctx: DeserializerContext,
    ): Bag = Bag(value.get<String>("stuff") ?: "")
}

/** Every adapter written form, and an adapter field with a null default. */
class AdaptedModel {
    var coords: Coords = Coords(1, 2)
    var level: Level = Level(3)
    var toggle: Toggle = Toggle(true)
    var pair: Pair2 = Pair2()
    var bag: Bag = Bag()

    @SerdeSkip(SerdeSkip.SkipIf.IS_NULL)
    var unknown: Coords? = null
}

/** The adapters of [AdaptedModel], to register on the instance under test. */
fun adaptersOfAdaptedModel(): List<TypeAdapter<*, *>> = listOf(CoordsAdapter(), LevelAdapter(), ToggleAdapter(), PairAdapter(), BagAdapter())

/** Keys renamed by `@SerdeKey` and `@SerdeConfig(key)`. */
class RenamedModel {
    @SerdeKey("server-name")
    var serverName: String = "main"

    @SerdeConfig(key = "isEnabled")
    var enabled: Boolean = true

    var maxPlayers: Int = 10
}

/** Fields serde ignores, and fields skipped on a condition. */
class SkipModel {
    var kept: String = "kept"

    @Transient
    var hidden: String = "hidden"

    @SerdeSkip(SerdeSkip.SkipIf.ALWAYS)
    var skipped: String = "skipped"

    @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
    var emptyTags: List<String> = emptyList()

    @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
    var writtenTags: List<String> = listOf("t")

    @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
    var emptyText: String = ""

    @SerdeSkip(SerdeSkip.SkipIf.IS_NULL)
    var nickname: String? = null
}

/** Comments, nullability and non-finite defaults. */
class MetadataModel {
    @SerdeComment("First line")
    @SerdeComment("Second line")
    var commented: String = "c"

    @SerdeConfig(comments = [SerdeComment("From SerdeConfig")])
    var configCommented: Int = 1

    var nothing: String? = null

    @field:Nullable
    var annotated: String = "a"

    @field:Nullable
    var primitive: Int = 2

    var wrapper: Int? = 3
}

/** Non-finite defaults: JSON has no such number. */
class NonFiniteModel {
    var notANumber: Double = Double.NaN
    var section: InfiniteSection = InfiniteSection()
}

class InfiniteSection {
    var infinite: Double = Double.POSITIVE_INFINITY
}

/**
 * A type no row of the mapping knows: a concrete class of the Kotlin library, which is not a model
 * class (`ConfigKeys.isModelType`) and is written by the serializer as a section of its fields.
 */
class UnmappedModel {
    var pair: Pair<String, Int> = "a" to 1
}

/** Defaults their own shape refuses: RFC 3339 needs four-digit years. */
class RefusedDefaultsModel {
    var instant: Instant = Instant.MAX
    var date: LocalDate = LocalDate.MAX
    var instants: List<Instant> = listOf(Instant.EPOCH, Instant.MAX)
}

/** Null items and values in written defaults: Kotlin element types are nullable at runtime. */
class NullItemsModel {
    var names: List<String?> = listOf("a", null)
    var values: Map<String, String?> = mapOf("a" to null)
}

/** A section class without `equals`: two equal sections in a set break `uniqueItems`. */
class PlainItem {
    var id: Int = 1
}

class UniqueItemsModel {
    var items: Set<PlainItem> = setOf(PlainItem(), PlainItem())
}

/** A concrete declared class holding a subclass instance. */
open class PolyBase {
    var base: Int = 1
}

class PolySub : PolyBase() {
    var extra: Int = 2
}

class RuntimeSubtypeModel {
    var shape: PolyBase = PolySub()
    var shapes: List<PolyBase> = listOf(PolySub())
    var plain: PolyBase = PolyBase()
}

/** Items and values of an adapted type. */
class AdaptedItemsModel {
    var coords: List<Coords> = listOf(Coords(1, 2))
    var named: Map<String, Coords> = mapOf("a" to Coords(3, 4))
    var none: List<Coords> = emptyList()
}

/** A map whose key type is a type variable. */
class GenericMapHolder<K> {
    var map: Map<K, String> = emptyMap()
}

/** A section whose fresh instance cannot be rendered: the serializer refuses its map. */
class BadFreshChild {
    var map: Map<Int, String> = mapOf(1 to "a")
}

class BadFreshModel {
    var child: BadFreshChild? = null
}

/** Every root test model with a default instance, for the tests that walk them all. */
fun allRootModels(): List<Any> =
    listOf(
        PlainModel(), ScalarModel(), CharModel(), VersionedModel(), SemanticVersionedModel(), TextFormatsModel(), SectionsModel(),
        DerivedModel(), HolderModel(), ContainersModel(), NonTextMapModel(), AddressModel(), RefusedAddressModel(),
        RefusedAddressListModel(), PermissiveModel(), GenericRoot<String>(), SelfNode(), MutualA(), GenericNodesModel(),
        GrowingModel(), SameNameModel(), AdaptedModel(), RenamedModel(), SkipModel(), MetadataModel(), NonFiniteModel(),
        UnmappedModel(), ExampleModel(), RefusedDefaultsModel(), NullItemsModel(), UniqueItemsModel(), RuntimeSubtypeModel(),
        AdaptedItemsModel(), GenericMapHolder<String>(), BadFreshModel(), NonNullItemsModel(), RawContainersModel(), Menu(),
        MenuHolder(), TimedMenu(), ServersModel(), RegistryModel(), SkipFlipHolder(), SkipFlopHolder(), NullFlipHolder(),
        SubtypeFlipHolder(), MenusHolder(), OptionalMenuHolder(), TaggedParent(), GridMenu(),
    )

/** A recursive model whose written children differ from a fresh instance (a null icon, no sub-menus). */
class Menu(
    leaf: Boolean,
) {
    constructor() : this(false)

    var title: String = "menu"
    var icon: String? = if (leaf) null else "home"
    var sub: Map<String, Menu> = if (leaf) emptyMap() else mapOf("first" to Menu(true))
}

class MenuHolder {
    var menu: Menu = Menu()
}

/** A recursive model whose written child holds a default its shape refuses. */
class TimedMenu(
    leaf: Boolean,
) {
    constructor() : this(false)

    var at: Instant = if (leaf) Instant.MAX else Instant.EPOCH
    var sub: List<TimedMenu> = if (leaf) emptyList() else listOf(TimedMenu(true))
}

/** An item section whose written field is null, while a fresh instance writes a text there. */
class ServerItem {
    var alias: String? = "main"
}

class ServersModel {
    var servers: List<ServerItem> = listOf(ServerItem().also { it.alias = null })
}

/** Counters that make each construction of the flip models differ from the previous one. */
object FlipCounters {
    val skip = java.util.concurrent.atomic.AtomicInteger()
    val flop = java.util.concurrent.atomic.AtomicInteger()
    val nulls = java.util.concurrent.atomic.AtomicInteger()
    val subtype = java.util.concurrent.atomic.AtomicInteger()
}

/** Each construction alternates between writing `a` or skipping it. */
class SkipFlip {
    @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
    var a: String? = if (FlipCounters.skip.getAndIncrement() % 2 == 0) null else "x"
    var b: Instant = Instant.MAX
}

class SkipFlipHolder {
    var items: List<SkipFlip> = emptyList()
}

/** The mirrored flip, with a key whose default is valid. */
class SkipFlop {
    @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)
    var a: String? = if (FlipCounters.flop.getAndIncrement() % 2 == 0) "x" else null
    var b: Int = 1
}

class SkipFlopHolder {
    var items: List<SkipFlop> = emptyList()
}

/** Each construction alternates between a null and a text. */
class NullFlip {
    var a: String? = if (FlipCounters.nulls.getAndIncrement() % 2 == 0) null else "x"
}

class NullFlipHolder {
    var items: List<NullFlip> = emptyList()
}

open class FlipBase {
    var x: Int = 1
}

class FlipSub : FlipBase() {
    var t: Instant = Instant.EPOCH
}

/** Each construction alternates between the declared class and a subclass. */
class SubtypeFlip {
    var v: FlipBase = if (FlipCounters.subtype.getAndIncrement() % 2 == 0) FlipBase() else FlipSub()
}

class SubtypeFlipHolder {
    var items: List<SubtypeFlip> = emptyList()
}

/** Recursive Menu classes reached through fresh instances only. */
class MenusHolder {
    var menus: List<Menu> = emptyList()
}

class OptionalMenuHolder {
    var menu: Menu? = null
}

/** A written null in a list item inside a child section. */
class TaggedChild {
    var tags: List<String?> = listOf("a")
}

class TaggedParent {
    var children: List<TaggedChild> = listOf(TaggedChild().also { it.tags = listOf(null) })
}

/** A recursive model whose written child holds nulls two container levels deep. */
class GridMenu(
    leaf: Boolean,
) {
    constructor() : this(false)

    var grid: List<List<String?>> = if (leaf) listOf(listOf("a", null)) else emptyList()
    var named: Map<String, List<String?>> = if (leaf) mapOf("k" to listOf(null)) else emptyMap()
    var sub: List<GridMenu> = if (leaf) emptyList() else listOf(GridMenu(true))
}

/** A generic recursive class with a key of a fixed type, used as a root. */
class Tagged<T> {
    var label: String? = "label"
    var item: T? = null
    var next: Tagged<T>? = null
}
