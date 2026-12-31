package com.gasp

import com.gasp.data.MaterialEntity
import com.gasp.data.RazorEntity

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
        matchesMaterial && (needle.isEmpty() || listOfNotNull(item.name, item.manufacturer, item.model, item.country, labels[item.materialId]).any { it.contains(needle, ignoreCase = true) })
    }
    val name = compareBy<RazorEntity> { it.name.lowercase() }.thenBy { it.id }
    return when (sort) {
        CatalogSort.NameAscending -> filtered.sortedWith(name)
        CatalogSort.NameDescending -> filtered.sortedWith(compareByDescending<RazorEntity> { it.name.lowercase() }.thenBy { it.id })
        CatalogSort.RecentlyUpdated -> filtered.sortedWith(compareByDescending<RazorEntity> { it.updatedAt }.then(name))
        CatalogSort.RecentlyCreated -> filtered.sortedWith(compareByDescending<RazorEntity> { it.createdAt }.then(name))
    }
}
