package com.arcturus.browser.preview

import com.arcturus.browser.browser.di.Browser2Scope
import com.arcturus.browser.browser.di.CacheDir
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.di.IncognitoMode
import com.arcturus.browser.extensions.safeUse
import com.arcturus.browser.ids.ViewIdGenerator
import com.arcturus.browser.log.Logger
import com.arcturus.browser.utils.ThreadSafeFileProvider
import android.graphics.Bitmap
import androidx.annotation.WorkerThread
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.subjects.PublishSubject
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

/**
 * Reactive model that can store and retrieve previews from a disk cache.
 */
@Browser2Scope
class PreviewModel @Inject constructor(
    private val logger: Logger,
    private val viewIdGenerator: ViewIdGenerator,
    @IncognitoMode private val incognitoMode: Boolean,
    @DiskScheduler private val diskScheduler: Scheduler,
    @CacheDir cacheDirThreadSafeFileProvider: ThreadSafeFileProvider,
) {

    private val eventPublisher = PublishSubject.create<Unit>()

    private val cacheDir = cacheDirThreadSafeFileProvider.file()

    init {
        eventPublisher.subscribeOn(diskScheduler)
            .observeOn(diskScheduler)
            .flatMapCompletable {
                pruneInternal(viewIdGenerator.takenIds).ignoreElement()
            }
            .subscribe()
    }

    /**
     * Retrieves the preview for an ID.
     */
    fun previewForId(id: Int): Single<String> = previewCacheFolder()
        .map { cacheFolder -> File(cacheFolder, "$id.png").path }

    /**
     * Caches a preview for a specific ID.
     *
     * @return an observable that notifies the consumer when it is complete.
     */
    fun cachePreviewForId(id: Int, preview: Bitmap): Completable =
        previewCacheFolder().map { cacheFolder ->
            logger.log(TAG, "Caching preview for tab: $id")
            FileOutputStream(getPreviewCacheFile(cacheFolder, id)).safeUse {
                preview.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.flush()
            }
            Unit
        }.ignoreElement()

    /**
     * Prune the cache, releasing unused previews.
     */
    fun prune() {
        eventPublisher.onNext(Unit)
    }

    private fun pruneInternal(keepIds: Set<Int>) = previewCacheFolder()
        .doOnSuccess { cacheFolder ->
            cacheFolder.listFiles()
                ?.filter { !keepIds.contains(it.name.split(".")[0].toInt()) }
                ?.forEach(File::delete)
        }

    /**
     * The folder where favicons are cached.
     */
    private fun previewCacheFolder(): Single<File> =
        cacheDir.map { cacheDir ->
            if (incognitoMode) {
                File(cacheDir, "preview-cache-incognito")
            } else {
                File(cacheDir, "preview-cache")
            }
        }

    /**
     * Creates the cache file for the preview image. File name will be in the form of "hash of URI host".png
     *
     * @param id The ID of the tab for which a preview will be cached.
     * @return a valid cache file.
     */
    @WorkerThread
    private fun getPreviewCacheFile(previewCache: File, id: Int): File {
        previewCache.mkdirs()
        return File(previewCache, "$id.png")
    }

    companion object {
        private const val TAG = "FaviconModel"
    }

}
