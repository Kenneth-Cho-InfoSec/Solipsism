package com.arcturus.browser.browser

import com.arcturus.browser.browser.download.PendingDownload
import com.arcturus.browser.browser.tab.TabInitializer
import com.arcturus.browser.browser.tab.TabModel
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.tab.TabViewState
import com.arcturus.browser.browser.view.targetUrl.LongPress
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.HistoryEntry
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.ssl.SslCertificateInfo
import android.content.Intent
import android.graphics.Bitmap
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Single

/**
 * The contract for the browser.
 */
interface BrowserContract {

    /**
     * The view that renders the browser state.
     */
    interface View {

        /**
         * Render the [viewState] for the current tab in the browser.
         */
        fun renderState(viewState: BrowserViewState)

        /**
         * Render the [tabs] in the tabs list.
         */
        fun renderTabs(tabs: List<TabViewState>)

        /**
         * Show the dialog to add a bookmark for the current page.
         *
         * @param title The current title of the page.
         * @param url The current URL of the page.
         * @param folders The available folders that the bookmark can be moved to.
         */
        fun showAddBookmarkDialog(title: String, url: String, folders: List<String>)

        /**
         * Show the options dialog for the provided [bookmark].
         */
        fun showBookmarkOptionsDialog(bookmark: Bookmark.Entry)

        /**
         * Show the dialog to edit a bookmark.
         *
         * @param title The current title of the bookmark.
         * @param url The current URL of the bookmark.
         * @param folder The current folder the bookmark is in.
         * @param folders The available folders that the bookmark can be moved to.
         */
        fun showEditBookmarkDialog(
            title: String,
            url: String,
            folder: String,
            folders: List<String>
        )

        /**
         * Show the options dialog for the provided [folder].
         */
        fun showFolderOptionsDialog(folder: Bookmark.Folder)

        /**
         * Show the edit folder dialog for the folder with the provided [title].
         */
        fun showEditFolderDialog(title: String)

        /**
         * Show the options dialog for the provided [download].
         */
        fun showDownloadOptionsDialog(download: DownloadEntry)

        /**
         * Show the options dialog for the provided [historyEntry].
         */
        fun showHistoryOptionsDialog(historyEntry: HistoryEntry)

        /**
         * Show the dialog that allows the user to search the web page for a query.
         */
        fun showFindInPageDialog()

        /** Read the current page text using the Android system Text to Speech service. */
        fun speakPageText(text: String)

        fun showBrowserCoreSwitchFailed()

        fun showAntaresCrashFallback()

        fun showSiteShieldDialog(
            url: String,
            currentEngine: BrowserCore,
            adsAllowed: Boolean,
        )

        fun showTabSpacesDialog()

        fun showOfflineArchivesDialog()

        fun showReaderMode(title: String, htmlContent: String, url: String)

        fun showCommandPalette(initialQuery: String = "")

        fun openInSplitPane(url: String)

        /**
         * Show the options menu for long pressing a link in the web page.
         */
        fun showLinkLongPressDialog(longPress: LongPress)

        /**
         * Show the options menu for long pressing an image in the web page.
         */
        fun showImageLongPressDialog(longPress: LongPress)

        /**
         * Show the informational dialog about the SSL certificate info.
         */
        fun showSslDialog(sslCertificateInfo: SslCertificateInfo)

        /**
         * Show the close browser dialog for the dialog with the provide [id].
         */
        fun showCloseBrowserDialog(id: Int)

        /**
         * Open the bookmark drawer if it is closed.
         */
        fun openBookmarkDrawer()

        /**
         * Close the bookmark drawer if it is open.
         */
        fun closeBookmarkDrawer()

        /**
         * Open the tab drawer if it is closed.
         */
        fun openTabDrawer()

        /**
         * Close the tab drawer if it is open.
         */
        fun closeTabDrawer()

        /**
         * Show the toolbar/search box if it has been hidden due to scrolling.
         */
        fun showToolbar()

        /**
         * Show the tools dialog that allows the user to toggle ad blocking and user agent for the
         * current page.
         *
         * @param areAdsAllowed True if ads are currently allowed on the page, false otherwise.
         * @param shouldShowAdBlockOption True if ad block toggling is available for the current
         * page.
         */
        fun showToolsDialog(
            areAdsAllowed: Boolean,
            shouldShowAdBlockOption: Boolean,
            shouldShowElementPicker: Boolean
        )

        fun showUserAgentDialog(currentChoice: Int)

        fun showCustomUserAgentDialog(currentValue: String)

        /**
         * Show the cookie manager for the current HTTP(S) page.
         */
        fun showCookieManager(url: String)

        /**
         * Show the developer console panel for the tab.
         */
        fun showConsole(tabId: Int)

        /**
         * Show the Console+ panel (console + elements + network + storage) for the tab.
         */
        fun showConsolePlusSheet(tabId: Int)

        fun showScreenshot(bitmap: Bitmap)

        fun showScreenshotCaptureFailed()

        fun openVault()

        fun showVaultSaved()

        fun showVaultSaveFailed()

        /**
         * Show a warning to the user that they are about to open a local file in the browser that
         * could be potentially dangerous.
         */
        fun showLocalFileBlockedDialog()

        /**
         * Show the file chooser with the provided [intent].
         */
        fun showFileChooser(intent: Intent)

        /**
         * Show a custom [view] over everything that will play a video.
         */
        fun showCustomView(view: android.view.View)

