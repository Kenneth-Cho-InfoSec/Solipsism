package com.arcturus.browser.browser.console

import org.assertj.core.api.Assertions.assertThat
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NetworkLogHarTest {

    @Before
    fun setUp() {
        NetworkLog.clear()
        NetworkLog.throttleMode = NetworkThrottleMode.NONE
    }

    @After
    fun tearDown() {
        NetworkLog.clear()
        NetworkLog.throttleMode = NetworkThrottleMode.NONE
    }

    @Test
    fun `exports recorded and blocked requests as valid HAR 1_2 json`() {
        NetworkLog.record(
            url = "https://example.com/api/data.json",
            status = 200,
            sizeBytes = 512,
            durationMs = 45,
            method = "GET",
            mimeType = "application/json",
            blocked = false,
            requestHeaders = mapOf("Accept" to "application/json"),
        )
        NetworkLog.record(
            url = "https://tracker.invalid/pixel.js",
            status = 0,
            sizeBytes = 0,
            durationMs = 2,
            method = "GET",
            mimeType = "text/plain",
            blocked = true,
        )

        val har = JSONObject(NetworkLog.exportHarJson())
        val log = har.getJSONObject("log")
        assertThat(log.getString("version")).isEqualTo("1.2")
        val entries = log.getJSONArray("entries")
        assertThat(entries.length()).isEqualTo(2)
        assertThat(entries.getJSONObject(0).getJSONObject("response").getInt("status")).isEqualTo(200)
        assertThat(entries.getJSONObject(1).getJSONObject("response").getString("statusText"))
            .isEqualTo("Blocked")
    }
}
