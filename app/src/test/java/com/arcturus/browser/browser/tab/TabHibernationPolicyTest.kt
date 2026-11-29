package com.arcturus.browser.browser.tab

import org.junit.Assert.assertEquals
import org.junit.Test

class TabHibernationPolicyTest {

    @Test
    fun `never hibernates foreground tab and respects idle threshold`() {
        val now = 1_000_000L
        val tabs = listOf(
            TabIdleSnapshot(1, now - 5_000L),
            TabIdleSnapshot(2, now - 120_000L),
            TabIdleSnapshot(3, now - 10_000L),
        )
        val result = TabHibernationPolicy.selectTabsToHibernate(
            tabs = tabs,
            foregroundTabId = 1,
            nowMs = now,
            minIdleMs = 60_000L,
        )
        assertEquals(listOf(2), result)
    }
}