        /**
         * Hide the custom view that was previously shown by calling [showCustomView].
         */
        fun hideCustomView()

        /**
         * Clear focus from the search view if it has focus.
         */
        fun clearSearchFocus()

        /** Focuses the address editor and requests the on-screen keyboard. */
        fun focusAddressBar()

        /**
         * Launch the QR scanner.
         */
        fun launchQrScanner()
    }

    /**
     * The model used to manage tabs in the browser.
     */
    interface Model {

        /**
         * Delete the tab with the provided [id].
         */
        fun deleteTab(id: Int): Completable

        /**
         * Delete all open tabs.
         */
        fun deleteAllTabs(): Completable

        /**
         * Create a tab that will be initialized with the [tabInitializer].
         */
        fun createTab(
            tabInitializer: TabInitializer,
            tabType: TabModel.Type = TabModel.Type.NORMAL
        ): Single<TabModel>

        /**
         * Reopen the most recently closed tab if there is a closed tab to re-open.
         */
        fun reopenTab(): Maybe<TabModel>

        /**
         * Select the tab with the provide [id] as the currently viewed tab.
         */
        fun selectTab(id: Int): TabModel

        /**
         * Initialize all tabs that were previously frozen when the browser was last open, and
         * initialize any tabs that should be opened from the initial browser action.
         */
        fun initializeTabs(): Maybe<List<TabModel>>

        /**
         * Mark all tabs as being permanent tabs so that they won't be deleted during navigation
         * events.
         */
        fun markAllNonEphemeral()

        /**
         * Notifies the model that all tabs need to be frozen before the browser shuts down.
         */
        fun freeze()

        /**
         * Clean all permanent stored content.
         */
        fun clean()

        /** Replace every open tab with an equivalent tab backed by [core]. */
        fun switchCore(core: BrowserCore): Completable

        /** Change the default engine for new tabs without touching existing tabs. */
        fun setDefaultCore(core: BrowserCore)

        /**
         * Migrate a single tab with [id] to [targetCore].
         */
        fun switchTabCore(id: Int, targetCore: BrowserCore): Completable

        /**
         * The current open tabs.
         */
        val tabsList: List<TabModel>

        /**
         * Changes to the current open tabs.
         */
        fun tabsListChanges(): Observable<List<TabModel>>

    }

    /**
     * Used by the browser to navigate between screens and perform other navigation events.
     */
    interface Navigator {

        /**
         * Open the browser settings screen.
         */
        fun openSettings()

        /**
         * Share the web page with the provided [url] and [title].
         */
        fun sharePage(url: String, title: String?)

        /**
         * Copy the page [url] to the clip board.
         */
        fun copyPageLink(url: String)

        /**
         * Close the browser and terminate the session.
         */
        fun closeBrowser()

        /**
         * Add a shortcut to the home screen that opens the [url]. Use the provided [title] and
         * [favicon] to create the shortcut.
         */
        fun addToHomeScreen(url: String, title: String, favicon: Bitmap?)

        /**
         * Download the file provided by the [pendingDownload].
         */
        fun download(pendingDownload: PendingDownload)

        /**
         * Move the browser to the background without terminating the session.
         */
        fun backgroundBrowser()

        /**
         * launch the incognito browser and load the provided [url].
         */
        fun launchIncognito(url: String?)

        /**
         * Show a QR code for the provided [url].
         */
        fun showQrCode(url: String)
    }

    /**
     * The options for the close tab menu dialog.
     */
    enum class CloseTabEvent {
        CLOSE_CURRENT,
        CLOSE_OTHERS,
        CLOSE_ALL
    }

    /**
     * The options for the bookmark menu dialog.
     */
    enum class BookmarkOptionEvent {
        NEW_TAB,
        BACKGROUND_TAB,
        INCOGNITO_TAB,
        SHARE,
        COPY_LINK,
        REMOVE,
        EDIT,
        MOVE_UP,
        MOVE_DOWN,
        MOVE_TO_TOP,
        MOVE_TO_BOTTOM
    }

    /**
     * The options for the history menu dialog.
     */
    enum class HistoryOptionEvent {
        NEW_TAB,
        BACKGROUND_TAB,
        INCOGNITO_TAB,
        SHARE,
        COPY_LINK,
        REMOVE,
    }

    /**
     * The options for the download menu dialog.
     */
    enum class DownloadOptionEvent {
        DELETE,
        DELETE_ALL
    }

    /**
     * The options for the folder menu dialog.
     */
    enum class FolderOptionEvent {
        RENAME,
        REMOVE
    }

    /**
     * The options for the link long press menu dialog.
     */
    enum class LinkLongPressEvent {
        NEW_TAB,
        BACKGROUND_TAB,
        INCOGNITO_TAB,
        SHARE,
        COPY_LINK,
        COPY_CLEAN_LINK,
        SPLIT_PANE
    }

    /**
     * The options for the image long press menu dialog.
     */
    enum class ImageLongPressEvent {
        NEW_TAB,
        BACKGROUND_TAB,
        INCOGNITO_TAB,
        SHARE,
        COPY_LINK,
        DOWNLOAD
    }

    /**
     * Supported actions that can be passed to the browser.
     */
    sealed class Action {
        /**
         * The action to load the provided [url].
         */
        data class LoadUrl(val url: String) : Action()

        /**
         * The action to emergency clean the entire browser contents and stored data.
         */
        data object Panic : Action()
    }

}
