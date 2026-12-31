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
