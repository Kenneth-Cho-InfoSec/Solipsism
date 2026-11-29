package com.arcturus.browser.security

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class FocusModeStoreTest {

    @Test
    fun `focus session and daily limit block host accurately`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("focus-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = FocusModeStore(prefs)

        store.setHostBlockedInFocus("news.ycombinator.com", true)
        assertFalse(store.isBlockedNow("news.ycombinator.com", 1000L, "2026-11-27"))

        store.startFocusSession(25, 1000L)
        assertTrue(store.isBlockedNow("news.ycombinator.com", 2000L, "2026-11-27"))
        store.stopFocusSession()

        store.setDailyLimitMinutes("example.com", 15)
        store.recordMinutes("example.com", 15, "2026-11-27")
        assertTrue(store.isBlockedNow("example.com", 2000L, "2026-11-27"))
        assertFalse(store.isBlockedNow("example.com", 2000L, "2026-11-28"))
    }
}
