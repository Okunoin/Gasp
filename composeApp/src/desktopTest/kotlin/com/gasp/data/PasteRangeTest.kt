package com.gasp.data

import androidx.room.useWriterConnection
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasteRangeTest {
    @Test fun pasteUsesVisibleColumnOrderAndEnforcesLimit() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-order-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val id = repo.saveDraft(null, RazorDraft(name = "One"))
        val rows = repo.razors.first()
        val columns = listOf(CatalogField.NAME, CatalogField.MODEL, CatalogField.MANUFACTURER)
        val preview = preparePaste(rows, columns, CellAddress(id, CatalogField.MODEL), "Model value\tMaker value", emptyList(), emptyMap())
        assertEquals(listOf("B1", "C1"), preview.cells.map { it.coordinate })
        repo.applyRange(preview)
        assertEquals("Model value", db.catalogDao().find(id)?.model)
        assertEquals("Maker value", db.catalogDao().find(id)?.manufacturer)
        assertFailsWith<IllegalArgumentException> { preparePaste(rows, columns, CellAddress(id, CatalogField.NAME), List(1001) { "x" }.joinToString("\t"), emptyList(), emptyMap()) }
        db.close()
    }

    @Test fun parsesQuotedFieldsAndRetainsTrailingEmptyCells() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-quotes-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val id = repo.saveDraft(null, RazorDraft(name = "One", currentRecord = "Old", description = "Old description"))
        val rows = repo.razors.first()
        val columns = listOf(CatalogField.CURRENT_RECORD, CatalogField.DESCRIPTION)
        val preview = preparePaste(rows, columns, CellAddress(id, CatalogField.CURRENT_RECORD), "\"First\r\nline \"\"quoted\"\"\"\t\r\n", emptyList(), emptyMap())
        assertEquals(2, preview.cells.size)
        assertTrue(preview.errors.isEmpty())
        assertEquals("First\r\nline \"quoted\"", preview.rows.single().draft.currentRecord)
        assertEquals("", preview.rows.single().draft.description)
        repo.applyRange(preview)
        assertEquals("First\r\nline \"quoted\"", db.catalogDao().find(id)?.currentRecord)
        assertEquals(null, db.catalogDao().find(id)?.description)
        assertFailsWith<IllegalArgumentException> { preparePaste(rows, columns, CellAddress(id, CatalogField.CURRENT_RECORD), "\"unclosed\tvalue", emptyList(), emptyMap()) }
        assertFailsWith<IllegalArgumentException> { preparePaste(rows, columns, CellAddress(id, CatalogField.CURRENT_RECORD), "\"closed\"junk\tvalue", emptyList(), emptyMap()) }
        db.close()
    }

    @Test fun previewsAndAppliesRowsWithoutChangingIdentity() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-range-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val first = repo.saveDraft(null, RazorDraft(name = "First"))
        val second = repo.saveDraft(null, RazorDraft(name = "Second"))
        val rows = repo.razors.first()
        val columns = listOf(CatalogField.NAME, CatalogField.MANUFACTURER)
        val preview = preparePaste(rows, columns, CellAddress(first, CatalogField.NAME), "One\tMaker 1\nTwo\tMaker 2\n", emptyList(), emptyMap())
        assertTrue(preview.errors.isEmpty())
        assertEquals(listOf("A1", "B1", "A2", "B2"), preview.cells.map { it.coordinate })
        assertEquals("First", db.catalogDao().find(first)?.name)
        repo.applyRange(preview)
        assertEquals("One", db.catalogDao().find(first)?.name)
        assertEquals("Maker 1", db.catalogDao().find(first)?.manufacturer)
        assertEquals("Two", db.catalogDao().find(second)?.name)
        assertEquals("Maker 2", db.catalogDao().find(second)?.manufacturer)
        assertEquals(2, db.catalogDao().history(first).size)
        assertEquals(2, db.catalogDao().history(second).size)
        db.close()
    }

    @Test fun rejectsInvalidAndReadOnlyCellsWithoutWriting() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-invalid-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val id = repo.saveDraft(null, RazorDraft(name = "One"))
        val rows = repo.razors.first()
        val bad = preparePaste(rows, listOf(CatalogField.NAME, CatalogField.SPINE, CatalogField.STATUS), CellAddress(id, CatalogField.NAME), "\tbad\tanything\textra", emptyList(), emptyMap())
        assertEquals(listOf("A1", "B1", "C1", "D1"), bad.errors.map { it.coordinate })
        assertFailsWith<IllegalArgumentException> { repo.applyRange(bad) }
        assertEquals("One", db.catalogDao().find(id)?.name)
        assertEquals(1, db.catalogDao().history(id).size)
        db.close()
    }

    @Test fun staleRowRollsBackAllOtherRows() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-stale-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val first = repo.saveDraft(null, RazorDraft(name = "First"))
        val second = repo.saveDraft(null, RazorDraft(name = "Second"))
        val rows = repo.razors.first()
        val preview = preparePaste(rows, listOf(CatalogField.NAME), CellAddress(first, CatalogField.NAME), "New first\nNew second", emptyList(), emptyMap())
        repo.updateField(second, CatalogField.MODEL, "External", rows.single { it.id == second }.revision)
        assertFailsWith<IllegalArgumentException> { repo.applyRange(preview) }
        assertEquals("First", db.catalogDao().find(first)?.name)
        assertEquals("Second", db.catalogDao().find(second)?.name)
        assertEquals("External", db.catalogDao().find(second)?.model)
        assertEquals(1, db.catalogDao().history(first).size)
        db.close()
    }

    @Test fun databaseFailureRollsBackPriorRowsAndHistory() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-rollback-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val first = repo.saveDraft(null, RazorDraft(name = "First"))
        val second = repo.saveDraft(null, RazorDraft(name = "Second"))
        val rows = repo.razors.first()
        val preview = preparePaste(rows, listOf(CatalogField.NAME), CellAddress(first, CatalogField.NAME), "New first\nNew second", emptyList(), emptyMap())
        db.useWriterConnection { it.usePrepared("CREATE TRIGGER reject_second BEFORE INSERT ON history WHEN NEW.razorId = '$second' BEGIN SELECT RAISE(ABORT, 'test failure'); END") { statement -> statement.step() } }
        assertFailsWith<IllegalArgumentException> { repo.applyRange(preview) }
        assertEquals("First", db.catalogDao().find(first)?.name)
        assertEquals("Second", db.catalogDao().find(second)?.name)
        assertEquals(1, db.catalogDao().history(first).size)
        assertEquals(1, db.catalogDao().history(second).size)
        db.close()
    }

    @Test fun mapsMaterialNamesAndAllowsBlankValues() = runBlocking {
        val db = openCatalog(Files.createTempDirectory("gasp-paste-material-").resolve("catalog.db"))
        val repo = CatalogRepository(db)
        val material = repo.addMaterial("Steel")
        val id = repo.saveDraft(null, RazorDraft(name = "One", manufacturer = "Old"))
        val rows = repo.razors.first()
        val columns = listOf(CatalogField.MANUFACTURER, CatalogField.MATERIAL)
        val preview = preparePaste(rows, columns, CellAddress(id, CatalogField.MANUFACTURER), "\tsteel", repo.materials.first(), emptyMap())
        assertTrue(preview.errors.isEmpty())
        repo.applyRange(preview)
        assertEquals(null, db.catalogDao().find(id)?.manufacturer)
        assertEquals(material, db.catalogDao().find(id)?.materialId)
        db.close()
    }
}
