package com.arcturus.browser.html.bookmark

import com.arcturus.browser.R
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.database.bookmark.BookmarkSortOrder
import com.arcturus.browser.favicon.FaviconModel
import com.arcturus.browser.preference.UserPreferences
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BookmarkPageFactoryTest {

    @Test
    fun buildsRootPageWithEntriesAndLocalizedChrome() {
        val context: Context = RuntimeEnvironment.getApplication()
        // cacheIcon writes into the favicon cache folder without creating it.
        File(context.cacheDir, "favicon-cache").mkdirs()

        val entries = listOf(
            Bookmark.Entry(
                url = "https://example.com",
                title = "Example",
                position = 0,
                folder = Bookmark.Folder.Root,
            )
        )
        val html = buildHtml(context, entries)

        assertThat(html).contains("Example")
        assertThat(html).contains("https://example.com")
        assertThat(html).contains(context.getString(R.string.bookmark_search_hint))
        assertThat(html).contains(context.getString(R.string.bookmarks_empty_search))
        assertThat(html).doesNotContain("{COLOR}", "\${TITLE}")
    }

    private fun buildHtml(context: Context, entries: List<Bookmark.Entry>): String {
        val application = context.applicationContext as Application
        val userPreferences = mock(UserPreferences::class.java)
        `when`(userPreferences.bookmarkFaviconsEnabled).thenReturn(false)
        `when`(userPreferences.bookmarkSortOrder).thenReturn(BookmarkSortOrder.MANUAL)

        val faviconModel = mock(FaviconModel::class.java)
        `when`(faviconModel.createDefaultBitmapForTitle(null))
            .thenReturn(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))

        val themeProvider = object : ThemeProvider {
            override fun color(attrRes: Int): Int = 0xFF102030.toInt()
        }
        val repository = object : BookmarkRepository {
            override fun findBookmarkForUrl(url: String): Maybe<Bookmark.Entry> = Maybe.empty()
            override fun isBookmark(url: String): Single<Boolean> = Single.just(false)
            override fun addBookmarkIfNotExists(entry: Bookmark.Entry): Single<Boolean> = Single.just(true)
            override fun addBookmarkList(bookmarkItems: List<Bookmark.Entry>): Completable = Completable.complete()
            override fun replaceAllBookmarks(bookmarkItems: List<Bookmark.Entry>): Completable = Completable.complete()
            override fun deleteBookmark(entry: Bookmark.Entry): Single<Boolean> = Single.just(true)
            override fun renameFolder(oldName: String, newName: String): Completable = Completable.complete()
            override fun deleteFolder(folderToDelete: String): Completable = Completable.complete()
            override fun deleteAllBookmarks(): Completable = Completable.complete()
            override fun editBookmark(oldBookmark: Bookmark.Entry, newBookmark: Bookmark.Entry): Completable =
                Completable.complete()
            override fun updateBookmarkOrder(orderedEntries: List<Bookmark.Entry>): Completable =
                Completable.complete()
            override fun getAllBookmarksSorted(sortOrder: BookmarkSortOrder): Single<List<Bookmark.Entry>> =
                Single.just(entries)
            override fun getBookmarksFromFolderSorted(
                folder: String?,
                sortOrder: BookmarkSortOrder,
            ): Single<List<Bookmark>> = Single.just(entries)
            override fun getFoldersSorted(): Single<List<Bookmark.Folder>> = Single.just(emptyList())
            override fun getFolderNames(): Single<List<String>> = Single.just(emptyList())
            override fun count(): Long = entries.size.toLong()
        }
        val templateFile = listOf(File("src/main/html/bookmarks.html"), File("app/src/main/html/bookmarks.html"))
            .first { it.isFile }
        val reader = object : BookmarkPageReader {
            override fun provideHtml(): String = templateFile.readText()
        }

        val factory = BookmarkPageFactory(
            application,
            repository,
            faviconModel,
            Schedulers.trampoline(),
            Schedulers.trampoline(),
            reader,
            themeProvider,
            userPreferences,
        )
        val fileUrl = factory.buildPage().blockingGet()
        return File(fileUrl.removePrefix(FILE)).readText()
    }
}
