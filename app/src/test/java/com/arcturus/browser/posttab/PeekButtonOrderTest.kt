package com.arcturus.browser.posttab

import org.junit.Assert.assertEquals
import org.junit.Test

class PeekButtonOrderTest {
    @Test
    fun `default order is minimize maximize close`() {
        assertEquals(
            listOf(PeekAction.MINIMIZE, PeekAction.MAXIMIZE, PeekAction.CLOSE),
            PeekButtonOrder.parse(null),
        )
    }

    @Test
    fun `custom order round trips through preferences`() {
        val custom = listOf(PeekAction.CLOSE, PeekAction.MINIMIZE, PeekAction.MAXIMIZE)
        val encoded = PeekButtonOrder.encode(custom)

        assertEquals("close,minimize,maximize", encoded)
        assertEquals(custom, PeekButtonOrder.parse(encoded))
    }

    @Test
    fun `missing actions fall back to the default order`() {
        assertEquals(
            listOf(PeekAction.MAXIMIZE, PeekAction.MINIMIZE, PeekAction.CLOSE),
            PeekButtonOrder.parse("maximize"),
        )
    }
}
