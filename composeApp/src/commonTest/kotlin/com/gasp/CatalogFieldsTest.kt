package com.gasp

import com.gasp.data.CatalogField
import com.gasp.data.CellAddress
import com.gasp.data.adjacentEditableCell
import com.gasp.data.tableColumnLabel
import com.gasp.data.RazorDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CatalogFieldsTest {
    @Test fun columnLabelsUseSpreadsheetCoordinates() {
        assertEquals("A", tableColumnLabel(0))
        assertEquals("Z", tableColumnLabel(25))
        assertEquals("AA", tableColumnLabel(26))
    }

    @Test fun traversesVisibleEditableCellsAcrossRows() {
        val rows = listOf("a", "b")
        val fields = listOf(CatalogField.NAME, CatalogField.STATUS, CatalogField.COUNTRY)
        assertEquals(CellAddress("a", CatalogField.COUNTRY), adjacentEditableCell(rows, fields, CellAddress("a", CatalogField.NAME)))
        assertEquals(CellAddress("b", CatalogField.NAME), adjacentEditableCell(rows, fields, CellAddress("a", CatalogField.COUNTRY)))
        assertEquals(CellAddress("a", CatalogField.COUNTRY), adjacentEditableCell(rows, fields, CellAddress("b", CatalogField.NAME), backwards = true))
        assertEquals(null, adjacentEditableCell(rows, fields, CellAddress("b", CatalogField.COUNTRY)))
        assertEquals(null, adjacentEditableCell(rows, fields, CellAddress("missing", CatalogField.NAME)))
        assertEquals(null, adjacentEditableCell(rows, fields, CellAddress("a", CatalogField.STATUS)))
    }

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
