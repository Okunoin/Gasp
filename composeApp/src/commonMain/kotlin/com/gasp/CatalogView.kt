package com.gasp

import com.gasp.data.MaterialEntity
import com.gasp.data.RazorEntity
import kotlinx.serialization.json.Json

internal sealed interface MaterialFilter {
    data object All : MaterialFilter
    data object Unknown : MaterialFilter
    data class Selected(val id: String) : MaterialFilter
}

internal enum class CatalogSort(val label: String) {
    NameAscending("Название А–Я"),
    NameDescending("Название Я–А"),
    RecentlyUpdated("Недавно изменённые"),
    RecentlyCreated("Недавно добавленные"),
}

// Instant.toString() omits or varies fractional seconds, so normalize them before sorting.
private fun sortableInstant(value: String): String {
    if (!value.endsWith("Z")) return value
    val body = value.dropLast(1)
    val point = body.indexOf('.')
    return if (point < 0) "$body.000000000Z" else body.substring(0, point + 1) + body.substring(point + 1).padEnd(9, '0') + "Z"
}

internal fun catalogView(
    items: List<RazorEntity>,
    materials: List<MaterialEntity>,
    query: String,
    materialFilter: MaterialFilter,
    sort: CatalogSort,
): List<RazorEntity> {
    val labels = materials.associate { it.id to it.label }
    val needle = query.trim()
    val filtered = items.filter { item ->
        val matchesMaterial = when (materialFilter) {
            MaterialFilter.All -> true
            MaterialFilter.Unknown -> item.materialId == null
            is MaterialFilter.Selected -> item.materialId == materialFilter.id
        }
        matchesMaterial && (needle.isEmpty() || (listOfNotNull(item.name, item.manufacturer, item.model, item.country, labels[item.materialId]) + Json.decodeFromString<List<String>>(item.tagsJson)).any { it.contains(needle, ignoreCase = true) })
    }
    val name = compareBy<RazorEntity> { it.name.lowercase() }.thenBy { it.id }
    return when (sort) {
        CatalogSort.NameAscending -> filtered.sortedWith(name)
        CatalogSort.NameDescending -> filtered.sortedWith(compareByDescending<RazorEntity> { it.name.lowercase() }.thenBy { it.id })
        CatalogSort.RecentlyUpdated -> filtered.sortedWith(compareByDescending<RazorEntity> { sortableInstant(it.updatedAt) }.then(name))
        CatalogSort.RecentlyCreated -> filtered.sortedWith(compareByDescending<RazorEntity> { sortableInstant(it.createdAt) }.then(name))
    }
}
