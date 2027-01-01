package com.gasp.data

import java.nio.file.Files
import androidx.room.useWriterConnection
import androidx.sqlite.execSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class CatalogRepositoryTest {
    @Test fun migrationFromVersionSixPreservesCatalogAndCreatesAttributeSettings() = runBlocking {
        val path = Files.createTempDirectory("gasp-v6-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `materialId` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, `model` TEXT, `country` TEXT, `productionYear` TEXT, `currentRecord` TEXT, `status` TEXT NOT NULL DEFAULT 'in_collection', `spineMeasurement` TEXT, `bladeWidthRecord` TEXT, `acquiredOn` TEXT, `archivedAt` TEXT, `tagsJson` TEXT NOT NULL DEFAULT '[]', PRIMARY KEY(`id`), FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_razors_materialId` ON `razors` (`materialId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, `description` TEXT, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, 'c5d922eb163c0a54bae199a5e2c078d0')")
            connection.execSQL("PRAGMA user_version = 6")
            connection.execSQL("INSERT INTO materials (id,label,description) VALUES ('material','Steel','Desc')")
            connection.execSQL("INSERT INTO razors (id,name,materialId,createdAt,updatedAt,revision,tagsJson) VALUES ('one','One','material','2020','2020',1,'[\"tag\"]')")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','created','2020')")
        }
        val db = openCatalog(path)
        val repo = CatalogRepository(db)
        assertEquals("material", repo.razors.first().single().materialId)
        assertEquals("Desc", repo.materials.first().single().description)
        assertEquals(emptyList(), repo.attributeSettings.first())
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }
    @Test fun fieldRenameRetainsIdentityAndSurvivesReopen() = runBlocking {
        val path = Files.createTempDirectory("gasp-field-").resolve("catalog.db")
        var db = openCatalog(path)
        var repo = CatalogRepository(db)
        val id = repo.saveDraft(null, RazorDraft(name = "Item", manufacturer = "Maker"))
        val fieldId = CatalogField.MANUFACTURER.id
        repo.renameField(CatalogField.MANUFACTURER, "Мастер")
        assertEquals("Мастер", repo.attributeSettings.first().single().label)
        assertFailsWith<IllegalArgumentException> { repo.renameField(CatalogField.MANUFACTURER, "Название") }
        assertFailsWith<IllegalArgumentException> { repo.renameField(CatalogField.MANUFACTURER, " ") }
        assertEquals("Maker", db.catalogDao().find(id)?.manufacturer)
        db.close()
        db = openCatalog(path); repo = CatalogRepository(db)
        assertEquals(fieldId, repo.attributeSettings.first().single().fieldId)
        assertEquals("Мастер", repo.attributeSettings.first().single().label)
        repo.renameField(CatalogField.MANUFACTURER, CatalogField.MANUFACTURER.label)
        assertEquals(emptyList(), repo.attributeSettings.first())
        assertEquals("Maker", repo.razors.first().single().manufacturer)
        db.close()
    }

    @Test fun migrationFromVersionFiveKeepsMaterialLinksAndTags() = runBlocking {
        val path = Files.createTempDirectory("gasp-v5-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `materialId` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, `model` TEXT, `country` TEXT, `productionYear` TEXT, `currentRecord` TEXT, `status` TEXT NOT NULL DEFAULT 'in_collection', `spineMeasurement` TEXT, `bladeWidthRecord` TEXT, `acquiredOn` TEXT, `archivedAt` TEXT, `tagsJson` TEXT NOT NULL DEFAULT '[]', PRIMARY KEY(`id`), FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_razors_materialId` ON `razors` (`materialId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, '0182b11e94fa713c66f9100ee412122b')")
            connection.execSQL("PRAGMA user_version = 5")
            connection.execSQL("INSERT INTO materials (id,label) VALUES ('material','Steel')")
            connection.execSQL("INSERT INTO razors (id,name,materialId,createdAt,updatedAt,revision,tagsJson) VALUES ('one','One','material','2020','2020',1,'[\"tag\"]')")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','created','2020')")
        }
        val db = openCatalog(path)
        val item = CatalogRepository(db).razors.first().single()
        assertEquals("material", item.materialId)
        assertEquals("[\"tag\"]", item.tagsJson)
        assertEquals("Steel", db.catalogDao().findMaterial("material")?.label)
        assertEquals(null, db.catalogDao().findMaterial("material")?.description)
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }

    @Test fun renamingMaterialKeepsIdentityAndHistorySnapshot() = runBlocking {
        val path = Files.createTempDirectory("gasp-material-").resolve("catalog.db")
        val db = openCatalog(path)
        val repo = CatalogRepository(db)
        val material = repo.addMaterial("Old", "Original description")
        assertFailsWith<IllegalArgumentException> { repo.addMaterial("Old", "Different") }
        val id = repo.saveDraft(null, RazorDraft(name = "Razor", materialId = material))
        repo.renameMaterial(material, "New", "New description")
        assertEquals("New description", db.catalogDao().findMaterial(material)?.description)
        assertEquals(material, db.catalogDao().find(id)?.materialId)
        assertEquals("New", db.catalogDao().findMaterial(material)?.label)
        val original = db.catalogDao().history(id).single().afterSnapshot.orEmpty()
        kotlin.test.assertTrue(original.contains("\"materialLabel\":\"Old\""))
        val row = db.catalogDao().find(id)!!
        repo.updateField(id, CatalogField.MODEL, "Changed", row.revision)
        val updated = db.catalogDao().history(id).single { it.event == "updated" }.afterSnapshot.orEmpty()
        kotlin.test.assertTrue(updated.contains("\"materialLabel\":\"New\""))
        repo.addMaterial("Another")
        assertFailsWith<IllegalArgumentException> { repo.renameMaterial(material, "Another") }
        assertEquals("New", db.catalogDao().findMaterial(material)?.label)
        db.close()
    }

    @Test fun overviewAndTableShareUpdateValidationAndHistory() = runBlocking {
        val path = Files.createTempDirectory("gasp-shared-").resolve("catalog.db")
        val db = openCatalog(path)
        val repo = CatalogRepository(db)
        val material = repo.addMaterial("Steel")
        val id = repo.saveDraft(null, RazorDraft(name = "First", country = "France", materialId = material, spineMeasurement = "2,5", tags = "rare"))
        var row = repo.razors.first().single()
        assertEquals("2.5", row.spineMeasurement)
        repo.updateField(id, CatalogField.MODEL, "Model", row.revision)
        row = repo.razors.first().single()
        assertEquals("Model", row.model)
        assertEquals("France", row.country)
        assertEquals(material, row.materialId)
        assertEquals("[\"rare\"]", row.tagsJson)
        val before = db.catalogDao().history(id).size
        repo.updateField(id, CatalogField.SPINE, "2,50", row.revision)
        assertEquals(before, db.catalogDao().history(id).size)
        assertEquals(row.revision, db.catalogDao().find(id)?.revision)
        assertFailsWith<IllegalArgumentException> { repo.updateField(id, CatalogField.ACQUIRED_ON, "2023-02-29", row.revision) }
        assertFailsWith<IllegalArgumentException> { repo.updateField(id, CatalogField.STATUS, "custom", row.revision) }
        assertFailsWith<IllegalArgumentException> { repo.updateField(id, CatalogField.NAME, "Stale", row.revision - 1) }
        assertEquals("First", db.catalogDao().find(id)?.name)
        db.close()
    }

    @Test fun migrationFromVersionFourKeepsDetailsAndInitializesTags() = runBlocking {
        val path = Files.createTempDirectory("gasp-v4-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `materialId` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, `model` TEXT, `country` TEXT, `productionYear` TEXT, `currentRecord` TEXT, `status` TEXT NOT NULL DEFAULT 'in_collection', `spineMeasurement` TEXT, `bladeWidthRecord` TEXT, `acquiredOn` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_razors_materialId` ON `razors` (`materialId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, '92ff6113663afd5bcb8e5fff37a6d006')")
            connection.execSQL("PRAGMA user_version = 4")
            connection.execSQL("INSERT INTO materials (id,label) VALUES ('material','Steel')")
            connection.execSQL("INSERT INTO razors (id,name,materialId,description,createdAt,updatedAt,revision,model,currentRecord,spineMeasurement,acquiredOn) VALUES ('one','One','material','Existing','2020','2020',2,'Model','Keep record','2.5','2024-01-01')")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','updated','2020')")
        }
        initializeVault(path.parent)
        val db = openCatalog(path)
        val item = CatalogRepository(db).razors.first().single()
        assertEquals("Model", item.model)
        assertEquals("2.5", item.spineMeasurement)
        assertEquals("2024-01-01", item.acquiredOn)
        assertEquals(null, item.archivedAt)
        assertEquals("[]", item.tagsJson)
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }
    @Test fun tagsAndArchiveSurviveReopenAndRecordHistory() = runBlocking {
        val path = Files.createTempDirectory("gasp-archive-").resolve("catalog.db")
        var db = openCatalog(path)
        var repo = CatalogRepository(db)
        val id = repo.save(null, "Item", "", null, "", tags = " old , rare, old ")
        assertEquals("[\"old\",\"rare\"]", db.catalogDao().find(id)?.tagsJson)
        repo.setArchived(id, true)
        assertEquals(emptyList(), repo.razors.first())
        assertEquals(id, repo.archived.first().single().id)
        assertFailsWith<IllegalArgumentException> { repo.save(id, "Change", "", null, "", 2) }
        db.close()
        db = openCatalog(path); repo = CatalogRepository(db)
        assertEquals(id, repo.archived.first().single().id)
        repo.setArchived(id, false)
        assertEquals("[\"old\",\"rare\"]", repo.razors.first().single().tagsJson)
        assertEquals(setOf("created", "archived", "unarchived"), db.catalogDao().history(id).map { it.event }.toSet())
        db.close()
    }
    @Test fun migrationFromVersionThreeKeepsDetailsAndUsesNullForNewFields() = runBlocking {
        val path = Files.createTempDirectory("gasp-v3-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `materialId` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, `model` TEXT, `country` TEXT, `productionYear` TEXT, `currentRecord` TEXT, `status` TEXT NOT NULL DEFAULT 'in_collection', PRIMARY KEY(`id`), FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_razors_materialId` ON `razors` (`materialId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, '70c0ddf52397743a54098521ebc6172a')")
            connection.execSQL("PRAGMA user_version = 3")
            connection.execSQL("INSERT INTO materials (id,label) VALUES ('material','Steel')")
            connection.execSQL("INSERT INTO razors (id,name,materialId,description,createdAt,updatedAt,revision,model,currentRecord) VALUES ('one','One','material','Existing','2020','2020',2,'Model','Keep record')")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','updated','2020')")
        }
        val db = openCatalog(path)
        val item = CatalogRepository(db).razors.first().single()
        assertEquals("Model", item.model)
        assertEquals("Keep record", item.currentRecord)
        assertEquals("material", item.materialId)
        assertEquals(null, item.spineMeasurement)
        assertEquals(null, item.bladeWidthRecord)
        assertEquals(null, item.acquiredOn)
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }
    @Test fun validatesAndPreservesOptionalCatalogValues() = runBlocking {
        val path = Files.createTempDirectory("gasp-values-").resolve("catalog.db")
        var db = openCatalog(path)
        var repo = CatalogRepository(db)
        val id = repo.save(null, "Example", "", null, "", spineMeasurement = "2,500", bladeWidthRecord = "18.250", acquiredOn = "2024-02-29")
        val first = db.catalogDao().find(id)!!
        assertEquals("2.5", first.spineMeasurement)
        assertEquals("18.25", first.bladeWidthRecord)
        assertEquals("2024-02-29", first.acquiredOn)
        for (invalid in listOf("0", "-2", "1e4", "1,2,3", "no")) {
            assertFailsWith<IllegalArgumentException> { repo.save(id, "Example", "", null, "", first.revision, spineMeasurement = invalid) }
        }
        for (invalid in listOf("2023-02-29", "29.02.2024", "2024-2-9")) {
            assertFailsWith<IllegalArgumentException> { repo.save(id, "Example", "", null, "", first.revision, acquiredOn = invalid) }
        }
        assertEquals(first, db.catalogDao().find(id))
        assertEquals(1, db.catalogDao().history(id).size)
        db.close()
        db = openCatalog(path); repo = CatalogRepository(db)
        val reopened = repo.razors.first().single()
        assertEquals(first, reopened)
        repo.save(id, "Example", "", null, "", reopened.revision)
        val cleared = db.catalogDao().find(id)!!
        assertEquals(null, cleared.spineMeasurement)
        assertEquals(null, cleared.bladeWidthRecord)
        assertEquals(null, cleared.acquiredOn)
        db.close()
    }
    @Test fun migrationFromVersionTwoPreservesExistingValues() = runBlocking {
        val path = Files.createTempDirectory("gasp-v2-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `materialId` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_razors_materialId` ON `razors` (`materialId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, '81366642287dd664f319964725cddf44')")
            connection.execSQL("PRAGMA user_version = 2")
            connection.execSQL("INSERT INTO materials (id,label) VALUES ('material','Steel')")
            connection.execSQL("INSERT INTO razors (id,name,materialId,description,createdAt,updatedAt,revision) VALUES ('one','One','material','Existing','2020','2020',2)")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','updated','2020')")
        }
        val db = openCatalog(path)
        val item = CatalogRepository(db).razors.first().single()
        assertEquals("one", item.id)
        assertEquals("material", item.materialId)
        assertEquals("Existing", item.description)
        assertEquals(null, item.currentRecord)
        assertEquals("in_collection", item.status)
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }
    @Test fun detailsSurviveReopenAndHistoryKeepsSnapshot() = runBlocking {
        val path = Files.createTempDirectory("gasp-details-").resolve("catalog.db")
        var db = openCatalog(path)
        var repo = CatalogRepository(db)
        val record = "  First line\nSecond line  "
        val id = repo.save(null, "Razor", "Maker", null, "Description", model = "Model", country = "France", productionYear = "1900–1910", currentRecord = record)
        db.close()
        db = openCatalog(path); repo = CatalogRepository(db)
        val item = repo.razors.first().single()
        assertEquals("Model", item.model)
        assertEquals("France", item.country)
        assertEquals("1900–1910", item.productionYear)
        assertEquals(record, item.currentRecord)
        assertEquals("in_collection", item.status)
        repo.save(id, "Razor", "Maker", null, "Description", item.revision, currentRecord = "Changed")
        val history = db.catalogDao().history(id)
        val previous = history.single { it.event == "created" }.afterSnapshot.orEmpty()
        kotlin.test.assertTrue(previous.contains("First line"))
        kotlin.test.assertFalse(previous.contains("Changed"))
        db.close()
    }
    @Test fun migrationPreservesCardsMaterialsAndHistory() = runBlocking {
        val path = Files.createTempDirectory("gasp-migration-").resolve("catalog.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            connection.execSQL("CREATE TABLE IF NOT EXISTS `razors` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturer` TEXT, `material` TEXT, `description` TEXT, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deletedAt` TEXT, PRIMARY KEY(`id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` TEXT NOT NULL, `razorId` TEXT NOT NULL, `event` TEXT NOT NULL, `beforeSnapshot` TEXT, `afterSnapshot` TEXT, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`razorId`) REFERENCES `razors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_history_razorId` ON `history` (`razorId`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, '2d1f0855c1fd597a1e84cde071b095e1')")
            connection.execSQL("PRAGMA user_version = 1")
            connection.execSQL("INSERT INTO razors (id,name,material,createdAt,updatedAt,revision) VALUES ('one','One','  Steel  ','2020','2020',1)")
            connection.execSQL("INSERT INTO razors (id,name,material,createdAt,updatedAt,revision) VALUES ('two','Two','Steel','2020','2020',1)")
            connection.execSQL("INSERT INTO razors (id,name,material,createdAt,updatedAt,revision) VALUES ('three','Three',NULL,'2020','2020',1)")
            connection.execSQL("INSERT INTO history (id,razorId,event,createdAt) VALUES ('h','one','created','2020')")
        }
        val db = openCatalog(path)
        val repo = CatalogRepository(db)
        val cards = repo.razors.first().associateBy { it.id }
        val materials = repo.materials.first()
        assertEquals(3, cards.size)
        assertEquals(1, materials.size)
        assertEquals("Steel", materials.single().label)
        assertEquals(materials.single().id, cards.getValue("one").materialId)
        assertEquals(materials.single().id, cards.getValue("two").materialId)
        assertEquals(null, cards.getValue("three").materialId)
        assertEquals("h", db.catalogDao().history("one").single().id)
        db.close()
    }
    @Test fun failedHistoryWriteRollsBackCardChange() = runBlocking {
        val path = Files.createTempDirectory("gasp-rollback-").resolve("catalog.db")
        val db = openCatalog(path)
        val repo = CatalogRepository(db)
        val id = repo.save(null, "Original", "", null, "")
        db.useWriterConnection { it.usePrepared("CREATE TRIGGER reject_history BEFORE INSERT ON history BEGIN SELECT RAISE(ABORT, 'test failure'); END") { statement -> statement.step() } }
        assertFailsWith<Exception> { repo.save(id, "Changed", "", null, "", 1) }
        assertEquals("Original", db.catalogDao().find(id)?.name)
        assertEquals(1, db.catalogDao().history(id).size)
        db.close()
    }
    @Test fun changesAndHistorySurviveReopen() = runBlocking {
        val path = Files.createTempDirectory("gasp-test-").resolve("catalog.db")
        var db = openCatalog(path)
        var repo = CatalogRepository(db)
        assertFailsWith<IllegalArgumentException> { repo.save(null, " ", "", null, "") }
        val id = repo.save(null, " First ", "", null, "")
        val materialId = repo.addMaterial("Steel")
        assertEquals(materialId, repo.addMaterial("Steel"))
        repo.save(id, "Second", "Maker", materialId, "", 1)
        assertEquals(materialId, db.catalogDao().find(id)?.materialId)
        assertFailsWith<IllegalArgumentException> { repo.save(id, "Stale", "", null, "", 1) }
        assertEquals("Second", db.catalogDao().find(id)?.name)
        assertFailsWith<IllegalArgumentException> { repo.save(id, "Second", "Maker", "unknown", "", 2) }
        assertEquals(listOf("Second"), repo.razors.first().map { it.name })
        assertEquals(listOf("created", "updated"), db.catalogDao().history(id).map { it.event })
        db.close()
        db = openCatalog(path); repo = CatalogRepository(db)
        assertEquals("Second", repo.razors.first().single().name)
        assertEquals("Maker", repo.razors.first().single().manufacturer)
        repo.delete(id)
        assertEquals(emptyList(), repo.razors.first())
        assertNotNull(db.catalogDao().find(id)?.deletedAt)
        assertEquals(3, db.catalogDao().history(id).size)
        repo.restore(id)
        assertEquals(id, repo.razors.first().single().id)
        assertEquals(4, db.catalogDao().history(id).size)
        db.close()
    }
}
