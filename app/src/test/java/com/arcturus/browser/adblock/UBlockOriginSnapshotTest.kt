package com.arcturus.browser.adblock

import android.app.Application
import com.arcturus.browser.adblock.snapshot.AdblockSnapshotManager
import com.arcturus.browser.log.NoOpLogger
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.arcturus.browser.SDK_VERSION
import com.arcturus.browser.TestApplication

/**
 * Snapshot-backed loading of [UBlockOriginAdBlocker]: uses the downloaded
 * snapshot when present and picks up replacements without a restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [SDK_VERSION])
class UBlockOriginSnapshotTest {

    @get:Rule val temporaryFolder = TemporaryFolder()

    private val manager: AdblockSnapshotManager = mock(AdblockSnapshotManager::class.java)
    private lateinit var blocker: UBlockOriginAdBlocker

    @Before
    fun setUp() {
        `when`(manager.snapshotUboFile()).thenReturn(null)
        blocker = UBlockOriginAdBlocker(
            application = RuntimeEnvironment.getApplication(),
            snapshotManager = manager,
            logger = NoOpLogger()
        )
    }

    @Test
    fun `no snapshot blocks nothing unlisted instead of crashing`() {
        // With no downloaded snapshot the blocker may load the bundled asset
        // (packaged for unit tests via includeAndroidResources) or fall back to
        // empty; either way an unlisted domain must never be blocked, and
        // loading must fail open, never crash.
        assertThat(blocker.isAd("https://definitely-not-in-any-filter-list.invalid/ads.js")).isFalse()
        assertThat(blocker.isAd("https://example.com/ads.js")).isFalse()
    }

    @Test
    fun `picks up replaced snapshot file`() {
        val first = temporaryFolder.newFile("ubo1.txt")
        first.writeText("||first-example-blocked.com^\n")
        first.setLastModified(1000L)
        `when`(manager.snapshotUboFile()).thenReturn(first)

        assertThat(blocker.isAd("https://first-example-blocked.com/x.js")).isTrue()
        assertThat(blocker.isAd("https://second-example-blocked.com/x.js")).isFalse()

        val second = temporaryFolder.newFile("ubo2.txt")
        second.writeText("||second-example-blocked.com^\n")
        second.setLastModified(2000L)
        `when`(manager.snapshotUboFile()).thenReturn(second)

        assertThat(blocker.isAd("https://first-example-blocked.com/x.js")).isFalse()
        assertThat(blocker.isAd("https://second-example-blocked.com/x.js")).isTrue()
    }
}
