package com.arcturus.browser.html.download

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.database.downloads.DownloadsRepository
import com.arcturus.browser.preference.UserPreferences
import android.app.Application
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Single
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

class DownloadPageFactoryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun buildsEntriesWithDecoyAndFileLinks() {
        val entries = listOf(
            DownloadEntry(url = "https://x.test/f.pdf", title = "f.pdf", contentSize = "1 MB"),
            DownloadEntry(url = "arcturus://decoy-download/0", title = "decoy.bin", contentSize = "", isDecoy = true)
        )

        val html = buildHtml(entries)

        assertThat(html).contains("Downloads")
        assertThat(html).contains("f.pdf [1 MB]")
        assertThat(html).contains("/tmp/downloads/f.pdf")
        assertThat(html).contains("decoy.bin")
        assertThat(html).contains("href=\"#\"")
        assertThat(html).doesNotContain("{COLOR}", "<!--ACTION_BAR-->", "\${TITLE}")
    }

    private fun buildHtml(entries: List<DownloadEntry>): String {
        val application = mock(Application::class.java)
        `when`(application.filesDir).thenReturn(temporaryFolder.root)
        `when`(application.getString(anyInt())).thenAnswer { invocation ->
            when (invocation.getArgument<Int>(0)) {
                R.string.action_downloads -> "Downloads"
                R.string.downloads_clear_history -> "Clear download history"
                else -> "string"
            }
        }

        val userPreferences = mock(UserPreferences::class.java)
        `when`(userPreferences.downloadDirectory).thenReturn("/tmp/downloads")

        val themeProvider = object : ThemeProvider {
            override fun color(attrRes: Int): Int = 0xFF102030.toInt()
        }
        val repository = object : DownloadsRepository {
            override fun isDownload(url: String): Single<Boolean> = Single.just(false)
            override fun findDownloadForUrl(url: String): Maybe<DownloadEntry> = Maybe.empty()
            override fun addDownloadIfNotExists(entry: DownloadEntry): Single<Boolean> = Single.just(true)
            override fun addDownloadsList(downloadEntries: List<DownloadEntry>): Completable = Completable.complete()
            override fun replaceWithDecoyDownloads(downloadEntries: List<DownloadEntry>): Completable =
                Completable.complete()
            override fun deleteDownload(url: String): Single<Boolean> = Single.just(true)
            override fun deleteAllDownloads(): Completable = Completable.complete()
            override fun getAllDownloads(): Single<List<DownloadEntry>> = Single.just(entries)
            override fun count(): Long = entries.size.toLong()
        }
        val templateFile = listOf(File("src/main/html/downloads.html"), File("app/src/main/html/downloads.html"))
            .first { it.isFile }
        val reader = object : DownloadPageReader {
            override fun provideHtml(): String = templateFile.readText()
        }

        val factory = DownloadPageFactory(application, userPreferences, repository, reader, themeProvider)
        val fileUrl = factory.buildPage().blockingGet()
        return File(fileUrl.removePrefix(FILE)).readText()
    }
}
