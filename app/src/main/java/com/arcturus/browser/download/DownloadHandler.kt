/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.download

import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextUtils
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.di.NetworkScheduler
import com.arcturus.browser.constant.FILE
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.log.Logger
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.utils.FileUtils
import com.arcturus.browser.utils.Utils
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.kotlin.subscribeBy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Handles WebView download requests and app-managed image/blob downloads. */
@Singleton
class DownloadHandler @Inject constructor(
    private val downloadManager: DownloadManager,
    @NetworkScheduler private val networkScheduler: Scheduler,
    @MainScheduler private val mainScheduler: Scheduler,
    private val logger: Logger
) {

    private val fetchDisposables = CompositeDisposable()

    fun onDownloadStart(
        context: Activity,
        manager: UserPreferences,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentSize: String
    ) {
        logger.log(TAG, "DOWNLOAD: Trying to download from URL: $url")
        val filename = DownloadFilenameResolver.resolve(url, contentDisposition, mimeType, false)
        val status = Environment.getExternalStorageState()
        if (status != Environment.MEDIA_MOUNTED) {
            val title = if (status == Environment.MEDIA_SHARED) {
                R.string.download_sdcard_busy_dlg_title
            } else {
                R.string.download_no_sdcard_dlg_title
            }
            val message = if (status == Environment.MEDIA_SHARED) {
                R.string.download_sdcard_busy_dlg_msg
            } else {
                R.string.download_no_sdcard_dlg_msg
            }
            val dialog = AlertDialog.Builder(context)
                .setTitle(title)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setMessage(message)
                .setPositiveButton(R.string.action_ok, null)
                .show()
            BrowserDialog.setDialogSize(context, dialog)
            return
        }

        val webAddress = try {
            WebAddress(url).also { it.path = encodePath(it.path) }
        } catch (exception: Exception) {
            context.snackbar(R.string.problem_download)
            return
        }
        val addressString = webAddress.toString()
        val request = try {
            DownloadManager.Request(addressString.toUri())
        } catch (exception: IllegalArgumentException) {
            context.snackbar(R.string.cannot_download)
            return
        }

        val slashedLocation = FileUtils.addNecessarySlashes(manager.downloadDirectory)
        val isDefaultPath = isDefaultDownloadDir(slashedLocation)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !isDefaultPath) {
            if (!isWriteAccessAvailable(slashedLocation.toUri())) {
                context.snackbar(R.string.problem_location_download)
                return
            }
        }

        var newMimeType = mimeType
        if (!TextUtils.isEmpty(newMimeType)) {
            val semicolonIndex = newMimeType!!.indexOf(';')
            if (semicolonIndex != -1) newMimeType = newMimeType.substring(0, semicolonIndex).trim()
        }
        if (TextUtils.isEmpty(newMimeType)) {
            newMimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Utils.guessFileExtension(filename))
        }
        if (!TextUtils.isEmpty(newMimeType)) request.setMimeType(newMimeType)
        request.setTitle(filename)
        if (isDefaultPath) {
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
        } else {
            request.setDestinationUri((FILE + slashedLocation + filename).toUri())
        }
        request.setDescription(webAddress.host)
        val cookies = CookieManager.getInstance().getCookie(url)
        if (!TextUtils.isEmpty(cookies)) request.addRequestHeader(COOKIE_REQUEST_HEADER, cookies)
        if (!TextUtils.isEmpty(userAgent)) request.addRequestHeader(USER_AGENT_REQUEST_HEADER, userAgent)
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)

        if (mimeType == null) {
            if (addressString.isEmpty()) return
            fetchDisposables += FetchUrlMimeType(downloadManager, request, addressString, cookies, userAgent)
                .create()
                .subscribeOn(networkScheduler)
                .observeOn(mainScheduler)
                .subscribeBy(
                    onSuccess = { result ->
                        when (result) {
                            FetchUrlMimeType.Result.FAILURE_ENQUEUE -> context.snackbar(R.string.cannot_download)
                            FetchUrlMimeType.Result.FAILURE_LOCATION -> context.snackbar(R.string.problem_location_download)
                            FetchUrlMimeType.Result.SUCCESS -> context.snackbar(R.string.download_pending)
                        }
                    },
                    onError = {
                        logger.log(TAG, "Unable to fetch MIME type", it)
                        context.snackbar(R.string.cannot_download)
                    }
                )
        } else {
            try {
                downloadManager.enqueue(request)
                context.snackbar(context.getString(R.string.download_pending) + ' ' + filename)
            } catch (exception: Exception) {
                logger.log(TAG, "Unable to enqueue request", exception)
                context.snackbar(R.string.cannot_download)
            }
        }
    }

    /** Saves bytes extracted from a WebView-owned blob URL. */
    fun downloadBlob(
        context: Activity,
        preferences: UserPreferences,
        sourceUrl: String,
        contentDisposition: String?,
        mimeType: String?,
        base64Data: String
    ): Single<String> = Single.fromCallable {
        if (base64Data.length > MAX_BLOB_BASE64_CHARS) {
            throw IOException("Blob download exceeds the safety limit")
        }
        var filename = FileUtils.sanitizeFileName(
            URLUtil.guessFileName(sourceUrl, contentDisposition, mimeType)
        )
        var contentType = mimeType
        var bytes = Base64.decode(base64Data, Base64.DEFAULT)
        if (bytes.size > MAX_BLOB_BYTES) {
            throw IOException("Blob download exceeds the safety limit")
        }
        if (preferences.saveImagesAsJpeg) {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) {
                filename = filename.replace(EXTENSION_REGEX, ".jpg")
                val converted = ByteArrayOutputStream()
                try {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, converted)
                    bytes = converted.toByteArray()
                    contentType = "image/jpeg"
                } finally {
                    bitmap.recycle()
                }
            }
        }

        writeDownloadToStorage(
            context = context,
            preferences = preferences,
            filename = filename,
            mimeType = contentType,
            deduplicateFilename = false
        ) { it.write(bytes) }
    }

    /** Downloads and converts a raster image without routing it through DownloadManager. */
    fun downloadImageAsJpeg(
        context: Activity,
        preferences: UserPreferences,
        url: String,
        userAgent: String?,
        filename: String
    ): Single<String> = Single.fromCallable {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 20_000
        connection.readTimeout = 120_000
        val cookie = CookieManager.getInstance().getCookie(url)
        if (!TextUtils.isEmpty(cookie)) connection.setRequestProperty(COOKIE_REQUEST_HEADER, cookie)
        if (!TextUtils.isEmpty(userAgent)) connection.setRequestProperty(USER_AGENT_REQUEST_HEADER, userAgent)
        try {
            connection.inputStream.use { input ->
                val bitmap = BitmapFactory.decodeStream(input)
                    ?: throw IOException("Unable to decode image")
                val temp = File.createTempFile("jpeg_", ".jpg", context.cacheDir)
                try {
                    FileOutputStream(temp).use { output ->
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                            throw IOException("Unable to encode JPEG")
                        }
                    }
                    val jpgName = filename.replace(EXTENSION_REGEX, ".jpg")
                    try {
                        publishScannedFile(context, preferences, temp, jpgName, "image/jpeg")
                    } finally {
                        temp.delete()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Publishes bytes that have already passed a security scan. */
    @Throws(IOException::class)
    fun publishScannedFile(
        context: Activity,
        preferences: UserPreferences,
        source: File,
        filename: String,
        mimeType: String?
    ): String = writeDownloadToStorage(
        context = context,
        preferences = preferences,
        filename = filename,
        mimeType = mimeType,
        deduplicateFilename = true
    ) { output ->
        FileInputStream(source).use { input -> input.copyTo(output, COPY_BUFFER_SIZE) }
    }

    private fun encodePath(path: String): String {
        if (!path.any { it == '[' || it == ']' || it == '|' }) return path
        return buildString {
            path.forEach { character ->
                if (character == '[' || character == ']' || character == '|') {
                    append('%')
                    append(character.code.toString(16))
                } else {
                    append(character)
                }
            }
        }
    }

    private fun isWriteAccessAvailable(fileUri: Uri): Boolean {
        val path = fileUri.path ?: return false
        val file = File(path)
        if (!file.isDirectory && !file.mkdirs()) return false
        return try {
            val testFile = File(file, "test_write_access_${System.currentTimeMillis()}")
            if (testFile.createNewFile()) {
                testFile.delete()
                true
            } else {
                false
            }
        } catch (exception: IOException) {
            false
        }
    }

    private fun isDefaultDownloadDir(slashedLocation: String): Boolean {
        val defaultPath = FileUtils.addNecessarySlashes(FileUtils.DEFAULT_DOWNLOAD_PATH)
        return slashedLocation.equals(defaultPath, ignoreCase = true)
    }

    @Throws(IOException::class)
    private fun writeDownloadToStorage(
        context: Activity,
        preferences: UserPreferences,
        filename: String,
        mimeType: String?,
        deduplicateFilename: Boolean,
        writeToStream: (OutputStream) -> Unit
    ): String {
        val contentType = if (mimeType.isNullOrEmpty()) DEFAULT_MIME_TYPE else mimeType
        val location = FileUtils.addNecessarySlashes(preferences.downloadDirectory)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isDefaultDownloadDir(location)) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, contentType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create download entry")
            try {
                resolver.openOutputStream(uri).use { stream ->
                    if (stream == null) throw IOException("Unable to open download entry")
                    writeToStream(stream)
                }
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null)
                return uri.toString()
            } catch (exception: Exception) {
                resolver.delete(uri, null, null)
                throw if (exception is IOException) exception else IOException(exception)
            }
        }

        val directory = File(location)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Unable to create download directory")
        }
        val outputFile = if (deduplicateFilename) availableFile(directory, filename) else File(directory, filename)
        FileOutputStream(outputFile).use(writeToStream)
        return outputFile.toURI().toString()
    }

    private fun availableFile(directory: File, filename: String): File {
        val requested = File(directory, filename)
        if (!requested.exists()) return requested
        val dot = filename.lastIndexOf('.')
        val stem = if (dot > 0) filename.substring(0, dot) else filename
        val extension = if (dot > 0) filename.substring(dot) else ""
        var suffix = 1
        var candidate: File
        do {
            candidate = File(directory, "$stem ($suffix)$extension")
            suffix++
        } while (candidate.exists())
        return candidate
    }

    private companion object {
        const val TAG = "DownloadHandler"
        const val MAX_BLOB_BYTES = 16 * 1024 * 1024
        const val MAX_BLOB_BASE64_CHARS = ((MAX_BLOB_BYTES + 2) / 3) * 4
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val DEFAULT_MIME_TYPE = "application/octet-stream"
        const val COOKIE_REQUEST_HEADER = "Cookie"
        const val USER_AGENT_REQUEST_HEADER = "User-Agent"
        val EXTENSION_REGEX = Regex("(?i)\\.[^.]+$")
    }
}
