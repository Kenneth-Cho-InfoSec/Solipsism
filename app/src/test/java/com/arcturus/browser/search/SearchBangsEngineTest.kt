package com.arcturus.browser.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchBangsEngineTest {

    @Test
    fun `resolveBang handles prefix and suffix triggers`() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Special:Search?search=kotlin+coroutines",
            SearchBangsEngine.resolveBang("!w kotlin coroutines"),
        )
        assertEquals(
            "https://github.com/search?q=arcturus",
            SearchBangsEngine.resolveBang("arcturus !GH"),
        )
    }

    @Test
    fun `resolveBang returns null for normal queries`() {
        assertNull(SearchBangsEngine.resolveBang("normal search query"))
    }

    @Test
    fun `evaluateMath handles precedence parentheses and exponents`() {
        assertEquals("44", SearchBangsEngine.evaluateMath("= (15 + 7) * 2"))
        assertEquals("1024", SearchBangsEngine.evaluateMath("= 2^10"))
        assertEquals("12.5", SearchBangsEngine.evaluateMath("= 100 / 8"))
        assertNull(SearchBangsEngine.evaluateMath("= 10 / 0"))
        assertNull(SearchBangsEngine.evaluateMath("10 + 5"))
    }
}
