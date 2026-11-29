package com.arcturus.browser.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaHubScriptsTest {

    @Test
    fun `clampPlaybackRate bounds extremes`() {
        assertEquals(0.5f, MediaHubScripts.clampPlaybackRate(0.1f), 0.001f)
        assertEquals(2.5f, MediaHubScripts.clampPlaybackRate(4.0f), 0.001f)
        assertEquals(1.5f, MediaHubScripts.clampPlaybackRate(1.5f), 0.001f)
    }

    @Test
    fun `applyTabMediaStateJs embeds mute and rate`() {
        val js = MediaHubScripts.applyTabMediaStateJs(muted = true, playbackRate = 1.75f)
        assertTrue(js.contains("muted: true"))
        assertTrue(js.contains("rate: 1.75"))
    }
}
