package re.neotamia.config.test

import org.junit.jupiter.api.Test
import re.neotamia.config.migration.core.ConfigMigrationManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MigrationResultTest {
    @Test
    fun `null unknown keys are treated as empty`() {
        val constructor = ConfigMigrationManager.MigrationResult::class.java.constructors.first { it.parameterCount == 6 }
        @Suppress("UNCHECKED_CAST")
        val result = constructor.newInstance("config", false, null, null, null, null)
            as ConfigMigrationManager.MigrationResult<Any>

        assertFalse(result.hasUnknownKeys())
        assertTrue(result.unknownKeys.isEmpty())
    }

    @Test
    fun `unknown keys are copied defensively`() {
        val paths = mutableListOf("$.prot")
        val result = ConfigMigrationManager.MigrationResult<Any>("config", true, null, null, null, paths)

        paths.add("$.server.prot")

        assertEquals(listOf("$.prot"), result.unknownKeys)
        assertTrue(result.hasUnknownKeys())
    }
}
