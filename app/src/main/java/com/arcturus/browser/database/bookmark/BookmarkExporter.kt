package com.arcturus.browser.database.bookmark

import android.content.Context
import android.util.Log
import com.arcturus.browser.R
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.asFolder
import io.reactivex.rxjava3.core.Completable
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Imports and exports the browser's line-delimited JSON bookmark format. */
object BookmarkExporter {

    private const val TAG = "BookmarkExporter"
    private const val KEY_URL = "url"
    private const val KEY_TITLE = "title"
    private const val KEY_FOLDER = "folder"
    private const val KEY_ORDER = "order"

    /** Retrieves the default bookmarks bundled in the application assets. */
    @JvmStatic
    fun importBookmarksFromAssets(context: Context): List<Bookmark.Entry> = buildList {
        try {
            context.resources.openRawResource(R.raw.default_bookmarks).bufferedReader().use { reader ->
                reader.forEachLine { line ->
                    try {
                        add(parseBookmarkLine(line))
                    } catch (exception: JSONException) {
                        Log.e(TAG, "Can't parse line $line", exception)
                    }
                }
            }
        } catch (exception: IOException) {
            Log.e(TAG, "Error reading the bookmarks file", exception)
        }
    }

    /** Exports bookmarks to an output stream, retaining the previous close-on-completion behaviour. */
    @JvmStatic
    fun exportBookmarksToOutputStream(
        bookmarkList: List<Bookmark.Entry>,
        outputStream: OutputStream
    ): Completable = Completable.fromAction {
        outputStream.bufferedWriter().use { writer ->
            bookmarkList.forEach { item ->
                writer.write(item.toJson().toString())
                writer.newLine()
            }
        }
    }

    /** Imports the line-delimited JSON format produced by this class. */
    @JvmStatic
    @Throws(Exception::class)
    fun importBookmarksFromFileStream(inputStream: InputStream): List<Bookmark.Entry> =
        inputStream.bufferedReader().use { reader ->
            buildList {
                reader.forEachLine { line ->
                    add(parseBookmarkLine(line))
                }
            }
        }

    private fun parseBookmarkLine(line: String): Bookmark.Entry {
        val json = JSONObject(line)
        return Bookmark.Entry(
            json.getString(KEY_URL),
            json.getString(KEY_TITLE),
            json.getInt(KEY_ORDER),
            json.getString(KEY_FOLDER).asFolder()
        )
    }

    private fun Bookmark.Entry.toJson(): JSONObject = JSONObject().apply {
        put(KEY_TITLE, title)
        put(KEY_URL, url)
        put(KEY_FOLDER, folder.title)
        put(KEY_ORDER, position)
    }
}
