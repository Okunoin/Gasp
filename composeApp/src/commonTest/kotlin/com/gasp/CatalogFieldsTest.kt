package com.gasp

import com.gasp.data.CatalogField
import com.gasp.data.RazorDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CatalogFieldsTest {
    @Test fun identifiersAndKeysAreStableAndUnique() {
        val fields = CatalogField.entries
        assertEquals(fields.size, fields.map { it.id }.toSet().size)
        assertEquals(fields.size, fields.map { it.key }.toSet().size)
        assertTrue(fields.all { it.id.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) })
    }

    @Test fun changingOneFieldPreservesTheRestAndStatusIsReadOnly() {
        val original = RazorDraft(name = "One", country = "France", materialId = "material")
        val updated = original.withValue(CatalogField.MODEL, "Model")
        assertEquals("One", updated.name)
        assertEquals("France", updated.country)
        assertEquals("material", updated.materialId)
        assertEquals("Model", updated.model)
        assertFailsWith<IllegalArgumentException> { original.withValue(CatalogField.STATUS, "other") }
    }
}
