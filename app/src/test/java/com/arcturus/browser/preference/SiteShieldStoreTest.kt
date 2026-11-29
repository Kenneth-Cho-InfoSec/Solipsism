package com.arcturus.browser.preference

import android.content.SharedPreferences
import com.arcturus.browser.browser.engine.BrowserCore
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SiteShieldStoreTest {

    private val map = linkedMapOf<String, String?>()
    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private lateinit var store: SiteShieldStore

    @Before
    fun setUp() {
        prefs = mock(SharedPreferences::class.java)
        editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
            .thenAnswer { inv ->
                map[inv.getArgument(0)] = inv.getArgument(1)
                editor
            }
        `when`(prefs.getString(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String::class.java)))
            .thenAnswer { inv -> map[inv.getArgument(0)] ?: inv.getArgument(1) }
        store = SiteShieldStore(prefs)
    }

    @Test
    fun `stores and resolves per origin engine and shield overrides`() {
        assertThat(store.engineFor("https://example.com/page", BrowserCore.WEBVIEW))
            .isEqualTo(BrowserCore.WEBVIEW)

        store.setEngineOverride("https://example.com/a", BrowserCore.ANTARES)
        store.setBlockJavaScript("https://example.com/b", true)
        store.setBlockThirdPartyCookies("https://example.com/c", false)

        assertThat(store.engineFor("https://example.com/other", BrowserCore.WEBVIEW))
            .isEqualTo(BrowserCore.ANTARES)
        val profile = store.profileFor("https://example.com/")
        assertThat(profile.blockJavaScript).isTrue()
        assertThat(profile.blockThirdPartyCookies).isFalse()

        store.clearOrigin("https://example.com/")
        assertThat(store.profileFor("https://example.com/").isEmpty).isTrue()
        assertThat(store.engineFor("https://example.com/", BrowserCore.WEBVIEW))
            .isEqualTo(BrowserCore.WEBVIEW)
    }
}
