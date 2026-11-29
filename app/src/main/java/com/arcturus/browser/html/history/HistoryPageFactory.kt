package com.arcturus.browser.html.history

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.history.HistoryRepository
import com.arcturus.browser.html.HtmlPageFactory
import com.arcturus.browser.html.ListPageReader
import com.arcturus.browser.html.jsoup.andBuild
import com.arcturus.browser.html.jsoup.body
import com.arcturus.browser.html.jsoup.clone
import com.arcturus.browser.html.jsoup.findId
import com.arcturus.browser.html.jsoup.id
import com.arcturus.browser.html.jsoup.parse
import com.arcturus.browser.html.jsoup.removeElement
import com.arcturus.browser.html.jsoup.style
import com.arcturus.browser.html.jsoup.tag
import com.arcturus.browser.html.jsoup.title
import android.app.Application
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import java.io.File
import javax.inject.Inject

/**
 * Factory for the history page.
 */
class HistoryPageFactory @Inject constructor(
    private val listPageReader: ListPageReader,
    private val application: Application,
    private val historyRepository: HistoryRepository,
    private val themeProvider: ThemeProvider
) : HtmlPageFactory {

    private val title = application.getString(R.string.action_history)

    private fun Int.toColor(): String {
        val string = Integer.toHexString(this)

        return string.substring(2) + string.substring(0, 2)
    }

    private val backgroundColor: String
        get() = themeProvider.color(R.attr.colorPrimary).toColor()
    private val dividerColor: String
        get() = themeProvider.color(R.attr.autoCompleteBackgroundColor).toColor()
    private val textColor: String
        get() = themeProvider.color(R.attr.autoCompleteTitleColor).toColor()
    private val subtitleColor: String
        get() = themeProvider.color(R.attr.autoCompleteUrlColor).toColor()

    override fun buildPage(): Single<String> = historyRepository
        .lastHundredVisitedHistoryEntries()
        .map { list ->
            val html = listPageReader.provideHtml().replace(
                "<!--ACTION_BAR-->",
                """
                <div class="page_actions visible">
                    <header class="page_header"><div class="page_icon" aria-hidden="true">↺</div><h1>${title}</h1></header>
                    <button class="history_clear_button" type="button">${application.getString(R.string.history_clear_all)}</button>
                </div>
                <script>
                    (function () {
                        var button = document.querySelector('.history_clear_button');
                        if (!button) return;
                        var timer = null;
                        var longPress = false;
                        button.addEventListener('click', function (event) {
                            event.preventDefault();
                            if (longPress) {
                                longPress = false;
                                return false;
                            }
                            window.location.href = 'arcturus://clear-history';
                            return false;
                        });
                        button.addEventListener('contextmenu', function (event) {
                            event.preventDefault();
                            longPress = true;
                            window.location.href = 'arcturus://decoy-mode';
                            return false;
                        });
                        function startPress() {
                            longPress = false;
                            timer = window.setTimeout(function () {
                                longPress = true;
                                window.location.href = 'arcturus://decoy-mode';
                            }, 260);
                        }
                        function cancelPress() {
                            if (timer) window.clearTimeout(timer);
                        }
                        button.addEventListener('touchstart', startPress, { passive: false });
                        button.addEventListener('mousedown', startPress);
                        ['touchend', 'touchcancel', 'mouseup'].forEach(function (type) {
                            button.addEventListener(type, cancelPress);
                        });
                    })();
                </script>
                """.trimIndent()
            )
            parse(html) andBuild {
                title { title }
                style { content ->
                    content.replace("--body-bg: {COLOR}", "--body-bg: #$backgroundColor;")
                        .replace("--divider-color: {COLOR}", "--divider-color: #$dividerColor;")
                        .replace("--title-color: {COLOR}", "--title-color: #$textColor;")
                        .replace("--subtitle-color: {COLOR}", "--subtitle-color: #$subtitleColor;")
                }
                body {
                    val repeatedElement = findId("repeated").removeElement()
                    id("content") {
                        list.forEach {
                            appendChild(repeatedElement.clone {
                                tag("a") { attr("href", it.url) }
                                id("title") { text(it.title) }
                                id("url") { text(it.url) }
                            })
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

    /**
     * Use this observable to immediately delete the history page. This will clear the cached
     * history page that was stored on file.
     *
     * @return a completable that deletes the history page when subscribed to.
     */
    fun deleteHistoryPage(): Completable = Completable.fromAction {
        createHistoryPage().delete()
    }

    private fun createHistoryPage(): File {
        val generatedHtml = File(application.filesDir, "generated-html")
        generatedHtml.mkdirs()
        return File(generatedHtml, FILENAME)
    }

    companion object {
        const val FILENAME = "history.html"
    }

}
