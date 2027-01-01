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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class CatalogRepository(private val db: CatalogDatabase) {
    val razors = db.catalogDao().observeAll()
    val materials = db.catalogDao().observeMaterials()
    val attributeSettings = db.catalogDao().observeAttributeSettings()
    val deleted = db.catalogDao().observeDeleted()
    val archived = db.catalogDao().observeArchived()
    suspend fun save(id: String?, name: String, manufacturer: String, materialId: String?, description: String, expectedRevision: Int? = null, model: String = "", country: String = "", productionYear: String = "", currentRecord: String = "", spineMeasurement: String = "", bladeWidthRecord: String = "", acquiredOn: String = "", tags: String = ""): String = saveDraft(
        id, RazorDraft(name, manufacturer, model, country, productionYear, materialId, spineMeasurement, bladeWidthRecord, acquiredOn, currentRecord, description, tags), expectedRevision,
    )

    suspend fun findActive(id: String): RazorEntity? = withContext(Dispatchers.IO) {
        db.catalogDao().find(id)?.takeIf { it.deletedAt == null && it.archivedAt == null }
    }

    suspend fun saveDraft(id: String?, draft: RazorDraft, expectedRevision: Int? = null): String = withContext(Dispatchers.IO) {
        db.useWriterConnection { connection -> connection.immediateTransaction {
            writeDraft(db.catalogDao(), id, draft, expectedRevision)
        } }
    }

    private suspend fun writeDraft(dao: CatalogDao, id: String?, draft: RazorDraft, expectedRevision: Int?): String {
        val cleaned = draft.name.trim()
        require(cleaned.isNotEmpty()) { "Введите название карточки" }
        val spine = parseMeasurement(draft.spineMeasurement, "Обух")
        val blade = parseMeasurement(draft.bladeWidthRecord, "Ширина полотна")
        val date = parseDate(draft.acquiredOn)
        val tagValues = draft.tags.split(',').map(String::trim).filter(String::isNotEmpty).distinct()
        val tagsJson = Json.encodeToString(tagValues)
        val before = id?.let { dao.find(it) ?: error("Карточка не найдена") }
        require(before == null || expectedRevision == before.revision) { "Карточка изменилась. Обновите данные и повторите" }
        require(before?.deletedAt == null) { "Карточка находится в корзине" }
        require(before?.archivedAt == null) { "Карточка находится в архиве" }
        require(draft.materialId == null || dao.findMaterial(draft.materialId) != null) { "Материал не найден" }
        val now = Instant.now().toString()
        val current = RazorEntity(before?.id ?: UUID.randomUUID().toString(), cleaned, draft.manufacturer.trim().ifEmpty { null }, draft.materialId,
            draft.description.takeUnless { it.isBlank() }, before?.createdAt ?: now, now, (before?.revision ?: 0) + 1,
            model = draft.model.trim().ifEmpty { null }, country = draft.country.trim().ifEmpty { null }, productionYear = draft.productionYear.trim().ifEmpty { null },
            currentRecord = draft.currentRecord.takeUnless { it.isBlank() }, status = before?.status ?: "in_collection", spineMeasurement = spine,
            bladeWidthRecord = blade, acquiredOn = date, tagsJson = tagsJson)
        if (before != null && current.copy(updatedAt = before.updatedAt, revision = before.revision) == before) return before.id
        if (before == null) dao.insert(current) else dao.update(current)
        dao.insertHistory(HistoryEntity(UUID.randomUUID().toString(), current.id, if (before == null) "created" else "updated", if (before != null) snapshot(before) else null, snapshot(current), now))
        return current.id
    }

    internal suspend fun applyRange(preview: PastePreview) = withContext(Dispatchers.IO) {
        require(preview.errors.isEmpty() && preview.rows.isNotEmpty()) { "Исправьте ошибки перед вставкой" }
        require(preview.rows.map { it.id }.distinct().size == preview.rows.size) { "Повторяющаяся строка" }
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            for (row in preview.rows) {
                try { writeDraft(dao, row.id, row.draft, row.revision) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { throw IllegalArgumentException("Строка ${row.rowNumber}: ${e.message ?: "ошибка сохранения"}", e) }
            }
        } }
    }

    suspend fun updateField(id: String, field: CatalogField, value: String, expectedRevision: Int) {
        require(field.editable) { "Поле доступно только для чтения" }
        val before = withContext(Dispatchers.IO) { db.catalogDao().find(id) } ?: error("Карточка не найдена")
        saveDraft(id, before.toDraft().withValue(field, value), expectedRevision)
    }

    suspend fun addMaterial(label: String, description: String = ""): String = withContext(Dispatchers.IO) {
        val normalized = label.trim()
        require(normalized.isNotEmpty()) { "Введите название материала" }
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            val existing = dao.findMaterialByLabel(normalized)
            if (existing != null) {
                require(description.isBlank() || existing.description == description) { "Материал уже существует; измените его описание в справочнике" }
                existing.id
            } else UUID.randomUUID().toString().also { dao.insertMaterial(MaterialEntity(it, normalized, description.takeUnless { text -> text.isBlank() })) }
        } }
    }
    suspend fun renameField(field: CatalogField, label: String) = withContext(Dispatchers.IO) {
        val normalized = label.trim()
        require(normalized.isNotEmpty()) { "Введите подпись атрибута" }
        require(normalized.length <= 80) { "Подпись атрибута слишком длинная" }
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            val existing = dao.getAttributeSettings().associate { it.fieldId to it.label }
            require(CatalogField.entries.none { it != field && (existing[it.id] ?: it.label).equals(normalized, ignoreCase = true) }) { "Атрибут с такой подписью уже существует" }
            if (normalized == field.label) dao.deleteAttributeSetting(field.id)
            else dao.upsertAttributeSetting(AttributeSettingEntity(field.id, normalized))
        } }
    }

    suspend fun renameMaterial(id: String, label: String, description: String? = null) = withContext(Dispatchers.IO) {
        val normalized = label.trim()
        require(normalized.isNotEmpty()) { "Введите название материала" }
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            val material = dao.findMaterial(id) ?: error("Материал не найден")
            val existing = dao.findMaterialByLabel(normalized)
            require(existing == null || existing.id == id) { "Материал с таким названием уже существует" }
            val updated = material.copy(label = normalized, description = description?.takeUnless { it.isBlank() } ?: if (description == null) material.description else null)
            if (material != updated) dao.updateMaterial(updated)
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
    suspend fun setArchived(id: String, archive: Boolean) = withContext(Dispatchers.IO) {
        db.useWriterConnection { connection -> connection.immediateTransaction {
            val dao = db.catalogDao()
            val before = dao.find(id) ?: error("Карточка не найдена")
            require(before.deletedAt == null) { "Карточка находится в корзине" }
            require((before.archivedAt == null) == archive) { "Состояние карточки уже изменилось" }
            val now = Instant.now().toString()
            val after = before.copy(archivedAt = if (archive) now else null, updatedAt = now, revision = before.revision + 1)
            dao.update(after)
            dao.insertHistory(HistoryEntity(UUID.randomUUID().toString(), id, if (archive) "archived" else "unarchived", snapshot(before), snapshot(after), now))
        } }
    }
    private suspend fun snapshot(value: RazorEntity): String {
        val materialLabel = value.materialId?.let { db.catalogDao().findMaterial(it)?.label }
        return Json.encodeToString(buildJsonObject {
        put("id", value.id); put("name", value.name); put("manufacturer", value.manufacturer); put("materialId", value.materialId); put("materialLabel", materialLabel); put("description", value.description); put("model", value.model); put("country", value.country); put("productionYear", value.productionYear); put("currentRecord", value.currentRecord); put("status", value.status); put("spineMeasurement", value.spineMeasurement); put("bladeWidthRecord", value.bladeWidthRecord); put("acquiredOn", value.acquiredOn); put("archivedAt", value.archivedAt); put("tags", Json.parseToJsonElement(value.tagsJson)); put("revision", value.revision); put("deletedAt", value.deletedAt)
    })
    }
}

internal fun parseMeasurement(input: String, label: String): String? {
    val text = input.trim().replace(',', '.')
    if (text.isEmpty()) return null
    require(text.matches(Regex("[0-9]+([.][0-9]+)?"))) { "$label: введите положительное число в мм" }
    val value = text.toBigDecimalOrNull()
    require(value != null && value > BigDecimal.ZERO) { "$label: введите положительное число в мм" }
    return value.stripTrailingZeros().toPlainString()
}

internal fun parseDate(input: String): String? {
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

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE razors ADD COLUMN archivedAt TEXT")
        connection.execSQL("ALTER TABLE razors ADD COLUMN tagsJson TEXT NOT NULL DEFAULT '[]'")
    }
}

private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE materials ADD COLUMN description TEXT")
    }
}

private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `attribute_settings` (`fieldId` TEXT NOT NULL, `label` TEXT NOT NULL, PRIMARY KEY(`fieldId`))")
    }
}

fun openCatalog(path: Path): CatalogDatabase = Room.databaseBuilder<CatalogDatabase>(name = path.toAbsolutePath().toString())
    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
