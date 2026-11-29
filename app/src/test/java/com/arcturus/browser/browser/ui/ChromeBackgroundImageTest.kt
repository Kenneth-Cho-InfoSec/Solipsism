package com.arcturus.browser.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChromeBackgroundImageTest {

    @Test
    fun `computeSampleSize returns power of two within maxDim`() {
        assertEquals(1, ChromeBackgroundImageStore.computeSampleSize(800, 600, 1080))
        assertEquals(2, ChromeBackgroundImageStore.computeSampleSize(4000, 3000, 1080))
    }

    @Test
    fun `computeCenterCropTransform centers tall vertical rail`() {
        val t = computeCenterCropTransform(srcWidth = 1000, srcHeight = 1000, dstWidth = 200, dstHeight = 2000)
        assertEquals(2.0f, t.scale, 0.001f)
        assertEquals(-900.0f, t.dx, 0.01f)
        assertEquals(0.0f, t.dy, 0.01f)
    }

    @Test
    fun `computeCenterCropTransform centers wide horizontal rail`() {
        val t = computeCenterCropTransform(srcWidth = 1000, srcHeight = 1000, dstWidth = 1000, dstHeight = 200)
        assertEquals(1.0f, t.scale, 0.001f)
        assertEquals(0.0f, t.dx, 0.01f)
        assertEquals(-400.0f, t.dy, 0.01f)
    }
}
