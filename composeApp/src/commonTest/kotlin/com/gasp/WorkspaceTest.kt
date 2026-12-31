package com.gasp

import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspaceTest {
    @Test
    fun defaultAndThemeSelection() {
        val initial = WorkspaceState()
        assertEquals(Theme.Graphite, initial.theme)
        Theme.entries.forEach { assertEquals(it, selectTheme(initial, it).theme) }
        assertEquals(Theme.Graphite, initial.theme)
    }
}
