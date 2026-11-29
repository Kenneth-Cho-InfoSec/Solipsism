package com.arcturus.browser.browser.proxy

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PerDomainProxyStoreTest {

    @Test
    fun `resolveForUrl matches exact wildcard and suffix rules`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("proxy-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = PerDomainProxyStore(prefs)

        store.upsert(DomainProxyRule(".onion", "127.0.0.1", 9050, "SOCKS"))
        store.upsert(DomainProxyRule("*.corp.local", "10.0.0.2", 8080, "HTTP"))

        assertEquals(9050, store.resolveForUrl("http://duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion/")?.proxyPort)
        assertEquals(8080, store.resolveForUrl("https://git.corp.local/repo")?.proxyPort)
        assertNull(store.resolveForUrl("https://example.com"))
    }
}
