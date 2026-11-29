package com.arcturus.browser.screenshot

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotRedactorTest {

    @Test
    fun `pixelateRegion averages pixels inside target rectangle`() {
        val pixels = IntArray(16)
        pixels[0] = 0xFFFF0000.toInt()
        pixels[1] = 0xFF0000FF.toInt()
        pixels[4] = 0xFFFF0000.toInt()
        pixels[5] = 0xFF0000FF.toInt()
        ScreenshotRedactor.pixelateRegion(pixels, 4, 4, 0, 0, 2, 2, blockSize = 2)
        assertEquals(pixels[0], pixels[1])
        assertEquals(pixels[0], pixels[4])
        assertEquals(pixels[0], pixels[5])
        assertEquals(0, pixels[15])
    }
}
