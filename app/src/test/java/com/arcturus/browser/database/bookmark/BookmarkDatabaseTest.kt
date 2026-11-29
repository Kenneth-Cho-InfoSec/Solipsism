package com.arcturus.browser.database.bookmark

import com.arcturus.browser.SDK_VERSION
import com.arcturus.browser.TestApplication
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.asFolder
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    application = TestApplication::class,
    sdk = [SDK_VERSION]
)
class BookmarkDatabaseTest {

    private lateinit var database: BookmarkDatabase

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DATABASE_NAME)
        database = BookmarkDatabase(context)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `bulk import persists every unique bookmark`() {
        val bookmarks = (0 until 400).map { index ->
            Bookmark.Entry(
                url = "https://example.test/bookmark-$index",
                title = "Bookmark $index",
                position = index,
                folder = if (index % 2 == 0) Bookmark.Folder.Root
                else "Imported".asFolder()
            )
        }

        database.addBookmarkList(bookmarks).blockingAwait()

        assertThat(database.count()).isEqualTo(400)
        assertThat(database.getAllBookmarksSorted().blockingGet()).hasSize(400)
        assertThat(database.getFoldersSorted().blockingGet())
            .extracting<String> { it.title }
            .containsExactly("Imported")
    }

    @Test
    fun `bulk import does not duplicate existing URLs`() {
        val bookmark = Bookmark.Entry(
            url = "https://example.test/duplicate",
            title = "Duplicate",
            position = 0,
            folder = Bookmark.Folder.Root
        )

        database.addBookmarkList(listOf(bookmark, bookmark)).blockingAwait()

        assertThat(database.count()).isEqualTo(1)
    }

    @Test
    fun `deleting a folder deletes all bookmarks inside it without moving them to root`() {
        val rootBookmark = Bookmark.Entry(
            url = "https://example.test/root",
            title = "Root",
            position = 0,
            folder = Bookmark.Folder.Root
        )
        val folderBookmarks = (1..5).map { idx ->
            Bookmark.Entry(
                url = "https://example.test/xyz-$idx",
                title = "XYZ $idx",
                position = idx,
                folder = "xyz".asFolder()
            )
        }
        database.addBookmarkList(listOf(rootBookmark) + folderBookmarks).blockingAwait()

        database.deleteFolder("xyz").blockingAwait()

        val remaining = database.getAllBookmarksSorted().blockingGet()
        assertThat(remaining).hasSize(1)
        assertThat(remaining.first().url).isEqualTo("https://example.test/root")
        assertThat(database.getFoldersSorted().blockingGet()).isEmpty()
    }

    private companion object {
        const val DATABASE_NAME = "bookmarkManager"
    }
}
