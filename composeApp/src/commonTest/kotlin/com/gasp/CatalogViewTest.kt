package com.gasp

import com.gasp.data.MaterialEntity
import com.gasp.data.RazorEntity
import kotlin.test.Test
import kotlin.test.assertEquals

class CatalogViewTest {
    private val materials = listOf(MaterialEntity("steel", "Сталь"), MaterialEntity("wood", "Дерево"))
    private val entries = listOf(
        RazorEntity("1", "Янтарь", "Фирма", "steel", null, "2024-01", "2024-03", 1),
        RazorEntity("2", "альфа", null, null, null, "2024-02", "2024-01", 1),
        RazorEntity("3", "Бета", "Мастер", "wood", null, "2024-03", "2024-02", 1),
    )

    @Test fun searchAndMaterialFilterCanBeCombined() {
        assertEquals(listOf("1"), catalogView(entries, materials, " СТА ", MaterialFilter.Selected("steel"), CatalogSort.NameAscending).map { it.id })
        assertEquals(emptyList(), catalogView(entries, materials, "Сталь", MaterialFilter.Unknown, CatalogSort.NameAscending))
        assertEquals(listOf("2"), catalogView(entries, materials, "", MaterialFilter.Unknown, CatalogSort.NameAscending).map { it.id })
        assertEquals(emptyList(), catalogView(entries, materials, "—", MaterialFilter.All, CatalogSort.NameAscending))
    }

    @Test fun sortsWithoutChangingOriginal() {
        val before = entries.toList()
        assertEquals(listOf("2", "3", "1"), catalogView(entries, materials, "", MaterialFilter.All, CatalogSort.NameAscending).map { it.id })
        assertEquals(listOf("1", "3", "2"), catalogView(entries, materials, "", MaterialFilter.All, CatalogSort.NameDescending).map { it.id })
        assertEquals(listOf("1", "3", "2"), catalogView(entries, materials, "", MaterialFilter.All, CatalogSort.RecentlyUpdated).map { it.id })
        assertEquals(listOf("3", "2", "1"), catalogView(entries, materials, "", MaterialFilter.All, CatalogSort.RecentlyCreated).map { it.id })
        assertEquals(before, entries)
    }
}
