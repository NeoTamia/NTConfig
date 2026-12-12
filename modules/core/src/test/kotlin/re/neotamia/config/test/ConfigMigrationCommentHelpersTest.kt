package re.neotamia.config.test

import org.junit.jupiter.api.Test
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.nightconfig.core.CommentedConfig
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigMigrationCommentHelpersTest {
    private fun commentedConfig(): CommentedConfig {
        val config = CommentedConfig.inMemory()
        config.set<String>("old", "value")
        config.setComment("old", "old comment")
        return config
    }

    @Test
    fun `rename carries the comment`() {
        val config = commentedConfig()

        ConfigMigrationHelpers.rename(config, "old", "new")

        assertEquals("value", config.get<String>("new"))
        assertEquals("old comment", config.getComment("new"))
        assertNull(config.getComment("old"))
    }

    @Test
    fun `move carries the comment`() {
        val config = commentedConfig()
        val nested = CommentedConfig.inMemory()

        config.set<CommentedConfig>("section", nested)
        config.set<String>("section.old", "value")
        config.setComment("section.old", "nested comment")

        ConfigMigrationHelpers.move(config, "section.old", "section.new", false)

        assertEquals("nested comment", config.getComment("section.new"))
        assertNull(config.getComment("section.old"))
    }

    @Test
    fun `copy carries the comment`() {
        val config = commentedConfig()

        ConfigMigrationHelpers.copy(config, "old", "copy", false)

        assertEquals("old comment", config.getComment("copy"))
        assertEquals("old comment", config.getComment("old"))
    }

    @Test
    fun `wrapValue carries the comment to the wrapped value`() {
        val config = commentedConfig()

        ConfigMigrationHelpers.wrapValue(config, "old", "id")

        assertEquals("value", config.get<String>("old.id"))
        assertEquals("old comment", config.getComment("old.id"))
        assertNull(config.getComment("old"))
    }

    @Test
    fun `resetComment drops the comment and setComment sets it`() {
        val config = commentedConfig()

        ConfigMigrationHelpers.resetComment(config, "old")
        assertFalse(config.containsComment("old"))

        ConfigMigrationHelpers.setComment(config, "old", "migrated comment")
        assertEquals("migrated comment", config.getComment("old"))
    }

    @Test
    fun `helpers are no-ops on a plain config`() {
        val plain = re.neotamia.nightconfig.core.Config.inMemory()
        plain.set<String>("old", "value")

        assertTrue(ConfigMigrationHelpers.rename(plain, "old", "new"))
        ConfigMigrationHelpers.resetComment(plain, "new")
        ConfigMigrationHelpers.setComment(plain, "new", "ignored")

        assertEquals("value", plain.get<String>("new"))
    }
}
