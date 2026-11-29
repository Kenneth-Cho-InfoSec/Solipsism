package com.arcturus.browser.posttab

import android.content.Context
import com.arcturus.browser.SDK_VERSION
import com.arcturus.browser.TestApplication
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.device.ScreenSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [SDK_VERSION])
class PostTabTests {

    @Test
    fun `cremona peek gesture classifies dismiss, promote, and split-pane`() {
        assertThat(CremonaPostTabEngine.classifyPeekGesture(200.0, 10.0, 150.0, 1000.0))
            .isEqualTo(PeekGestureVerdict.SNAP_SPLIT_SIDE)
        assertThat(CremonaPostTabEngine.classifyPeekGesture(0.0, 350.0, 200.0, 1000.0))
            .isEqualTo(PeekGestureVerdict.DISMISS_DOWN)
        assertThat(CremonaPostTabEngine.classifyPeekGesture(0.0, -180.0, 150.0, 1000.0))
            .isEqualTo(PeekGestureVerdict.PROMOTE_UP)
        assertThat(CremonaPostTabEngine.classifyPeekGesture(5.0, 10.0, 300.0, 1000.0))
            .isEqualTo(PeekGestureVerdict.STAY)
    }

    @Test
    fun `cremona link policy excludes auth and downloads from peek`() {
        assertThat(
            CremonaPostTabEngine.classifyLinkAction(
                "google.com",
                "example.com",
                "https://example.com/article",
                peekExternalOnly = true,
            ),
        ).isEqualTo(PeekLinkDecision.OPEN_PEEK)

        assertThat(
            CremonaPostTabEngine.classifyLinkAction(
                "google.com",
                "accounts.google.com",
                "https://accounts.google.com/signin",
                peekExternalOnly = true,
            ),
        ).isEqualTo(PeekLinkDecision.FORCE_FULL_TAB)

        assertThat(
            CremonaPostTabEngine.classifyLinkAction(
                "example.com",
                "example.com",
                "https://example.com/page2",
                peekExternalOnly = true,
            ),
        ).isEqualTo(PeekLinkDecision.NORMAL_NAV)
    }

    @Test
    fun `cremona trail graph handles cycles and branch collection`() {
        val nodes = listOf(
            Triple(1, -1, false),
            Triple(2, 1, false),
            Triple(3, 2, false),
            Triple(4, -1, false),
        )
        val layout = CremonaPostTabEngine.layoutTrailGraph(nodes)
        assertThat(layout.map { it.tabId }).containsExactly(1, 2, 3, 4)
        assertThat(layout.map { it.depth }).containsExactly(0, 1, 2, 0)
        assertThat(CremonaPostTabEngine.collectTrailBranch(nodes, 1)).containsExactly(1, 2, 3)

        // Cycle safety
        val cyclic = listOf(Triple(10, 11, false), Triple(11, 10, false))
        assertThat(CremonaPostTabEngine.layoutTrailGraph(cyclic)).hasSize(2)
    }

    @Test
    fun `cremona watchpin diff detects price change and unchanged text`() {
        val first = CremonaPostTabEngine.evaluateWatchpinDiff("", "0", "$199.99")
        assertThat(first.changed).isTrue()

        val same = CremonaPostTabEngine.evaluateWatchpinDiff("$199.99", first.hash, "  $199.99\n")
        assertThat(same.changed).isFalse()

        val drop = CremonaPostTabEngine.evaluateWatchpinDiff("$199.99", first.hash, "$149.99")
        assertThat(drop.changed).isTrue()
        assertThat(drop.summary).contains("-25.0%")
    }

    @Test
    fun `cremona crystallize deduplicates repeated urls`() {
        val md = CremonaPostTabEngine.crystallizeTrail(
            "GPU Research",
            listOf(
                Triple("Page A", "https://a.test", "Excerpt A"),
                Triple("Page A dup", "https://a.test", "Excerpt A"),
                Triple("Page B", "https://b.test", "Excerpt B"),
            ),
        )
        assertThat(md).contains("# GPU Research")
        assertThat(md).contains("- Sources: 2")
        assertThat(md).contains("https://b.test")
    }

    @Test
    fun `master postTabModeEnabled false turns off all 4 pillars`() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("post_tab_prefs_test", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val userPrefs = UserPreferences(prefs, ScreenSize(app))

        assertThat(userPrefs.isPeekActive).isTrue()
        assertThat(userPrefs.isTrailsActive).isTrue()
        assertThat(userPrefs.isWatchpinsActive).isTrue()
        assertThat(userPrefs.isCrystallizeActive).isTrue()

        userPrefs.postTabModeEnabled = false

        assertThat(userPrefs.isPeekActive).isFalse()
        assertThat(userPrefs.isTrailsActive).isFalse()
        assertThat(userPrefs.isWatchpinsActive).isFalse()
        assertThat(userPrefs.isCrystallizeActive).isFalse()
    }
}
