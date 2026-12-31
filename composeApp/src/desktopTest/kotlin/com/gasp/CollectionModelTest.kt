package com.gasp

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class CollectionModelTest {
    @Test fun createsEditsAndRestoresCard() = runBlocking {
        val path = Files.createTempDirectory("gasp-model-")
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(path)
            withTimeout(10_000) { model.state.first { it.ready && !it.loading } }
            model.create()
            model.field(name = "Test", model = "Model", currentRecord = "Condition")
            model.save()
            val created = withTimeout(10_000) { model.state.first { !it.editing && it.items.size == 1 && it.selectedId != null } }
            assertEquals("Model", created.items.single().model)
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
        } finally {
            model.close()
        }
    }
}
