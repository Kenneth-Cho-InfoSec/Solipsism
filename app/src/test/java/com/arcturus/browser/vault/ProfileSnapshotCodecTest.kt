package com.arcturus.browser.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.GeneralSecurityException

@RunWith(RobolectricTestRunner::class)
class ProfileSnapshotCodecTest {

    private fun sampleSnapshot() = ProfileSnapshot(
        exportedAtEpochMs = 1_764_000_000_000L,
        bookmarks = listOf(
            BookmarkSnapshot("https://example.com", "Example", "Work"),
            BookmarkSnapshot("https://iana.org", "IANA", ""),
        ),
        spacesJson = """[{"id":"default","name":"Default"}]""",
        siteShieldsJson = """{"https://example.com":{"blockJs":true}}""",
        customFilters = listOf("||ads.example.com^"),
        userScripts = listOf(UserScriptSnapshot("// ==UserScript==\n// @name Test\n// ==/UserScript==", true)),
        audioPreset = "BASS_BOOST",
        audioEffectsEnabled = true,
        audioCustomEqEnabled = false,
        audioEqBands = listOf(7, 5, 1, 0, 0),
        themePresetJson = """{"name":"Glass Studio"}""",
    )

    @Test
    fun `encrypt and decrypt round trips snapshot`() {
        val original = sampleSnapshot()
        val encrypted = ProfileSnapshotCodec.encrypt(original, "correct-horse-battery".toCharArray())
        val restored = ProfileSnapshotCodec.decrypt(encrypted, "correct-horse-battery".toCharArray())
        assertEquals(original, restored)
    }

    @Test
    fun `wrong passphrase fails authentication`() {
        val encrypted = ProfileSnapshotCodec.encrypt(sampleSnapshot(), "secret123".toCharArray())
        assertThrows(GeneralSecurityException::class.java) {
            ProfileSnapshotCodec.decrypt(encrypted, "wrong-pass".toCharArray())
        }
    }

    @Test
    fun `tampered ciphertext fails authentication`() {
        val encrypted = ProfileSnapshotCodec.encrypt(sampleSnapshot(), "secret123".toCharArray())
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 10] = (tampered[tampered.size - 10].toInt() xor 0x01).toByte()
        assertThrows(Exception::class.java) {
            ProfileSnapshotCodec.decrypt(tampered, "secret123".toCharArray())
        }
    }

    @Test
    fun `short passphrase is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            ProfileSnapshotCodec.encrypt(sampleSnapshot(), "123".toCharArray())
        }
    }
}
