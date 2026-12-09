package com.arcturus.browser.posttab

import org.junit.Assert.assertEquals
import org.junit.Test

class PeekTapGestureModeTest {
    @Test
    fun `default is one finger peek two finger maximize`() {
        val mode = PeekTapGestureMode.parse(null)
        assertEquals(PeekTapGestureMode.ONE_PEEK_TWO_MAXIMIZE, mode)
        assertEquals(PeekTapAction.PEEK, mode.resolve(1))
        assertEquals(PeekTapAction.MAXIMIZE, mode.resolve(2))
        assertEquals(PeekTapAction.MAXIMIZE, mode.resolve(3))
    }

    @Test
    fun `swapped mode makes two finger peek and one finger maximize`() {
        val mode = PeekTapGestureMode.ONE_MAXIMIZE_TWO_PEEK
        assertEquals(PeekTapAction.MAXIMIZE, mode.resolve(1))
        assertEquals(PeekTapAction.PEEK, mode.resolve(2))
    }

    @Test
    fun `always peek keeps both finger counts on peek`() {
        val mode = PeekTapGestureMode.ONE_PEEK_TWO_PEEK
        assertEquals(PeekTapAction.PEEK, mode.resolve(1))
        assertEquals(PeekTapAction.PEEK, mode.resolve(2))
    }

    @Test
    fun `always maximize keeps both finger counts on full tab`() {
        val mode = PeekTapGestureMode.ONE_MAXIMIZE_TWO_MAXIMIZE
        assertEquals(PeekTapAction.MAXIMIZE, mode.resolve(1))
        assertEquals(PeekTapAction.MAXIMIZE, mode.resolve(2))
    }

    @Test
    fun `two finger can fall back to normal link handling`() {
        assertEquals(PeekTapAction.PEEK, PeekTapGestureMode.ONE_PEEK_TWO_DEFAULT.resolve(1))
        assertEquals(PeekTapAction.DEFAULT, PeekTapGestureMode.ONE_PEEK_TWO_DEFAULT.resolve(2))
        assertEquals(PeekTapAction.MAXIMIZE, PeekTapGestureMode.ONE_MAXIMIZE_TWO_DEFAULT.resolve(1))
        assertEquals(PeekTapAction.DEFAULT, PeekTapGestureMode.ONE_MAXIMIZE_TWO_DEFAULT.resolve(2))
    }

    @Test
    fun `unknown ids parse back to default`() {
        assertEquals(PeekTapGestureMode.default, PeekTapGestureMode.parse("nope"))
        assertEquals(PeekTapGestureMode.default, PeekTapGestureMode.parse(""))
    }

    @Test
    fun `round trips id`() {
        for (mode in PeekTapGestureMode.entries) {
            assertEquals(mode, PeekTapGestureMode.parse(mode.id))
        }
    }
}
