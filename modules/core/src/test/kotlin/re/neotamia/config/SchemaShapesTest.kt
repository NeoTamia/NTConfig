package re.neotamia.config

import org.junit.jupiter.api.Test
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.Schemas
import re.neotamia.schema.validate.Path
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SchemaShapesTest {
    /** A document holding every shape of NTSchema 0.1.0 (the 13 permits of `Schema`). */
    private val everyShape: SchemaDocument =
        SchemaDocument
            .builder()
            .define(
                "Node",
                Schemas
                    .`object`()
                    .property("value", Schemas.string())
                    .property("next", Schemas.ref("Node"))
                    .closed(),
            ).define("Alias", Schemas.ref("Node"))
            .root(
                Schemas
                    .`object`()
                    .property("text", Schemas.string())
                    .property("count", Schemas.integer())
                    .property("ratio", Schemas.number())
                    .property("flag", Schemas.bool())
                    .property("nothing", Schemas.nul())
                    .property("mode", Schemas.enumOf("A", "B"))
                    .property("fixed", Schemas.constant("x"))
                    .property(
                        "servers",
                        Schemas.list(
                            Schemas
                                .`object`()
                                .property("port", Schemas.integer())
                                .closed(),
                        ),
                    ).property("pair", Schemas.tuple(Schemas.string().build(), Schemas.`object`().property("b", Schemas.bool()).closed().build()))
                    .property("names", Schemas.map(Schemas.`object`().property("id", Schemas.integer()).closed()))
                    .property("anything", Schemas.any())
                    .property(
                        "choice",
                        Schemas.any().anyOf(
                            Schemas.`object`().property("left", Schemas.integer()).closed(),
                            Schemas.`object`().property("right", Schemas.integer()).closed(),
                        ),
                    ).property("node", Schemas.ref("Node"))
                    .property("alias", Schemas.ref("Alias"))
                    .property("open", Schemas.`object`().property("known", Schemas.integer()).open())
                    .property("typed", Schemas.`object`().additional(Schemas.`object`().property("t", Schemas.integer()).closed().build()))
                    .property("logic", Schemas.`object`().property("own", Schemas.integer()).closed().allOf(Schemas.`object`().property("extra", Schemas.integer()).closed()))
                    .allowExtra("\$schema")
                    .closed(),
            ).build()

    private fun describes(vararg segments: Any) = SchemaShapes.describes(everyShape, Path.of(*segments))

    @Test
    fun `the root and every declared property are described`() {
        assertTrue(describes())
        for (key in listOf("text", "count", "ratio", "flag", "nothing", "mode", "fixed", "servers", "pair", "names", "anything", "choice", "node")) {
            assertTrue(describes(key), key)
        }
    }

    @Test
    fun `an undeclared key of a closed object is not described`() {
        assertFalse(describes("unknown"))
        assertFalse(describes("servers", 0, "host"))
        assertFalse(describes("text", "below"))
    }

    @Test
    fun `an allowed extra name is described`() {
        assertTrue(describes("\$schema"))
    }

    @Test
    fun `any key under a map is described, through its values`() {
        assertTrue(describes("names", "whatever"))
        assertTrue(describes("names", "other", "id"))
        assertFalse(describes("names", "other", "nope"))
    }

    @Test
    fun `items of a list and of a tuple are described`() {
        assertTrue(describes("servers", 0))
        assertTrue(describes("servers", 5, "port"))
        assertTrue(describes("pair", 0))
        assertTrue(describes("pair", 1, "b"))
        assertFalse(describes("pair", 2))
        assertFalse(describes("pair", 1, "c"))
    }

    @Test
    fun `a path through a reference is described, and recursion terminates`() {
        assertTrue(describes("node", "value"))
        assertTrue(describes("node", "next", "next", "next", "value"))
        assertFalse(describes("node", "next", "nope"))
        assertTrue(describes("alias", "next", "value"))
        assertFalse(describes("alias", "nope"))
    }

    @Test
    fun `a mutually recursive pair of definitions terminates`() {
        val pair =
            SchemaDocument
                .builder()
                .define("A", Schemas.`object`().property("b", Schemas.ref("B")).closed())
                .define("B", Schemas.`object`().property("a", Schemas.ref("A")).closed())
                .root(Schemas.`object`().property("start", Schemas.ref("A")).closed())
                .build()
        assertTrue(SchemaShapes.describes(pair, Path.of("start", "b", "a", "b", "a")))
        assertFalse(SchemaShapes.describes(pair, Path.of("start", "b", "b")))
    }

    @Test
    fun `a path only a member of anyOf of an any describes is described`() {
        assertTrue(describes("choice", "left"))
        assertTrue(describes("choice", "right"))
        assertFalse(describes("choice", "middle"))
    }

    @Test
    fun `the logic of an object is walked too`() {
        assertTrue(describes("logic", "own"))
        assertTrue(describes("logic", "extra"))
        assertFalse(describes("logic", "neither"))
    }

    @Test
    fun `any path under an open object or a plain any is described`() {
        assertTrue(describes("open", "known"))
        assertTrue(describes("open", "free", "deep", 3))
        assertTrue(describes("anything", "a", 0, "b"))
        assertTrue(describes("typed", "key", "t"))
        assertFalse(describes("typed", "key", "u"))
    }

    @Test
    fun `a scalar describes nothing below it`() {
        for (key in listOf("count", "ratio", "flag", "nothing", "mode", "fixed")) {
            assertFalse(describes(key, "x"), key)
            assertFalse(describes(key, 0), key)
        }
    }
}
