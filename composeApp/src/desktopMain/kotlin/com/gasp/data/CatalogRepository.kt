package com.gasp.data

import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.room.useWriterConnection
import androidx.room.immediateTransaction
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.nio.file.Path
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class CatalogRepository(private val db: CatalogDatabase) {
    val razors = db.catalogDao().observeAll()
    val materials = db.catalogDao().observeMaterials()
    val deleted = db.catalogDao().observeDeleted()
    suspend fun save(id: String?, name: String, manufacturer: String, materialId: String?, description: String, expectedRevision: Int? = null, model: String = "", country: String = "", productionYear: String = "", currentRecord: String = "", spineMeasurement: String = "", bladeWidthRecord: String = "", acquiredOn: String = "") = withContext(Dispatchers.IO) {
        val cleaned = name.trim()
        require(cleaned.isNotEmpty()) { "Введите название карточки" }
        val spine = parseMeasurement(spineMeasurement, "Обух")
        val blade = parseMeasurement(bladeWidthRecord, "Ширина полотна")
        val date = parseDate(acquiredOn)
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            val before = id?.let { dao.find(it) ?: error("Карточка не найдена") }
            require(before == null || expectedRevision == before.revision) { "Карточка изменилась. Отмените редактирование и откройте её заново" }
            require(before?.deletedAt == null) { "Карточка находится в корзине" }
            require(materialId == null || dao.findMaterial(materialId) != null) { "Материал не найден" }
            val now = Instant.now().toString()
            val current = RazorEntity(before?.id ?: UUID.randomUUID().toString(), cleaned, manufacturer.trim().ifEmpty { null }, materialId, description.takeUnless { it.isBlank() }, before?.createdAt ?: now, now, (before?.revision ?: 0) + 1, model = model.trim().ifEmpty { null }, country = country.trim().ifEmpty { null }, productionYear = productionYear.trim().ifEmpty { null }, currentRecord = currentRecord.takeUnless { it.isBlank() }, status = before?.status ?: "in_collection", spineMeasurement = spine, bladeWidthRecord = blade, acquiredOn = date)
            if (before == null) dao.insert(current) else dao.update(current)
            dao.insertHistory(HistoryEntity(UUID.randomUUID().toString(), current.id, if (before == null) "created" else "updated", before?.let(::snapshot), snapshot(current), now))
            current.id
        } }
    }
    suspend fun addMaterial(label: String): String = withContext(Dispatchers.IO) {
        val normalized = label.trim()
        require(normalized.isNotEmpty()) { "Введите название материала" }
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            dao.findMaterialByLabel(normalized)?.id ?: UUID.randomUUID().toString().also { dao.insertMaterial(MaterialEntity(it, normalized)) }
        } }
    }
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao(); val before = dao.find(id) ?: error("Карточка не найдена")
            require(before.deletedAt == null) { "Карточка уже удалена" }
            val now = Instant.now().toString(); val after = before.copy(deletedAt = now, updatedAt = now, revision = before.revision + 1)
            dao.update(after); dao.insertHistory(HistoryEntity(UUID.randomUUID().toString(), id, "deleted", snapshot(before), snapshot(after), now))
        } }
    }
    suspend fun restore(id: String) = withContext(Dispatchers.IO) {
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao(); val before = dao.find(id) ?: error("Карточка не найдена")
            require(before.deletedAt != null) { "Карточка не удалена" }
            val now = Instant.now().toString(); val after = before.copy(deletedAt = null, updatedAt = now, revision = before.revision + 1)
            dao.update(after); dao.insertHistory(HistoryEntity(UUID.randomUUID().toString(), id, "restored", snapshot(before), snapshot(after), now))
        } }
    }
    private fun snapshot(value: RazorEntity): String = Json.encodeToString(buildJsonObject {
        put("id", value.id); put("name", value.name); put("manufacturer", value.manufacturer); put("materialId", value.materialId); put("description", value.description); put("model", value.model); put("country", value.country); put("productionYear", value.productionYear); put("currentRecord", value.currentRecord); put("status", value.status); put("spineMeasurement", value.spineMeasurement); put("bladeWidthRecord", value.bladeWidthRecord); put("acquiredOn", value.acquiredOn); put("revision", value.revision); put("deletedAt", value.deletedAt)
    })
}

private fun parseMeasurement(input: String, label: String): String? {
    val text = input.trim().replace(',', '.')
    if (text.isEmpty()) return null
    require(text.matches(Regex("[0-9]+([.][0-9]+)?"))) { "$label: введите положительное число в мм" }
    val value = text.toBigDecimalOrNull()
    require(value != null && value > BigDecimal.ZERO) { "$label: введите положительное число в мм" }
    return value.stripTrailingZeros().toPlainString()
}

private fun parseDate(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return null
    require(text.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) { "Дата приобретения: используйте формат ГГГГ-ММ-ДД" }
    try { return LocalDate.parse(text).toString() }
    catch (_: DateTimeParseException) { throw IllegalArgumentException("Дата приобретения: используйте формат ГГГГ-ММ-ДД") }
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `materials` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`id`))")
        connection.execSQL("INSERT INTO materials(id, label) SELECT lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || substr(lower(hex(randomblob(2))), 2) || '-a' || substr(lower(hex(randomblob(2))), 2) || '-' || lower(hex(randomblob(6))), trim(material) FROM razors WHERE material IS NOT NULL AND trim(material) <> '' GROUP BY trim(material)")
        connection.execSQL("ALTER TABLE razors ADD COLUMN materialId TEXT REFERENCES materials(id) ON UPDATE NO ACTION ON DELETE NO ACTION")
        connection.execSQL("UPDATE razors SET materialId = (SELECT id FROM materials WHERE label = trim(razors.material)) WHERE material IS NOT NULL AND trim(material) <> ''")
        connection.execSQL("ALTER TABLE razors DROP COLUMN material")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_razors_materialId ON razors(materialId)")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE razors ADD COLUMN model TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN country TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN productionYear TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN currentRecord TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN status TEXT NOT NULL DEFAULT 'in_collection'")
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE razors ADD COLUMN spineMeasurement TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN bladeWidthRecord TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN acquiredOn TEXT")
    }
}

fun openCatalog(path: Path): CatalogDatabase = Room.databaseBuilder<CatalogDatabase>(name = path.toAbsolutePath().toString())
    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
