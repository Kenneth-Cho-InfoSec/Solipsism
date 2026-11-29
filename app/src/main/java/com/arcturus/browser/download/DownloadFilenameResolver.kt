package com.arcturus.browser.download

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object DownloadFilenameResolver {
    @JvmStatic
    fun resolve(url: String, contentDisposition: String?, mimeType: String?, saveImagesAsJpeg: Boolean = false): String {
        val normalizedMimeType = normalizeMimeType(mimeType)
        val guessed = sanitizeFileName(fallbackGuess(url, contentDisposition))
        if (saveImagesAsJpeg &&
            (normalizedMimeType in RASTER_IMAGE_MIME_TYPES || isRasterImageFileName(guessed)) &&
            !guessed.equals("download", true)
        ) {
            return sanitizeFileName(guessed.substringBeforeLast('.', guessed) + ".jpg")
        }
        if (!isGeneric(guessed)) return guessed
        val extension = COMMON_EXTENSIONS[normalizedMimeType] ?: return guessed
        val stem = guessed.substringBeforeLast('.', "download")
            .takeUnless { it.isBlank() || it.equals("download", ignoreCase = true) }
            ?: "download"
        return sanitizeFileName("$stem.$extension")
    }

    @JvmStatic
    fun isRasterImage(mimeType: String?): Boolean =
        normalizeMimeType(mimeType) in RASTER_IMAGE_MIME_TYPES

    @JvmStatic
    fun isRasterImageFileName(fileName: String?): Boolean =
        fileName?.substringAfterLast('.', "")?.lowercase() in RASTER_IMAGE_EXTENSIONS

    private fun normalizeMimeType(mimeType: String?): String? =
        mimeType?.substringBefore(';')?.trim()?.lowercase()

    private fun isGeneric(filename: String): Boolean {
        val lower = filename.lowercase()
        return lower == "download" || lower == "download.bin" || lower.endsWith(".bin") || !lower.contains('.')
    }

    private fun fallbackGuess(url: String, contentDisposition: String?): String {
        val dispositionName = CONTENT_DISPOSITION_FILENAME_REGEX
            .find(contentDisposition.orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.trim('"')
            ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8.name()) }
        if (!dispositionName.isNullOrBlank()) return dispositionName

        return runCatching {
            URI(url).path
                ?.substringAfterLast('/')
                ?.takeUnless(String::isNullOrBlank)
                ?.takeIf { it.contains('.') }
                ?: "download.bin"
        }.getOrDefault("download.bin")
    }

    private fun sanitizeFileName(fileName: String?): String {
        if (fileName.isNullOrBlank()) return "download"
        val sanitized = fileName.replace(UNSAFE_FILENAME_CHARS_REGEX, "_").trim().trimStart('.')
        return sanitized.take(120).ifEmpty { "download" }
    }

    private val RASTER_IMAGE_MIME_TYPES = setOf(
        "image/jpeg", "image/png", "image/webp", "image/gif", "image/avif", "image/bmp"
    )

    private val RASTER_IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "avif", "bmp"
    )

    private val CONTENT_DISPOSITION_FILENAME_REGEX =
        Regex("filename\\*?=(?:UTF-8''|\\\")?([^;\\\"]+)", RegexOption.IGNORE_CASE)

    private val UNSAFE_FILENAME_CHARS_REGEX = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    private val COMMON_EXTENSIONS = mapOf(
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/avif" to "avif",
        "image/bmp" to "bmp",
        "image/svg+xml" to "svg",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/json" to "json",
        "text/plain" to "txt",
        "text/html" to "html",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "video/mp4" to "mp4",
        "application/vnd.android.package-archive" to "apk"
    )
}
