package com.arcturus.browser.browser.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPaletteEngineTest {

    private val items = listOf(
        PaletteItem("act_reader", "Reader Mode", "Clean article view", PaletteCategory.ACTION),
        PaletteItem("act_split", "Toggle Split-Pane", "Dual-tab browsing", PaletteCategory.ACTION),
        PaletteItem("tab_1", "Example Domain", "https://example.com", PaletteCategory.TAB, "1"),
        PaletteItem("space_work", "Work", "Switch Tab Space", PaletteCategory.SPACE, "work"),
        PaletteItem("set_us", "UserScript Studio", "Manage userscripts", PaletteCategory.SETTINGS),
    )

    @Test
    fun `strips leading greater-than and ranks prefix matches highest`() {
        val results = CommandPaletteEngine.filterAndRank("> read", items)
        assertEquals("act_reader", results.first().id)
    }

    @Test
    fun `supports category filter prefix`() {
        val results = CommandPaletteEngine.filterAndRank("@tabs example", items)
        assertEquals(1, results.size)
        assertEquals("tab_1", results.first().id)
    }

    @Test
    fun `supports fuzzy subsequence matching`() {
        val results = CommandPaletteEngine.filterAndRank("uss", items)
        assertTrue(results.any { it.id == "set_us" })
    }
}
