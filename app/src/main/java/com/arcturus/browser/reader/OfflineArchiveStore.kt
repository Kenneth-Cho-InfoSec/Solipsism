package com.arcturus.browser.reader

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class OfflineArticle(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val savedAt: Long,
    val fileName: String,
)

/**
 * Persists sanitized HTML reading snapshots under private app storage (`offline-archives/`).
 */
@Singleton
class OfflineArchiveStore @Inject constructor(
    private val application: Application,
) {
    private val lock = Any()

    private fun archiveDir(): File =
        File(application.filesDir, ARCHIVE_DIR).apply { if (!exists()) mkdirs() }

    private fun indexFile(): File = File(archiveDir(), INDEX_FILE)

    fun save(title: String, sourceUrl: String, html: String): OfflineArticle = synchronized(lock) {
        val dir = archiveDir()
        val id = UUID.randomUUID().toString()
        val fileName = "$id.html"
        File(dir, fileName).writeText(html, Charsets.UTF_8)
        val entry = OfflineArticle(
            id = id,
            title = title.ifBlank { sourceUrl },
            sourceUrl = sourceUrl,
            savedAt = System.currentTimeMillis(),
            fileName = fileName,
        )
        val updated = listOf(entry) + readIndex().filterNot { it.sourceUrl == sourceUrl && deleteFileOnly(it.fileName) }
        writeIndex(updated.take(MAX_ARCHIVES))
        entry
    }

    fun list(): List<OfflineArticle> = synchronized(lock) {
        val dir = archiveDir()
        readIndex().filter { File(dir, it.fileName).isFile }
    }

    fun readHtml(id: String): String? = synchronized(lock) {
        val entry = readIndex().find { it.id == id } ?: return null
        val file = File(archiveDir(), entry.fileName)
        if (file.isFile) file.readText(Charsets.UTF_8) else null
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val current = readIndex()
        val target = current.find { it.id == id } ?: return false
        deleteFileOnly(target.fileName)
        writeIndex(current.filterNot { it.id == id })
        true
    }

    private fun deleteFileOnly(fileName: String): Boolean {
        File(archiveDir(), fileName).delete()
        return true
    }

    private fun readIndex(): List<OfflineArticle> {
        val file = indexFile()
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id")
                val fileName = obj.optString("fileName")
                if (id.isBlank() || fileName.isBlank()) return@mapNotNull null
                OfflineArticle(
                    id = id,
                    title = obj.optString("title"),
                    sourceUrl = obj.optString("sourceUrl"),
                    savedAt = obj.optLong("savedAt"),
                    fileName = fileName,
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun writeIndex(items: List<OfflineArticle>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("sourceUrl", item.sourceUrl)
                    .put("savedAt", item.savedAt)
                    .put("fileName", item.fileName),
            )
        }
        indexFile().writeText(arr.toString(), Charsets.UTF_8)
    }

    private companion object {
        const val ARCHIVE_DIR = "offline-archives"
        const val INDEX_FILE = "index.json"
        const val MAX_ARCHIVES = 100
    }
}
