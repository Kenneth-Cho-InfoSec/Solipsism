package com.arcturus.browser.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.arcturus.browser.malware.LocalMalwareDatabase
import com.arcturus.browser.virustotal.VirusTotalCancellationSignal
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest

enum class LocalMalwareStatus {
    CLEAN,
    FLAGGED,
    DEFINITIONS_MISSING,
    FILE_MISSING,
}

data class DownloadRiskReport(
    val fileName: String,
    val originHost: String,
    val sizeBytes: Long,
    val sha256: String?,
    val malwareStatus: LocalMalwareStatus,
    val riskFlags: List<String>,
    val isConvertibleImage: Boolean,
)

/**
 * Computes SHA-256 hashes, inspects downloaded files against [LocalMalwareDatabase] and
 * filename/MIME heuristics, and supports local PNG/WebP image conversion.
 */
object DownloadInspector {

    private val DANGEROUS_EXTENSIONS = setOf(
        "apk", "dex", "sh", "exe", "bat", "cmd", "msi", "vbs", "js", "jar", "scr",
    )
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp")

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        FileInputStream(file).use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun analyzeMetadata(
        fileName: String,
        url: String,
        mimeType: String?,
        sizeBytes: Long,
    ): List<String> {
        val flags = mutableListOf<String>()
        val lower = fileName.lowercase()
        val ext = lower.substringAfterLast('.', "")
        if (ext in DANGEROUS_EXTENSIONS) {
            flags += "Executable or installable file type (.$ext)"
        }
        val parts = lower.split('.').filter(String::isNotBlank)
        if (parts.size >= 3 && parts.last() in DANGEROUS_EXTENSIONS) {
            flags += "Double file extension detected (${parts.takeLast(2).joinToString(".")})"
        }
        if (url.startsWith("http://", ignoreCase = true)) {
            flags += "Downloaded over unencrypted HTTP"
        }
        if (sizeBytes == 0L) {
            flags += "File is empty (0 bytes)"
        }
        if (!mimeType.isNullOrBlank() && ext == "apk" && !mimeType.contains("android", ignoreCase = true)) {
            flags += "MIME type ($mimeType) does not match .apk"
        }
        return flags
    }

    fun inspectLocalFile(
        file: File?,
        url: String,
        fileName: String,
        mimeType: String?,
        malwareDatabase: LocalMalwareDatabase,
    ): DownloadRiskReport {
        val host = runCatching { URI(url).host }.getOrNull().orEmpty().ifBlank { url }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val isImage = ext in IMAGE_EXTENSIONS || mimeType?.startsWith("image/") == true

        if (file == null || !file.isFile) {
            return DownloadRiskReport(
                fileName = fileName,
                originHost = host,
                sizeBytes = 0L,
                sha256 = null,
                malwareStatus = LocalMalwareStatus.FILE_MISSING,
                riskFlags = analyzeMetadata(fileName, url, mimeType, -1L),
                isConvertibleImage = isImage,
            )
        }

        val size = file.length()
        val sha256 = computeSha256(file)
        val status = runCatching {
            val hit = malwareDatabase.contains(sha256, autoUpdate = false, cancellation = VirusTotalCancellationSignal())
            if (hit) LocalMalwareStatus.FLAGGED else LocalMalwareStatus.CLEAN
        }.getOrElse { LocalMalwareStatus.DEFINITIONS_MISSING }

        return DownloadRiskReport(
            fileName = fileName,
            originHost = host,
            sizeBytes = size,
            sha256 = sha256,
            malwareStatus = status,
            riskFlags = analyzeMetadata(fileName, url, mimeType, size),
            isConvertibleImage = isImage,
        )
    }

    fun convertImageFile(
        source: File,
        format: Bitmap.CompressFormat,
        extension: String,
    ): File? {
        if (!source.isFile) return null
        val bitmap = BitmapFactory.decodeFile(source.absolutePath) ?: return null
        val target = File(source.parentFile, "${source.nameWithoutExtension}.$extension")
        return runCatching {
            FileOutputStream(target).use { out ->
                bitmap.compress(format, 92, out)
            }
            target
        }.getOrNull().also { bitmap.recycle() }
    }
}
