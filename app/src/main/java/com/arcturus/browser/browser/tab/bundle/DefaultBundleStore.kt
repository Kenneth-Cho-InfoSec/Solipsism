package com.arcturus.browser.browser.tab.bundle

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.tab.BookmarkPageInitializer
import com.arcturus.browser.browser.tab.DownloadPageInitializer
import com.arcturus.browser.browser.tab.FreezableBundleInitializer
import com.arcturus.browser.browser.tab.HistoryPageInitializer
import com.arcturus.browser.browser.tab.HomePageInitializer
import com.arcturus.browser.browser.tab.TabInitializer
import com.arcturus.browser.browser.tab.TabModel
import com.arcturus.browser.browser.tab.TabSpacesStore
import com.arcturus.browser.browser.tab.TabStateKeys
import com.arcturus.browser.utils.FileUtils
import com.arcturus.browser.utils.isBookmarkUrl
import com.arcturus.browser.utils.isDownloadsUrl
import com.arcturus.browser.utils.isHistoryUrl
import com.arcturus.browser.utils.isSpecialUrl
import com.arcturus.browser.utils.isStartPageUrl
import android.app.Application
import android.os.Bundle
import io.reactivex.rxjava3.core.Scheduler
import javax.inject.Inject

/**
 * A bundle store that serializes each tab state to disk and supports its retrieval.
 */
class DefaultBundleStore @Inject constructor(
    private val application: Application,
    private val bookmarkPageInitializer: BookmarkPageInitializer,
    private val homePageInitializer: HomePageInitializer,
    private val downloadPageInitializer: DownloadPageInitializer,
    private val historyPageInitializer: HistoryPageInitializer,
    private val tabSpacesStore: TabSpacesStore,
    @DiskScheduler private val diskScheduler: Scheduler
) : BundleStore {

    override fun save(tabs: List<TabModel>) {
        val outState = Bundle(ClassLoader.getSystemClassLoader())

        tabs.forEachIndexed { index, tab ->
            // Never persist blank tabs (e.g. interrupted loads or crashed state). They restore
            // as permanently blank with no URL to recover from.
            if (tab.url.isBlank()) {
                return@forEachIndexed
            }
            val spaceId = tabSpacesStore.spaceForTab(tab.id)
            if (!tab.url.isSpecialUrl()) {
                val frozen = tab.freeze().apply { putString(TabStateKeys.SPACE_ID, spaceId) }
                outState.putBundle(BUNDLE_KEY + index, frozen)
                outState.putString(TAB_TITLE_KEY + index, tab.title)
                outState.putInt(TAB_ID_KEY + index, tab.id)
                outState.putString(TAB_SPACE_KEY + index, spaceId)
            } else {
                outState.putBundle(BUNDLE_KEY + index, Bundle().apply {
                    putString(URL_KEY, tab.url)
                    putString(TabStateKeys.SPACE_ID, spaceId)
                })
                outState.putString(TAB_SPACE_KEY + index, spaceId)
            }
        }

        FileUtils.writeBundleToStorage(application, outState, BUNDLE_STORAGE)
            .subscribeOn(diskScheduler)
            .subscribe()
    }

    override fun retrieve(): List<TabInitializer> =
        FileUtils.readBundleFromStorage(application, BUNDLE_STORAGE)?.let { bundle ->
            bundle.keySet()
                .filter { it.startsWith(BUNDLE_KEY) }
                .mapNotNull { bundleKey ->
                    val tabBundle = bundle.getBundle(bundleKey) ?: return@mapNotNull null
                    val indexSuffix = bundleKey.substringAfterLast('_', "")
                    val tabId = bundle.getInt(TAB_ID_KEY + indexSuffix, -1)
                    val spaceId = bundle.getString(TAB_SPACE_KEY + indexSuffix)
                        ?: tabBundle.getString(TabStateKeys.SPACE_ID)
                        ?: TabSpacesStore.DEFAULT_SPACE_ID
                    if (tabId != -1) {
                        tabSpacesStore.assignTab(tabId, spaceId)
                    }
                    tabBundle.getString(URL_KEY)?.let { url ->
                        when {
                            url.isBookmarkUrl() -> bookmarkPageInitializer
                            url.isDownloadsUrl() -> downloadPageInitializer
                            url.isHistoryUrl() -> historyPageInitializer
                            url.isStartPageUrl() -> homePageInitializer
                            else -> null
                        }
                    } ?: FreezableBundleInitializer(
                        bundle = tabBundle,
                        initialTitle = bundle.getString(TAB_TITLE_KEY + indexSuffix)
                            ?: application.getString(R.string.tab_frozen),
                        id = tabId
                    )
                }
        } ?: emptyList()

    override fun deleteAll() {
        FileUtils.deleteBundleInStorage(application, BUNDLE_STORAGE)
    }

    companion object {
        private const val BUNDLE_KEY = "WEBVIEW_"
        private const val TAB_TITLE_KEY = "TITLE_"
        private const val TAB_ID_KEY = "ID_"
        private const val TAB_SPACE_KEY = "SPACE_"
        private const val URL_KEY = "URL_KEY"
        private const val BUNDLE_STORAGE = "SAVED_TABS.parcel"
    }
}
