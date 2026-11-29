package com.arcturus.browser.favicon

import com.arcturus.browser.R
import com.arcturus.browser.extensions.pad
import com.arcturus.browser.extensions.safeUse
import com.arcturus.browser.log.Logger
import com.arcturus.browser.utils.DrawableUtils
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.ColorInt
import androidx.annotation.WorkerThread
import androidx.core.net.toUri
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reactive model that can fetch favicons from URLs and also cache them to disk.
 */
@Singleton
class FaviconModel @Inject constructor(
    private val application: Application,
    private val logger: Logger
) {

    private val loaderOptions = BitmapFactory.Options()
    private val bookmarkIconSize =
        application.resources.getDimensionPixelSize(R.dimen.material_grid_small_icon)

    /**
     * Create the default favicon for a bookmark with the provided [title].
     */
    fun createDefaultBitmapForTitle(title: String?): Bitmap {
        val firstTitleCharacter = title?.takeIf(String::isNotBlank)?.let { it[0] } ?: '?'

        @ColorInt val defaultFaviconColor =
            DrawableUtils.characterToColorHash(firstTitleCharacter, application)

        return DrawableUtils.createRoundedLetterImage(
            firstTitleCharacter,
            bookmarkIconSize,
            bookmarkIconSize,
            defaultFaviconColor
        )
    }

    /**
     * Retrieves the favicon for a URL, may be from network or cache.
     *
     * @param url   The URL that we should retrieve the favicon for.
     * @param title The title for the web page.
     */
    fun faviconForUrl(url: String, title: String): Maybe<Bitmap> = Maybe.create { emitter ->
        val cached = url.toUri().toValidUri()?.let { uri ->
            listOf(getCustomIconCacheFile(application, uri), getFaviconCacheFile(application, uri))
                .firstNotNullOfOrNull { file ->
                    file.takeIf(File::exists)?.let { BitmapFactory.decodeFile(it.path, loaderOptions) }
                }
        }

        emitter.onSuccess((cached ?: createDefaultBitmapForTitle(title)).pad())
    }

    /**
     * Caches a favicon for a particular URL.
     *
     * @param favicon the favicon to cache.
     * @param url     the URL to cache the favicon for.
     * @return an observable that notifies the consumer when it is complete.
     */
    fun cacheFaviconForUrl(favicon: Bitmap, url: String): Completable =
        writeBitmap(favicon, url, "Caching icon", ::getFaviconCacheFile)

    /**
     * Saves a user-chosen custom icon for a URL. It takes precedence over any
     * automatically cached site favicon until [clearCustomIcon] is called.
     */
    fun saveCustomIcon(icon: Bitmap, url: String): Completable =
        writeBitmap(icon, url, "Saving custom icon", ::getCustomIconCacheFile)

    private fun writeBitmap(
        bitmap: Bitmap,
        url: String,
        logAction: String,
        fileProvider: (Application, ValidUri) -> File
    ): Completable = Completable.create { emitter ->
        val uri = url.toUri().toValidUri() ?: return@create emitter.onComplete()

        logger.log(TAG, "$logAction for ${uri.host}")
        FileOutputStream(fileProvider(application, uri)).safeUse {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.flush()
            emitter.onComplete()
        }
    }

    /**
     * Removes a user-chosen custom icon so the automatic site favicon is used again.
     */
    fun clearCustomIcon(url: String): Completable =
        Completable.create { emitter ->
            val uri = url.toUri().toValidUri() ?: return@create emitter.onComplete()

            getCustomIconCacheFile(application, uri).delete()
            emitter.onComplete()
        }

    /**
     * Whether a user-chosen custom icon exists for a URL. Cheap file check.
     */
    fun hasCustomIcon(url: String): Boolean =
        url.toUri().toValidUri()
            ?.let { getCustomIconCacheFile(application, it).exists() }
            ?: false

    companion object {

        /**
         * The folder where favicons are cached.
         */
        fun faviconCacheFolder(application: Application): File =
            File(application.cacheDir, "favicon-cache")

        private const val TAG = "FaviconModel"

        private fun cacheFile(app: Application, validUri: ValidUri, prefix: String = ""): File {
            val faviconCache = faviconCacheFolder(app)
            faviconCache.mkdirs()
            return File(faviconCache, "$prefix${validUri.host.hashCode()}.png")
        }

        /**
         * Creates the cache file for the favicon image. File name will be in the form of "hash of URI host".png
         *
         * @param app the context needed to retrieve the cache directory.
         * @param validUri the URI to use as a unique identifier.
         * @return a valid cache file.
         */
        @WorkerThread
        fun getFaviconCacheFile(app: Application, validUri: ValidUri): File =
            cacheFile(app, validUri)

        /**
         * Cache file for a user-chosen custom icon. Kept separate from the
         * automatic favicon so site updates never overwrite a manual choice.
         */
        fun getCustomIconCacheFile(app: Application, validUri: ValidUri): File =
            cacheFile(app, validUri, "custom_")
    }

}
