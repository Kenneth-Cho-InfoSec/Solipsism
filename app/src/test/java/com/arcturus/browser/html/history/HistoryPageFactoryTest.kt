package com.arcturus.browser.html.history

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.database.HistoryEntry
import com.arcturus.browser.database.history.HistoryRepository
import android.app.Application
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

class HistoryPageFactoryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun buildsGroupedEntriesWithRemoveLinks() {
        val now = System.currentTimeMillis()
        val entries = listOf(
            HistoryEntry("https://example.com/a?x=1&y=2", "Example <b>Title</b>", now),
            HistoryEntry("https://boards.example.org/", "Boards", now - 86_400_000L)
        )

        val html = buildHtml(entries)

        assertThat(html).contains("history_clear_button")
        assertThat(html).contains("Today - ")
        assertThat(html).contains("Yesterday - ")
        assertThat(html).contains("Example")
        assertThat(html).doesNotContain("{COLOR}", "{URL}", "{TITLE}", "<b>Title</b>") // title text is escaped by jsoup, not interpreted
        val removeHref = Regex("""href="(arcturus://remove-history/[^"]+)"""").find(html)!!.groupValues[1]
        assertThat(URLDecoder.decode(removeHref.removePrefix("arcturus://remove-history/"), "UTF-8"))
            .isEqualTo("https://example.com/a?x=1&y=2")
        assertThat(URLEncoder.encode("https://example.com/a?x=1&y=2", "UTF-8")).isNotEmpty()
    }

    private fun buildHtml(entries: List<HistoryEntry>): String {
        val application = mock(Application::class.java)
        `when`(application.filesDir).thenReturn(temporaryFolder.root)
        `when`(application.getString(anyInt())).thenAnswer { invocation ->
            when (invocation.getArgument<Int>(0)) {
                R.string.action_history -> "History"
                R.string.history_intro -> "Intro text"
                R.string.history_clear_all -> "Clear All History"
                R.string.dialog_remove_from_history -> "Remove from history"
                else -> "string"
            }
        }
        `when`(application.getString(anyInt(), any<Any>())).thenAnswer { invocation ->
            val date = invocation.getArgument<Any>(1)
            when (invocation.getArgument<Int>(0)) {
                R.string.history_section_today -> "Today - $date"
                R.string.history_section_yesterday -> "Yesterday - $date"
                else -> "$date"
            }
        }

        val themeProvider = object : ThemeProvider {
            override fun color(attrRes: Int): Int = 0xFF102030.toInt()
        }
        val repository = object : HistoryRepository {
            override fun deleteHistory(): Completable = Completable.complete()
            override fun deleteHistoryEntry(url: String): Completable = Completable.complete()
            override fun visitHistoryEntry(url: String, title: String): Completable = Completable.complete()
            override fun replaceRecentHistory(sinceTimeMillis: Long, entries: List<HistoryEntry>): Completable =
                Completable.complete()
            override fun findHistoryEntriesContaining(query: String): Single<List<HistoryEntry>> =
                Single.just(entries)
            override fun lastHundredVisitedHistoryEntries(): Single<List<HistoryEntry>> = Single.just(entries)
        }
        val templateFile = listOf(File("src/main/html/history.html"), File("app/src/main/html/history.html"))
            .first { it.isFile }
        val reader = object : HistoryPageReader {
            override fun provideHtml(): String = templateFile.readText()
        }

        val factory = HistoryPageFactory(reader, application, repository, themeProvider)
        val fileUrl = factory.buildPage().blockingGet()
        return File(fileUrl.removePrefix(com.arcturus.browser.constant.FILE)).readText()
    }
}
