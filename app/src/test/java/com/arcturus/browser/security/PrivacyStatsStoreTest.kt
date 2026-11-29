package com.arcturus.browser.security

import android.content.SharedPreferences
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class PrivacyStatsStoreTest {

    private val map = linkedMapOf<String, Long>()
    private lateinit var store: PrivacyStatsStore

    @Before
    fun setUp() {
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putLong(anyString(), anyLong())).thenAnswer { inv ->
            map[inv.getArgument(0)] = inv.getArgument(1)
            editor
        }
        `when`(prefs.getLong(anyString(), anyLong())).thenAnswer { inv ->
            map[inv.getArgument(0)] ?: inv.getArgument(1)
        }
        store = PrivacyStatsStore(prefs)
    }

    @Test
    fun `accumulates privacy counters accurately`() {
        repeat(4) { store.recordTrackerBlocked() }
        store.recordParamsStripped(2)
        store.recordThreatBlocked()
        store.recordDownloadScanned()

        val snap = store.snapshot()
        assertThat(snap.trackersBlocked).isEqualTo(4)
        assertThat(snap.paramsStripped).isEqualTo(2)
        assertThat(snap.threatsBlocked).isEqualTo(1)
        assertThat(snap.downloadsScanned).isEqualTo(1)
        assertThat(snap.hasActivity).isTrue()
    }
}
