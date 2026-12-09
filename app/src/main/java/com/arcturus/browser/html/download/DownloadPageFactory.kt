package com.arcturus.browser.html.download

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.database.downloads.DownloadsRepository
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
    private val downloadPageReader: DownloadPageReader,
    private val themeProvider: ThemeProvider
) : HtmlPageFactory {

    private val backgroundColor: String
        get() = themeProvider.color(R.attr.colorSurface).toCssColor()
    private val dividerColor: String
        get() = themeProvider.color(R.attr.autoCompleteBackgroundColor).toCssColor()
    private val textColor: String
        get() = themeProvider.color(R.attr.autoCompleteTitleColor).toCssColor()
    private val subtitleColor: String
        get() = themeProvider.color(R.attr.autoCompleteUrlColor).toCssColor()

    override fun buildPage(): Single<String> = manager
        .getAllDownloads()
        .map { list ->
            parse(downloadPageReader.provideHtml()) andBuild {
                title { application.getString(R.string.action_downloads) }
                style { content ->
                    content.replace("--body-bg: {COLOR}", "--body-bg: #$backgroundColor;")
                        .replace("--divider: {COLOR}", "--divider: #$dividerColor;")
                        .replace("--text-color: {COLOR}", "--text-color: #$textColor;")
                        .replace("--text-dim: {COLOR}", "--text-dim: #$subtitleColor;")
                }
                body {
                    id("page_title") { text(application.getString(R.string.action_downloads)) }
                    id("clear") { text(application.getString(R.string.downloads_clear_history)) }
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


    private fun createDownloadsPageFile(): File = generatedHtmlFile(application, FILENAME)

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
