package com.arcturus.browser.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpsOnlyAndCertPinTest {

    @Test
    fun `upgradeToHttps upgrades public http and skips localhost`() {
        assertEquals(
            "https://example.com/path?a=1",
            PrivacyUrlGuard.upgradeToHttps("http://example.com/path?a=1"),
        )
        assertNull(PrivacyUrlGuard.upgradeToHttps("https://example.com"))
        assertNull(PrivacyUrlGuard.upgradeToHttps("http://localhost:8080/test"))
        assertNull(PrivacyUrlGuard.upgradeToHttps("http://127.0.0.1/admin"))
        assertNull(PrivacyUrlGuard.upgradeToHttps("http://printer.local/"))
    }

    @Test
    fun `formatCertificateFingerprint formats colon-separated uppercase hex`() {
        val fp = PrivacyUrlGuard.formatCertificateFingerprint("arcturus-cert".toByteArray())
        assertEquals(32 * 2 + 31, fp.length)
        assertEquals(fp.uppercase(), fp)
    }
}
