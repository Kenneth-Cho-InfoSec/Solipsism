package com.arcturus.browser.security

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class PrivacyUrlGuardTest {

    @Test
    fun `strips campaign tracking parameters while keeping functional query params`() {
        val result = PrivacyUrlGuard.stripTrackingParams(
            "https://example.com/item?id=42&utm_source=news&fbclid=123&gclid=abc#section"
        )
        assertThat(result.strippedCount).isEqualTo(3)
        assertThat(result.url).isEqualTo("https://example.com/item?id=42#section")

        val youtubeClean = PrivacyUrlGuard.stripTrackingParams(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracktoken"
        )
        assertThat(youtubeClean.strippedCount).isEqualTo(1)
        assertThat(youtubeClean.url).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    }

    @Test
    fun `detects homograph malware host and cleartext executable downloads`() {
        val homograph = PrivacyUrlGuard.inspectNavigation("https://xn--pple-43d.com/login")
        assertThat(homograph).isInstanceOf(NavigationThreat.Homograph::class.java)

        val malware = PrivacyUrlGuard.inspectNavigation(
            "https://evil.example/payload",
            isMalwareHost = { it == "evil.example" },
        )
        assertThat(malware).isInstanceOf(NavigationThreat.MalwareHost::class.java)

        val cleartextApk = PrivacyUrlGuard.inspectNavigation("http://downloads.example/app.apk")
        assertThat(cleartextApk).isInstanceOf(NavigationThreat.CleartextExecutable::class.java)

        assertThat(PrivacyUrlGuard.inspectNavigation("https://downloads.example/app.apk")).isNull()
    }
}
