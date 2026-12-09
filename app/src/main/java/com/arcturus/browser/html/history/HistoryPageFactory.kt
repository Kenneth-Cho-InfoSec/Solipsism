package com.arcturus.browser.html.history

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.history.HistoryRepository
import com.arcturus.browser.html.HtmlPageFactory
import com.arcturus.browser.html.generatedHtmlFile
import com.arcturus.browser.html.jsoup.toCssColor
import com.arcturus.browser.html.jsoup.andBuild
import com.arcturus.browser.html.jsoup.body
import com.arcturus.browser.html.jsoup.clone
import com.arcturus.browser.html.jsoup.findId
import com.arcturus.browser.html.jsoup.id
import com.arcturus.browser.html.jsoup.parse
import com.arcturus.browser.html.jsoup.removeElement
import com.arcturus.browser.html.jsoup.style
import com.arcturus.browser.html.jsoup.title
import android.app.Application
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/**
 * Factory for the history page.
 */
class HistoryPageFactory @Inject constructor(
    private val historyPageReader: HistoryPageReader,
    private val application: Application,
    private val historyRepository: HistoryRepository,
    private val themeProvider: ThemeProvider
) : HtmlPageFactory {

    private val title = application.getString(R.string.action_history)

    private val backgroundColor: String
        get() = themeProvider.color(R.attr.colorSurface).toCssColor()
    private val dividerColor: String
        get() = themeProvider.color(R.attr.autoCompleteBackgroundColor).toCssColor()
    private val textColor: String
        get() = themeProvider.color(R.attr.autoCompleteTitleColor).toCssColor()
    private val subtitleColor: String
        get() = themeProvider.color(R.attr.autoCompleteUrlColor).toCssColor()

    override fun buildPage(): Single<String> = historyRepository
        .lastHundredVisitedHistoryEntries()
        .map { list ->
            parse(historyPageReader.provideHtml()) andBuild {
                title { title }
                style { content ->
                    content.replace("--body-bg: {COLOR}", "--body-bg: #$backgroundColor;")
                        .replace("--text-color: {COLOR}", "--text-color: #$textColor;")
                        .replace("--text-dim: {COLOR}", "--text-dim: #$subtitleColor;")
                        .replace("--divider: {COLOR}", "--divider: #$dividerColor;")
                        .replace("--circle: {COLOR}", "--circle: #$subtitleColor;")
                }
                body {
                    id("page_title") { text(title) }
                    id("intro") { text(application.getString(R.string.history_intro)) }
                    id("clear") { text(application.getString(R.string.history_clear_all)) }
                    val repeatedElement = findId("repeated").removeElement()
                    id("content") {
                        list.groupBy { sectionLabel(it.lastTimeVisited) }.forEach { (label, entries) ->
                            appendElement("div").addClass("section-label").text(label)
                            entries.forEach { entry ->
                                appendChild(repeatedElement.clone {
                                    id("hit") { attr("href", entry.url) }
                                    id("icon") { text(hostInitial(entry.url)) }
                                    id("title") { text(entry.title) }
                                    id("url") { text(entry.url) }
                                    id("remove") {
                                        attr("href", removeUrl(entry.url))
                                        attr(
                                            "aria-label",
                                            application.getString(R.string.dialog_remove_from_history)
                                        )
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
        .map { content ->
            val page = createHistoryPage()
            page.writeText(content)
            "$FILE$page"
        }

    private fun sectionLabel(lastTimeVisited: Long): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(lastTimeVisited).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        val formatted = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

        return when (date) {
            today -> application.getString(R.string.history_section_today, formatted)
            today.minusDays(1) -> application.getString(R.string.history_section_yesterday, formatted)
            else -> formatted
        }
    }

    private fun hostInitial(url: String): String =
        runCatching { URI(url).host?.firstOrNull()?.uppercase() }.getOrNull() ?: "•"

    private fun removeUrl(url: String): String =
        "arcturus://remove-history/" + URLEncoder.encode(url, "UTF-8")

    /**
     * Use this observable to immediately delete the history page. This will clear the cached
     * history page that was stored on file.
     *
     * @return a completable that deletes the history page when subscribed to.
     */
    fun deleteHistoryPage(): Completable = Completable.fromAction {
        createHistoryPage().delete()
    }

    private fun createHistoryPage(): File = generatedHtmlFile(application, FILENAME)

    companion object {
        const val FILENAME = "history.html"
    }

}
