package com.gasp.data

import kotlinx.serialization.json.Json

/** Built-in identities remain stable even when labels or presentation order change. */
enum class CatalogField(val id: String, val key: String, val label: String, val type: FieldType, val editable: Boolean = true) {
    NAME("f67dbef9-381d-453d-b85b-16bd8c24c601", "name", "Название", FieldType.Text),
    MANUFACTURER("0ffb31bc-5f08-44bb-9827-0fc4b2cc9e0a", "manufacturer", "Производитель", FieldType.Text),
    MODEL("5280ec52-4026-4c73-8fe0-83fd18ce0df1", "model", "Модель", FieldType.Text),
    COUNTRY("d4c1e388-c83b-4e40-b571-54c4b369c389", "country", "Страна", FieldType.Text),
    PRODUCTION_YEAR("60ca9ab6-a948-4357-a03a-059129479a5c", "productionYear", "Год или период производства", FieldType.Text),
    MATERIAL("c33d8723-18fd-47d3-987b-3784474d8653", "materialId", "Материал", FieldType.Material),
    SPINE("d78c1977-597d-4613-8b5a-75eb32a45c38", "spineMeasurement", "Обух, архивное измерение (мм)", FieldType.Decimal),
    BLADE_WIDTH("b9305db9-ebc5-4409-a6a2-1be15f343096", "bladeWidthRecord", "Ширина полотна, архивное измерение (мм)", FieldType.Decimal),
    ACQUIRED_ON("a1c9429e-5281-421b-81e2-66ed6b8ce519", "acquiredOn", "Дата приобретения (ГГГГ-ММ-ДД)", FieldType.Date),
    CURRENT_RECORD("4f1a5d47-9849-4d9b-9903-ef02a5437723", "currentRecord", "Текущее состояние", FieldType.Multiline),
    DESCRIPTION("c450b48e-35ce-454b-a975-75d24f05eb3d", "description", "Описание", FieldType.Multiline),
    TAGS("8768a5df-df54-4d89-8a50-3b9af8e0aa3e", "tags", "Теги (через запятую)", FieldType.Text),
    STATUS("e252a4ce-078b-48da-b297-bc3230edb9cf", "status", "Статус", FieldType.Status, false),
}

enum class FieldType { Text, Multiline, Decimal, Date, Material, Status }
enum class DisplayArea(val label: String) { Overview("Обзор"), Inspector("Инспектор"), Catalog("Каталог"), Table("Таблица") }

data class RazorDraft(
    val name: String = "", val manufacturer: String = "", val model: String = "", val country: String = "",
    val productionYear: String = "", val materialId: String? = null, val spineMeasurement: String = "",
    val bladeWidthRecord: String = "", val acquiredOn: String = "", val currentRecord: String = "",
    val description: String = "", val tags: String = "",
) {
    fun withValue(field: CatalogField, value: String): RazorDraft = when (field) {
        CatalogField.NAME -> copy(name = value)
        CatalogField.MANUFACTURER -> copy(manufacturer = value)
        CatalogField.MODEL -> copy(model = value)
        CatalogField.COUNTRY -> copy(country = value)
        CatalogField.PRODUCTION_YEAR -> copy(productionYear = value)
        CatalogField.MATERIAL -> copy(materialId = value.ifEmpty { null })
        CatalogField.SPINE -> copy(spineMeasurement = value)
        CatalogField.BLADE_WIDTH -> copy(bladeWidthRecord = value)
        CatalogField.ACQUIRED_ON -> copy(acquiredOn = value)
        CatalogField.CURRENT_RECORD -> copy(currentRecord = value)
        CatalogField.DESCRIPTION -> copy(description = value)
        CatalogField.TAGS -> copy(tags = value)
        CatalogField.STATUS -> throw IllegalArgumentException("Статус нельзя изменить в таблице")
    }
}

fun RazorEntity.toDraft() = RazorDraft(name, manufacturer.orEmpty(), model.orEmpty(), country.orEmpty(), productionYear.orEmpty(), materialId, spineMeasurement.orEmpty(), bladeWidthRecord.orEmpty(), acquiredOn.orEmpty(), currentRecord.orEmpty(), description.orEmpty(), Json.decodeFromString<List<String>>(tagsJson).joinToString(", "))

fun RazorEntity.fieldValue(field: CatalogField): String = when (field) {
    CatalogField.NAME -> name
    CatalogField.MANUFACTURER -> manufacturer.orEmpty()
    CatalogField.MODEL -> model.orEmpty()
    CatalogField.COUNTRY -> country.orEmpty()
    CatalogField.PRODUCTION_YEAR -> productionYear.orEmpty()
    CatalogField.MATERIAL -> materialId.orEmpty()
    CatalogField.SPINE -> spineMeasurement.orEmpty()
    CatalogField.BLADE_WIDTH -> bladeWidthRecord.orEmpty()
    CatalogField.ACQUIRED_ON -> acquiredOn.orEmpty()
    CatalogField.CURRENT_RECORD -> currentRecord.orEmpty()
    CatalogField.DESCRIPTION -> description.orEmpty()
    CatalogField.TAGS -> Json.decodeFromString<List<String>>(tagsJson).joinToString(", ")
    CatalogField.STATUS -> status
}

fun CatalogField.displayLabel(): String = when (this) {
    CatalogField.PRODUCTION_YEAR -> "Год или период"
    CatalogField.SPINE -> "Обух (архивное измерение)"
    CatalogField.BLADE_WIDTH -> "Ширина полотна (архивное измерение)"
    CatalogField.ACQUIRED_ON -> "Дата приобретения"
    CatalogField.TAGS -> "Теги"
    else -> label
}

fun RazorEntity.displayValue(field: CatalogField, materialNames: Map<String, String>): String {
    val raw = fieldValue(field)
    return when (field) {
        CatalogField.MATERIAL -> materialNames[raw] ?: "—"
        CatalogField.STATUS -> if (status == "in_collection") "В коллекции" else status
        CatalogField.SPINE, CatalogField.BLADE_WIDTH -> if (raw.isEmpty()) "—" else "$raw мм"
        else -> raw.ifEmpty { "—" }
    }
}

data class CellAddress(val razorId: String, val field: CatalogField)

/** Traverse the currently visible rows in display order, skipping read-only columns. */
fun adjacentEditableCell(rows: List<String>, columns: List<CatalogField>, current: CellAddress, backwards: Boolean = false): CellAddress? {
    val editable = columns.filter { it.editable }.distinct()
    val rowIndex = rows.indexOf(current.razorId)
    val columnIndex = editable.indexOf(current.field)
    if (rowIndex < 0 || columnIndex < 0 || editable.isEmpty()) return null
    val offset = if (backwards) -1 else 1
    val nextIndex = rowIndex * editable.size + columnIndex + offset
    if (nextIndex < 0 || nextIndex >= rows.size * editable.size) return null
    return CellAddress(rows[nextIndex / editable.size], editable[nextIndex % editable.size])
}

fun tableColumnLabel(index: Int): String {
    require(index >= 0)
    var value = index + 1
    var result = ""
    while (value > 0) { value--; result = ('A' + value % 26) + result; value /= 26 }
    return result
}
