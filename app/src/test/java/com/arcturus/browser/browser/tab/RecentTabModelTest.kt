package com.arcturus.browser.browser.tab

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecentTabModelTest {

    @Test
    fun `recordClosedTab keeps LIFO order and caps at 25`() {
        val model = RecentTabModel()
        repeat(30) { i ->
            model.recordClosedTab("Tab $i", "https://example.com/$i", Bundle())
        }
        val history = model.history()
        assertEquals(25, history.size)
        assertEquals("Tab 29", history.first().title)

        val popped = model.popEntry(history[1].id)
        assertNotNull(popped)
        assertEquals(24, model.history().size)

        model.clear()
        assertTrue(model.history().isEmpty())
    }
}
