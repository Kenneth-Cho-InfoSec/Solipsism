/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.download

import android.app.DownloadManager
import android.util.Log
import android.webkit.MimeTypeMap
import com.arcturus.browser.utils.Utils
import io.reactivex.rxjava3.core.Single
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Probes an unknown download MIME type before handing the request to Android. */
class FetchUrlMimeType(
    private val downloadManager: DownloadManager,
    private val request: DownloadManager.Request,
    private val uri: String,
    private val cookies: String?,
    private val userAgent: String?
) {

    fun create(): Single<Result> = Single.create { emitter ->
        var mimeType: String? = null
        var connection: HttpURLConnection? = null
        try {
            val activeConnection = URL(uri).openConnection() as HttpURLConnection
            connection = activeConnection
            if (!cookies.isNullOrEmpty()) activeConnection.addRequestProperty("Cookie", cookies)
            if (!userAgent.isNullOrEmpty()) activeConnection.setRequestProperty("User-Agent", userAgent)
            activeConnection.connect()
            if (activeConnection.responseCode == HttpURLConnection.HTTP_OK) {
                mimeType = activeConnection.getHeaderField("Content-Type")?.substringBefore(';')
            }
        } catch (exception: IllegalArgumentException) {
        } catch (exception: IOException) {
        } finally {
            connection?.disconnect()
        }

        if (mimeType.equals("text/plain", ignoreCase = true) ||
            mimeType.equals("application/octet-stream", ignoreCase = true)
        ) {
            MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(Utils.guessFileExtension(uri))
                ?.let(request::setMimeType)
        }

        try {
            downloadManager.enqueue(request)
            emitter.onSuccess(Result.SUCCESS)
        } catch (exception: IllegalArgumentException) {
            Log.e(TAG, "Unable to enqueue request", exception)
            emitter.onSuccess(Result.FAILURE_ENQUEUE)
        } catch (exception: SecurityException) {
            emitter.onSuccess(Result.FAILURE_LOCATION)
        }
    }

    enum class Result {
        FAILURE_ENQUEUE,
        FAILURE_LOCATION,
        SUCCESS
    }

    private companion object {
        const val TAG = "FetchUrlMimeType"
    }
}
