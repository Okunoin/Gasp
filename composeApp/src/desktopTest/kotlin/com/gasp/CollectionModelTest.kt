package com.gasp

import java.nio.file.Files
import java.util.prefs.AbstractPreferences
import com.gasp.data.CatalogField
import com.gasp.data.DisplayArea
import com.gasp.data.CellAddress
import com.gasp.data.CatalogRepository
import com.gasp.data.openCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private class MemoryPreferences : AbstractPreferences(null, "") {
    private val values = mutableMapOf<String, String>()
    override fun putSpi(key: String, value: String) { values[key] = value }
    override fun getSpi(key: String): String? = values[key]
    override fun removeSpi(key: String) { values.remove(key) }
    override fun removeNodeSpi() { values.clear() }
    override fun keysSpi(): Array<String> = values.keys.toTypedArray()
    override fun childrenNamesSpi(): Array<String> = emptyArray()
    override fun childSpi(name: String): AbstractPreferences = error("No children")
    override fun syncSpi() = Unit
    override fun flushSpi() = Unit
}

class CollectionModelTest {
    @Test fun tableDataAndSettingsSurviveModelRestart() = runBlocking {
        val preferences = MemoryPreferences()
        val path = Files.createTempDirectory("gasp-table-restart-")
        val first = CollectionModel(prefs = preferences)
        try {
            first.openVault(path)
            withTimeout(10_000) { first.state.first { it.ready && !it.loading } }
            first.createMaterial("Material", "Description") { }
            val material = withTimeout(10_000) { first.state.first { !it.saving && it.materials.size == 1 } }.materials.single()
            first.create(); first.field(name = "Entry", manufacturer = "Maker"); first.selectMaterial(material.id); first.save()
            withTimeout(10_000) { first.state.first { !it.editing && it.items.size == 1 } }
            first.renameField(CatalogField.MANUFACTURER, "Maker label") { }
            withTimeout(10_000) { first.state.first { !it.saving && it.fieldLabels[CatalogField.MANUFACTURER.id] == "Maker label" } }
            first.toggleColumn(CatalogField.COUNTRY)
            first.adjustColumnWidth(CatalogField.MODEL, 20)
            first.moveColumn(CatalogField.COUNTRY, -1)
        } finally { first.close() }
        val second = CollectionModel(prefs = preferences)
        try {
            val restored = withTimeout(10_000) { second.state.first { it.ready && !it.loading && it.items.size == 1 && it.fieldLabels[CatalogField.MANUFACTURER.id] == "Maker label" } }
            assertEquals("Maker", restored.items.single().manufacturer)
            assertEquals("Material", restored.materials.single { it.id == restored.items.single().materialId }.label)
            assertTrue(CatalogField.COUNTRY.id in restored.hiddenColumns)
            assertEquals(200, restored.columnWidths[CatalogField.MODEL.id])
            assertTrue(restored.columnOrder.indexOf(CatalogField.COUNTRY.id) < restored.columnOrder.indexOf(CatalogField.MODEL.id))
        } finally { second.close() }
    }
    @Test fun switchingVaultDoesNotDiscardAnUnfinishedCellEdit() = runBlocking {
        val first = Files.createTempDirectory("gasp-vault-edit-first-")
        val second = Files.createTempDirectory("gasp-vault-edit-second-")
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(first)
            withTimeout(10_000) { model.state.first { it.ready && !it.loading } }
            model.create(); model.field(name = "Saved card"); model.save()
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 } }
            val id = created.items.single().id
            model.openTableCell(id, CatalogField.MANUFACTURER)
            model.tableValue("Pending value")
            model.openVault(second)
            assertEquals(first.toRealPath().toString(), model.state.value.vaultId)
            assertEquals("Pending value", model.state.value.tableEdit?.value)
            model.saveTableCell()
            withTimeout(10_000) { model.state.first { !it.saving && it.tableEdit == null && it.items.singleOrNull()?.manufacturer == "Pending value" } }
            model.openVault(second)
            withTimeout(10_000) { model.state.first { it.ready && it.vaultId == second.toRealPath().toString() } }
            model.openVault(first)
            val reopened = withTimeout(10_000) { model.state.first { it.ready && it.vaultId == first.toRealPath().toString() && it.items.size == 1 } }
            assertEquals("Pending value", reopened.items.single().manufacturer)
        } finally { model.close() }
    }
    @Test fun savedCellIsNotReportedAsFailedIfNextRowDisappears() = runBlocking {
        val path = Files.createTempDirectory("gasp-next-missing-")
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(path)
            withTimeout(10_000) { model.state.first { it.ready && !it.loading } }
            model.create(); model.field(name = "First"); model.save()
            withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 } }
            model.create(); model.field(name = "Second"); model.save()
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 2 } }
            val first = created.items.first { it.name == "First" }
            val second = created.items.first { it.name == "Second" }
            model.openTableCell(first.id, CatalogField.NAME)
            model.tableValue("Changed")
            val other = openCatalog(path.resolve("gasp.db"))
            try { CatalogRepository(other).delete(second.id) } finally { other.close() }
            model.saveTableCell(CellAddress(second.id, CatalogField.NAME))
            val done = withTimeout(10_000) { model.state.first { !it.saving && it.error?.contains("Изменение сохранено") == true } }
            assertTrue(done.tableEdit == null)
            val verify = openCatalog(path.resolve("gasp.db"))
            try { assertEquals("Changed", verify.catalogDao().find(first.id)?.name) } finally { verify.close() }
        } finally { model.close() }
    }

    @Test fun pastePreviewsOneCellAndRejectsRanges() = runBlocking {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-paste-"))
            withTimeout(10_000) { model.state.first { it.ready && !it.loading } }
            model.create(); model.field(name = "Card"); model.save()
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 } }
            val id = created.items.single().id
            model.pasteTableCell(id, CatalogField.MANUFACTURER, "Maker")
            assertEquals("Maker", model.state.value.tableEdit?.value)
            assertEquals(null, model.state.value.items.single().manufacturer)
            model.saveTableCell()
            withTimeout(10_000) { model.state.first { it.tableEdit == null && it.items.singleOrNull()?.manufacturer == "Maker" } }
            model.pasteTableCell(id, CatalogField.MODEL, "two\tvalues")
            assertTrue(model.state.value.tableEdit == null)
            assertTrue(model.state.value.error.orEmpty().contains("диапазон"))
            model.pasteTableCell(id, CatalogField.STATUS, "other")
            assertTrue(model.state.value.tableEdit == null)
            assertEquals(null, model.state.value.items.single().model)
            model.createMaterial("Steel", "") { }
            val withMaterial = withTimeout(10_000) { model.state.first { !it.saving && it.materials.size == 1 } }
            val materialId = withMaterial.materials.single().id
            model.pasteTableCell(id, CatalogField.MATERIAL, "steel")
            assertEquals(materialId, model.state.value.tableEdit?.value)
            model.saveTableCell()
            withTimeout(10_000) { model.state.first { it.tableEdit == null && it.items.singleOrNull()?.materialId == materialId } }
            model.pasteTableCell(id, CatalogField.MATERIAL, "unknown")
            assertTrue(model.state.value.tableEdit == null)
            assertTrue(model.state.value.error.orEmpty().contains("не найден"))
            assertEquals(materialId, model.state.value.items.single().materialId)
        } finally { model.close() }
    }

    @Test fun chosenThemeIsRestoredWhenModelIsRecreated() {
        val preferences = MemoryPreferences()
        val first = CollectionModel(prefs = preferences)
        first.chooseTheme("Midnight")
        first.toggleColumn(CatalogField.NAME)
        first.toggleColumn(CatalogField.COUNTRY)
        first.adjustColumnWidth(CatalogField.MODEL, 20)
        first.moveColumn(CatalogField.COUNTRY, -1)
        first.moveColumn(CatalogField.NAME, 1)
        assertEquals(CatalogField.NAME.id, first.state.value.columnOrder.first())
        assertTrue(first.state.value.columnOrder.indexOf(CatalogField.COUNTRY.id) < first.state.value.columnOrder.indexOf(CatalogField.MODEL.id))
        first.toggleFieldVisibility(DisplayArea.Overview, CatalogField.MODEL)
        first.toggleFieldVisibility(DisplayArea.Inspector, CatalogField.NAME)
        assertTrue(CatalogField.NAME.id !in first.state.value.hiddenColumns)
        first.close()
        val second = CollectionModel(prefs = preferences)
        try { assertEquals("Midnight", second.state.value.themeName); assertTrue(CatalogField.COUNTRY.id in second.state.value.hiddenColumns); assertEquals(200, second.state.value.columnWidths[CatalogField.MODEL.id]); assertTrue(second.state.value.columnOrder.indexOf(CatalogField.COUNTRY.id) < second.state.value.columnOrder.indexOf(CatalogField.MODEL.id)); assertTrue(!second.state.value.fieldVisible(CatalogField.MODEL, DisplayArea.Overview)); assertTrue(second.state.value.fieldVisible(CatalogField.NAME, DisplayArea.Inspector)) } finally { second.close() }
    }

    @Test fun createsEditsAndRestoresCard() = runBlocking {
        val path = Files.createTempDirectory("gasp-model-")
        val model = CollectionModel(persistSettings = false)
        try {
            model.chooseTheme("Light")
            assertEquals("Light", model.state.value.themeName)
            model.chooseTheme("unknown")
            assertEquals("Light", model.state.value.themeName)
            model.openVault(path)
            withTimeout(10_000) { model.state.first { it.ready && !it.loading } }
            assertEquals("Light", model.state.value.themeName)
            model.create()
            model.field(name = "Test", model = "Model", currentRecord = "Condition", spineMeasurement = "wrong")
            model.save()
            val invalid = withTimeout(10_000) { model.state.first { it.error?.startsWith("Обух:") == true } }
            assertTrue(invalid.editing)
            assertEquals("wrong", invalid.spineMeasurement)
            assertTrue(invalid.items.isEmpty())
            model.field(spineMeasurement = "2,5", acquiredOn = "2024-02-29")
            model.save()
            model.save()
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 && it.selectedId != null } }
            assertEquals(1, created.items.size)
            assertEquals("Model", created.items.single().model)
            assertEquals("2.5", created.items.single().spineMeasurement)
            assertEquals("2024-02-29", created.items.single().acquiredOn)
            model.edit()
            model.field(name = "Renamed")
            model.save()
            withTimeout(10_000) { model.state.first { !it.editing && it.items.singleOrNull()?.name == "Renamed" } }
            model.confirmDelete(true)
            model.delete()
            val deleted = withTimeout(10_000) { model.state.first { !it.saving && it.items.isEmpty() && it.deleted.size == 1 } }
            assertTrue(deleted.selectedId == null)
            model.restore(deleted.deleted.single().id)
            val restored = withTimeout(10_000) { model.state.first { it.items.size == 1 && it.deleted.isEmpty() } }
            assertEquals("Renamed", restored.items.single().name)
            assertEquals("2.5", restored.items.single().spineMeasurement)
        } finally {
            model.close()
        }
    }
}
