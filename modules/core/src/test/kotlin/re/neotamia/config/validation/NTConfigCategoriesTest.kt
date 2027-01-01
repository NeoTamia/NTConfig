package re.neotamia.config.validation

import re.neotamia.config.NTConfigCategories
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import kotlin.test.Test
import kotlin.test.assertEquals

/** The categories NTConfig adds to the report, their codes and default severities (data-model of spec 002). */
class NTConfigCategoriesTest {
    private fun check(
        category: Category,
        code: String,
        severity: Severity,
    ) {
        assertEquals(code, category.code())
        assertEquals(severity, category.defaultSeverity())
        assertEquals(category, Category.of(code, severity))
    }

    @Test
    fun precisionLossIsAWarning() = check(NTConfigCategories.PRECISION_LOSS, "ntconfig:precision-loss", Severity.WARNING)

    @Test
    fun assertionIsAnError() = check(NTConfigCategories.ASSERTION, "ntconfig:assertion", Severity.ERROR)

    @Test
    fun adapterIsAnError() = check(NTConfigCategories.ADAPTER, "ntconfig:adapter", Severity.ERROR)

    @Test
    fun deserializationIsAnError() = check(NTConfigCategories.DESERIALIZATION, "ntconfig:deserialization", Severity.ERROR)

    @Test
    fun defaultFilledIsAWarning() = check(NTConfigCategories.DEFAULT_FILLED, "ntconfig:default-filled", Severity.WARNING)
}
