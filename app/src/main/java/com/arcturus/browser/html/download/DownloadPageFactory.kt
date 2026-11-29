package com.arcturus.browser.html.download

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.database.downloads.DownloadsRepository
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
import com.arcturus.browser.preference.UserPreferences
import android.app.Application
import io.reactivex.rxjava3.core.Single
import java.io.File
import javax.inject.Inject

/**
 * The factory for the downloads page.
 */
class DownloadPageFactory @Inject constructor(
    private val application: Application,
    private val userPreferences: UserPreferences,
    private val manager: DownloadsRepository,
    private val listPageReader: ListPageReader,
    private val themeProvider: ThemeProvider
) : HtmlPageFactory {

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

    override fun buildPage(): Single<String> = manager
        .getAllDownloads()
        .map { list ->
            val html = listPageReader.provideHtml().replace(
                "<!--ACTION_BAR-->",
                """
                <div class="page_actions visible">
                    <header class="page_header"><div class="page_icon" aria-hidden="true">⇩</div><h1>${application.getString(R.string.action_downloads)}</h1></header>
                    <button class="history_clear_button" type="button">${application.getString(R.string.downloads_clear_history)}</button>
                </div>
                <script>
                    (function () {
                        var button = document.querySelector('.history_clear_button');
                        if (!button) return;
                        var timer = null;
                        var longPress = false;
                        button.addEventListener('click', function (event) {
                            event.preventDefault();
                            if (longPress) { longPress = false; return false; }
                            window.location.href = 'arcturus://clear-download-history';
                            return false;
                        });
                        button.addEventListener('contextmenu', function (event) {
                            event.preventDefault();
                            longPress = true;
                            window.location.href = 'arcturus://download-decoy-mode';
                            return false;
                        });
                        button.addEventListener('touchstart', function () {
                            longPress = false;
                            timer = window.setTimeout(function () {
                                longPress = true;
                                window.location.href = 'arcturus://download-decoy-mode';
                            }, 260);
                        }, { passive: false });
                        button.addEventListener('touchend', function () { if (timer) window.clearTimeout(timer); });
                        button.addEventListener('touchcancel', function () { if (timer) window.clearTimeout(timer); });
                    }());
                </script>
                """.trimIndent()
            )
            parse(html) andBuild {
                title { application.getString(R.string.action_downloads) }
                style { content ->
                    content.replace("--body-bg: {COLOR}", "--body-bg: #$backgroundColor;")
                        .replace("--divider-color: {COLOR}", "--divider-color: #$dividerColor;")
                        .replace("--title-color: {COLOR}", "--title-color: #$textColor;")
                        .replace("--subtitle-color: {COLOR}", "--subtitle-color: #$subtitleColor;")
                }
                body {
                    val repeatableElement = findId("repeated").removeElement()
                    id("content") {
                        list.forEach {
                            appendChild(repeatableElement.clone {
                                tag("a") { attr("href", if (it.isDecoy) "#" else createFileUrl(it.title)) }
                                id("title") { text(createFileTitle(it)) }
                                id("url") { text(it.url) }
                            })
                        }
                    }
                }
            }
        }
        .map { content ->
            val page = createDownloadsPageFile()
            page.writeText(content)
            "$FILE$page"
        }


    private fun createDownloadsPageFile(): File {
        val generatedHtml = File(application.filesDir, "generated-html")
        generatedHtml.mkdirs()
        return File(generatedHtml, FILENAME)
    }

    private fun createFileUrl(fileName: String): String =
        "$FILE${userPreferences.downloadDirectory}/$fileName"

    private fun createFileTitle(downloadItem: DownloadEntry): String {
        val contentSize = if (downloadItem.contentSize.isNotBlank()) {
            "[${downloadItem.contentSize}]"
        } else {
            ""
        }

        return "${downloadItem.title} $contentSize"
    }

    companion object {

        const val FILENAME = "downloads.html"

    }

}
