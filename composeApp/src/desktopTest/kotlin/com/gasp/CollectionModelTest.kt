package com.gasp

import java.nio.file.Files
import java.util.prefs.AbstractPreferences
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
    @Test fun chosenThemeIsRestoredWhenModelIsRecreated() {
        val preferences = MemoryPreferences()
        val first = CollectionModel(prefs = preferences)
        first.chooseTheme("Midnight")
        first.close()
        val second = CollectionModel(prefs = preferences)
        try { assertEquals("Midnight", second.state.value.themeName) } finally { second.close() }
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
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 && it.selectedId != null } }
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
