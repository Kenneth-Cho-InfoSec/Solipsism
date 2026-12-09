package com.arcturus.browser.utils

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NavigationSecurityTest {

    @Test
    fun `trustedInternalRoots are the generated-html and homepage dirs`() {
        val context = RuntimeEnvironment.getApplication()

        assertThat(NavigationSecurity.trustedInternalRoots(context)).containsExactly(
            File(context.filesDir, "generated-html"),
            File(context.filesDir, "homepage"),
        )
    }

    @Test
    fun `hostLabel returns host or falls back to the raw url`() {
        assertThat(NavigationSecurity.hostLabel("https://example.com/a?b=1")).isEqualTo("example.com")
        assertThat(NavigationSecurity.hostLabel("about:blank")).isEqualTo("about:blank")
        assertThat(NavigationSecurity.hostLabel("")).isEqualTo("")
    }

    @Test
    fun `isSafeHttpDestination requires a real http host and no control chars`() {
        assertThat(NavigationSecurity.isSafeHttpDestination("https://example.com/")).isTrue()
        assertThat(NavigationSecurity.isSafeHttpDestination("http://127.0.0.1:9603/")).isTrue()
        assertThat(NavigationSecurity.isSafeHttpDestination("https://")).isFalse()
        assertThat(NavigationSecurity.isSafeHttpDestination("https://exa\u0000mple.com/")).isFalse()
        assertThat(NavigationSecurity.isSafeHttpDestination("javascript:alert(1)")).isFalse()
        assertThat(NavigationSecurity.isSafeHttpDestination("")).isFalse()
        assertThat(NavigationSecurity.isSafeHttpDestination("file:///etc/hosts")).isFalse()
    }
}
