package com.arcturus.browser.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SplitPaneGeometryTest {

    @Test
    fun `portrait split divides height and preserves right rail inset`() {
        val layout = SplitPaneGeometry.compute(
            containerWidth = 1080,
            containerHeight = 2400,
            isLandscape = false,
            splitRatio = 0.5f,
            dividerThicknessPx = 24,
            insetRight = 160,
        )
        assertEquals(920, layout.primary.width)
        assertEquals(1188, layout.primary.height)
        assertEquals(1188, layout.divider.top)
        assertEquals(24, layout.divider.height)
        assertEquals(1212, layout.secondary.top)
        assertEquals(1188, layout.secondary.height)
    }

    @Test
    fun `landscape split divides width`() {
        val layout = SplitPaneGeometry.compute(
            containerWidth = 2400,
            containerHeight = 1080,
            isLandscape = true,
            splitRatio = 0.4f,
            dividerThicknessPx = 20,
        )
        assertEquals(952, layout.primary.width)
        assertEquals(952, layout.divider.left)
        assertEquals(972, layout.secondary.left)
        assertEquals(1428, layout.secondary.width)
    }

    @Test
    fun `clampSplitRatio bounds extreme values`() {
        assertEquals(SplitPaneGeometry.MIN_RATIO, SplitPaneGeometry.clampSplitRatio(0.05f), 0.0001f)
        assertEquals(SplitPaneGeometry.MAX_RATIO, SplitPaneGeometry.clampSplitRatio(0.95f), 0.0001f)
    }
}
