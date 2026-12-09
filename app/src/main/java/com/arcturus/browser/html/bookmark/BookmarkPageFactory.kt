package com.arcturus.browser.html.bookmark

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.DatabaseScheduler
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.extensions.safeUse
import com.arcturus.browser.favicon.FaviconModel
import com.arcturus.browser.favicon.toValidUri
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
import com.arcturus.browser.utils.ThemeUtils
import com.arcturus.browser.preference.UserPreferences
import android.app.Application
import android.graphics.Bitmap
import androidx.core.net.toUri
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import javax.inject.Inject

/**
 * Created by anthonycr on 9/23/18.
 */
class BookmarkPageFactory @Inject constructor(
    private val application: Application,
    private val bookmarkModel: BookmarkRepository,
    private val faviconModel: FaviconModel,
    @DatabaseScheduler private val databaseScheduler: Scheduler,
    @DiskScheduler private val diskScheduler: Scheduler,
    private val bookmarkPageReader: BookmarkPageReader,
    private val themeProvider: ThemeProvider,
    private val userPreferences: UserPreferences
) : HtmlPageFactory {

    private val title = application.getString(R.string.action_bookmarks)
    private val folderIconFile by lazy {
        File(FaviconModel.faviconCacheFolder(application), FOLDER_ICON)
    }
    private val defaultIconFile by lazy {
        File(FaviconModel.faviconCacheFolder(application), DEFAULT_ICON)
    }

    private val backgroundColor: String
        get() = themeProvider.color(R.attr.colorSurface).toCssColor()
    private val cardColor: String
        get() = themeProvider.color(R.attr.autoCompleteBackgroundColor).toCssColor()
    private val textColor: String
        get() = themeProvider.color(R.attr.autoCompleteTitleColor).toCssColor()

    override fun buildPage(): Single<String> = bookmarkModel
        .getAllBookmarksSorted(userPreferences.bookmarkSortOrder)
        .flattenAsObservable { it }
        .groupBy<Bookmark.Folder, Bookmark>(Bookmark.Entry::folder) { it }
        .flatMapSingle { bookmarksInFolder ->
            val folder = bookmarksInFolder.key
            return@flatMapSingle bookmarksInFolder
                .toList()
                .concatWith(
                    if (folder == Bookmark.Folder.Root) {
                        bookmarkModel.getFoldersSorted()
                            .map { it.filterIsInstance<Bookmark.Folder.Entry>() }
                    } else {
                        Single.just(emptyList())
                    }
                )
                .toList()
                .map { bookmarksAndFolders ->
                    Pair(folder, bookmarksAndFolders.flatten().map { it.asViewModel() })
                }
        }
        .map { (folder, viewModels) -> Pair(folder, construct(viewModels)) }
        .subscribeOn(databaseScheduler)
        .observeOn(diskScheduler)
        .doOnNext { (folder, content) ->
            FileWriter(createBookmarkPage(folder), false).use {
                it.write(content)
            }
        }
        .ignoreElements()
        .toSingle {
            cacheIcon(
                ThemeUtils.createThemedBitmap(
                    application,
                    R.drawable.ic_folder,
                    themeProvider.color(R.attr.autoCompleteTitleColor)
                ),
                folderIconFile
            )
            cacheIcon(faviconModel.createDefaultBitmapForTitle(null), defaultIconFile)

            "$FILE${createBookmarkPage(null)}"
        }

    private fun cacheIcon(icon: Bitmap, file: File) = FileOutputStream(file).safeUse {
        icon.compress(Bitmap.CompressFormat.PNG, 100, it)
        icon.recycle()
    }

    private fun construct(list: List<BookmarkViewModel>): String {
        return parse(bookmarkPageReader.provideHtml()) andBuild {
            title { title }
            style { content ->
                content.replace("--body-bg: {COLOR}", "--body-bg: #$backgroundColor;")
                    .replace("--box-bg: {COLOR}", "--box-bg: #$cardColor;")
                    .replace("--box-txt: {COLOR}", "--box-txt: #$textColor;")
            }
            body {
                id("bookmark-title") { appendText(title) }
                id("bookmark-search") {
                    attr("placeholder", application.getString(R.string.bookmark_search_hint))
                    attr("aria-label", application.getString(R.string.bookmark_search_hint))
                }
                id("bookmark-empty") { text(application.getString(R.string.bookmarks_empty_search)) }
                val repeatableElement = findId("repeated").removeElement()
                id("content") {
                    list.forEach {
                        appendChild(repeatableElement.clone {
                            tag("a") { attr("href", it.url) }
                            attr("data-search", "${it.title} ${it.url}")
                            tag("img") { attr("src", it.iconUrl) }
                            id("title") { appendText(it.title) }
                        })
                    }
                }
            }
        }
    }

    private fun Bookmark.asViewModel(): BookmarkViewModel = when (this) {
        is Bookmark.Folder -> createViewModelForFolder(this)
        is Bookmark.Entry -> createViewModelForBookmark(this)
    }

    private fun createViewModelForFolder(folder: Bookmark.Folder): BookmarkViewModel {
        val folderPage = createBookmarkPage(folder)
        val url = "$FILE$folderPage"

        return BookmarkViewModel(
            title = folder.title,
            url = url,
            iconUrl = folderIconFile.toString()
        )
    }

    private fun createViewModelForBookmark(entry: Bookmark.Entry): BookmarkViewModel {
        if (!userPreferences.bookmarkFaviconsEnabled) {
            return BookmarkViewModel(entry.title, entry.url, defaultIconFile.toString())
        }
        val bookmarkUri = entry.url.toUri().toValidUri()

        val iconUrl = if (bookmarkUri != null) {
            val faviconFile = FaviconModel.getFaviconCacheFile(application, bookmarkUri)
            if (!faviconFile.exists()) {
                val defaultFavicon = faviconModel.createDefaultBitmapForTitle(entry.title)
                faviconModel.cacheFaviconForUrl(defaultFavicon, entry.url)
                    .subscribeOn(diskScheduler)
                    .subscribe()
            }

            faviconFile
        } else {
            defaultIconFile
        }

        return BookmarkViewModel(
            title = entry.title,
            url = entry.url,
            iconUrl = iconUrl.toString()
        )
    }

    /**
     * Create the bookmark page file.
     */
    fun createBookmarkPage(folder: Bookmark.Folder?): File {
        val prefix = if (folder?.title?.isNotBlank() == true) {
            "${folder.title}-"
        } else {
            ""
        }
        return generatedHtmlFile(application, prefix + FILENAME)
    }

    companion object {

        const val FILENAME = "bookmarks.html"

        private const val FOLDER_ICON = "folder.png"
        private const val DEFAULT_ICON = "default.png"

    }
}
