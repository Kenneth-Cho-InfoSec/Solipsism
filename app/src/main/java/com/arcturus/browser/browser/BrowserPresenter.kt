package com.arcturus.browser.browser

import android.app.Application
import android.graphics.Bitmap
import com.arcturus.browser.AccentPalette

import com.arcturus.browser.adblock.allowlist.AllowListModel
import com.arcturus.browser.browser.console.ConsoleBottomSheet
import com.arcturus.browser.browser.console.ConsoleStore
import com.arcturus.browser.browser.data.CookieAdministrator
import com.arcturus.browser.browser.di.Browser2Scope
import com.arcturus.browser.browser.di.DatabaseScheduler
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.di.IncognitoMode
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.di.SuggestionsClient
import com.arcturus.browser.browser.download.PendingDownload
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.engine.BrowserCorePreferences
import com.arcturus.browser.browser.engine.toAntaresTheme
import com.arcturus.browser.browser.history.HistoryRecord
import com.arcturus.browser.browser.history.DecoyTimeframe
import com.arcturus.browser.browser.keys.KeyCombo
import com.arcturus.browser.browser.menu.MenuSelection
import com.arcturus.browser.browser.notification.TabCountNotifier
import com.arcturus.browser.browser.search.SearchBoxModel
import com.arcturus.browser.browser.tab.DownloadPageInitializer
import com.arcturus.browser.browser.tab.HistoryPageInitializer
import com.arcturus.browser.browser.tab.HomePageInitializer
import com.arcturus.browser.browser.tab.NoOpInitializer
import com.arcturus.browser.browser.tab.TabInitializer
import com.arcturus.browser.browser.tab.TabModel
import com.arcturus.browser.browser.tab.TabSpace
import com.arcturus.browser.browser.tab.TabSpacesStore
import com.arcturus.browser.browser.tab.TabViewState
import com.arcturus.browser.browser.tab.UrlInitializer
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.reader.ReaderModeExtractor
import com.arcturus.browser.security.PrivacyStatsStore
import com.arcturus.browser.security.PrivacyUrlGuard
import com.arcturus.browser.userscript.UserScript
import com.arcturus.browser.userscript.UserScriptManager
import com.arcturus.browser.userscript.UserScriptRunAt
import com.arcturus.browser.browser.ui.TabConfiguration
import com.arcturus.browser.browser.ui.UiConfiguration
import com.arcturus.browser.browser.view.targetUrl.LongPress
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.HistoryEntry
import com.arcturus.browser.database.SearchSuggestion
import com.arcturus.browser.database.WebPage
import com.arcturus.browser.database.asFolder
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.database.downloads.DownloadsRepository
import com.arcturus.browser.database.history.HistoryRepository
import com.arcturus.browser.database.vault.VaultRepository
import com.arcturus.browser.download.DecoyDownloadFactory
import com.arcturus.browser.favicon.FaviconModel
import com.arcturus.browser.html.bookmark.BookmarkPageFactory
import com.arcturus.browser.html.history.HistoryPageFactory
import com.arcturus.browser.haptics.HapticFeedbackController
import com.arcturus.browser.log.Logger
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.search.SearchEngineProvider
import com.arcturus.browser.ssl.SslState
import com.arcturus.browser.utils.Option
import com.arcturus.browser.utils.QUERY_PLACE_HOLDER
import com.arcturus.browser.utils.isBookmarkUrl
import com.arcturus.browser.utils.isDownloadsUrl
import com.arcturus.browser.utils.isHistoryUrl
import com.arcturus.browser.utils.isStartPageUrl
import com.arcturus.browser.utils.isSpecialUrl
import com.arcturus.browser.utils.smartUrlFilter
import com.arcturus.browser.utils.value
import androidx.activity.result.ActivityResult
import androidx.core.net.toUri
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.Observables
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.kotlin.subscribeBy
import io.reactivex.rxjava3.kotlin.toObservable
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * The monolithic (oops) presenter that governs the behavior of the browser UI and interactions by
 * the user for both default and incognito browsers. This presenter should live for the entire
 * duration of the browser activity, which itself should not be recreated during configuration
 * changes.
 */
@Browser2Scope
class BrowserPresenter @Inject constructor(
    private val model: BrowserContract.Model,
    private val navigator: BrowserContract.Navigator,
    private val bookmarkRepository: BookmarkRepository,
    private val downloadsRepository: DownloadsRepository,
    private val historyRepository: HistoryRepository,
    private val vaultRepository: VaultRepository,
    @DiskScheduler private val diskScheduler: Scheduler,
    @MainScheduler private val mainScheduler: Scheduler,
    @DatabaseScheduler private val databaseScheduler: Scheduler,
    private val historyRecord: HistoryRecord,
    private val bookmarkPageFactory: BookmarkPageFactory,
    private val homePageInitializer: HomePageInitializer,
    private val historyPageInitializer: HistoryPageInitializer,
    private val downloadPageInitializer: DownloadPageInitializer,
    private val searchBoxModel: SearchBoxModel,
    private val searchEngineProvider: SearchEngineProvider,
    private val uiConfiguration: UiConfiguration,
    private val historyPageFactory: HistoryPageFactory,
    private val allowListModel: AllowListModel,
    private val cookieAdministrator: CookieAdministrator,
    private val tabCountNotifier: TabCountNotifier,
    private val hapticFeedback: HapticFeedbackController,
    private val logger: Logger,
    private val userPreferences: UserPreferences,
    private val browserCorePreferences: BrowserCorePreferences,
    private val siteShieldStore: SiteShieldStore,
    private val tabTrailStore: com.arcturus.browser.posttab.TabTrailStore,
    private val tabSpacesStore: TabSpacesStore,
    private val userScriptManager: UserScriptManager,
    private val privacyStatsStore: PrivacyStatsStore,
    private val faviconModel: FaviconModel,
    private val application: Application,
    @SuggestionsClient private val okHttpClient: Single<OkHttpClient>,
    @IncognitoMode private val incognitoMode: Boolean
) {

    private var view: BrowserContract.View? = null
    private var appliedContentTheme = currentContentTheme()
    private var pendingFileChooserTab: TabModel? = null
    var viewState: BrowserViewState = BrowserViewState(
        displayUrl = "",
        isRefresh = true,
        sslState = SslState.None,
        progress = 0,
        enableFullMenu = true,
        themeColor = Option.None,
        isForwardEnabled = false,
        isBackEnabled = false,
        bookmarks = emptyList(),
        isBookmarked = false,
        isBookmarkEnabled = true,
        isRootFolder = true,
        findInPage = ""
    )
    private var tabListState: List<TabViewState> = emptyList()
    private var currentTab: TabModel? = null
    private var tabsInitialized = false
    private var pendingLaunchUrl: String? = null
    private var currentFolder: Bookmark.Folder = Bookmark.Folder.Root
    private var isTabDrawerOpen = false
    private var isBookmarkDrawerOpen = false
    private var isAddressOverlayOpen = false
    private var isBrowserMenuOpen = false
    private var isBrowserChromeGestureActive = false
    private var isSearchViewFocused = false
    private var bookmarksNeedRefresh = false
    private var pendingAction: BrowserContract.Action.LoadUrl? = null
    private var isCustomViewShowing = false
    private var viewIsResumed = false
    private var pendingBrowserCoreSwitch: BrowserCore? = null

    private val compositeDisposable = CompositeDisposable()
    private val allTabsDisposable = CompositeDisposable()
    private var tabDisposable: CompositeDisposable = CompositeDisposable()

    /**
     * Call when the view is attached to the presenter.
     */
    fun onViewAttached(view: BrowserContract.View) {
        this.view = view
        view.updateState(viewState)

        cookieAdministrator.adjustCookieSettings()

        // A native Antares crash kills the process before any Java callback
        // runs. If the previous launch died while starting Antares, fall back
        // to WebView once instead of crash-looping (#49).
        if (browserCorePreferences.consumePendingAntaresCrash()) {
            this.view?.showAntaresCrashFallback()
        }

        currentFolder = Bookmark.Folder.Root
        refreshCurrentFolderBookmarks()

        compositeDisposable += model.tabsListChanges()
            .observeOn(mainScheduler)
            .subscribe { list ->
                this.view?.updateTabs(tabSpacesStore.tabsInSpace(list).map { it.asViewState() })

                allTabsDisposable.clear()
                list.subscribeToUpdates(allTabsDisposable)

                tabCountNotifier.notifyTabCountChange(list.size)
            }

        compositeDisposable += model.initializeTabs()
            .observeOn(mainScheduler)
            .switchIfEmpty(model.createTab(homePageInitializer).map(::listOf))
            .subscribe { list ->
                tabsInitialized = true
                // A launching VIEW intent may already have created and selected
                // its tab while restoration was still reading from disk. Only
                // fall back to the last restored tab when nothing was selected
                // yet, otherwise the new tab loses selection (and the console,
                // like the page, opens on a stale tab).
                val pendingUrl = pendingLaunchUrl
                pendingLaunchUrl = null
                if (currentTab == null) {
                    val provisioned = pendingUrl?.let { url ->
                        model.tabsList.firstOrNull { it.url == url }
                    }
                    if (provisioned != null) {
                        selectTab(model.selectTab(provisioned.id))
                    } else if (pendingUrl != null) {
                        createNewTabAndSelect(
                            tabInitializer = UrlInitializer(pendingUrl),
                            shouldSelect = true,
                            tabType = TabModel.Type.EPHEMERAL
                        )
                    } else {
                        val activeSpaceTabs = tabSpacesStore.tabsInSpace(list)
                        val initialSelection = activeSpaceTabs.lastOrNull() ?: list.last()
                        tabSpacesStore.spaceForTab(initialSelection.id).let { spaceId ->
                            if (spaceId != tabSpacesStore.activeSpaceId()) {
                                tabSpacesStore.setActiveSpace(spaceId)
                            }
                        }
                        selectTab(model.selectTab(initialSelection.id))
                    }
                }
            }
    }

    /**
     * Call when the view is detached from the presenter.
     */
    fun onViewDetached() {
        viewIsResumed = false
        view = null

        compositeDisposable.dispose()
        tabDisposable.dispose()
    }

    /**
     * Call when the view is hidden (i.e. the browser is sent to the background).
     */
    fun onViewHidden(persistTabs: Boolean = true) {
        viewIsResumed = false
        bookmarksNeedRefresh = true
        currentTab?.onHostPaused(userPreferences.backgroundMediaPlaybackEnabled)
        model.markAllNonEphemeral()
        if (persistTabs) {
            model.freeze()
        }
    }

    /**
     * Refreshes bookmark-backed UI after returning from another activity, such as Settings.
     * Imported bookmarks are persisted by the settings activity while this activity is paused;
     * the drawer and generated HTML must be queried/generated again before they are displayed.
     */
    fun onViewResumed() {
        viewIsResumed = true
        pendingBrowserCoreSwitch?.let { core ->
            pendingBrowserCoreSwitch = null
            applyBrowserCoreSelection(core)
        }
        if (browserCorePreferences.forceSameEngine) {
            val forcedCore = browserCorePreferences.selectedCore
            if (model.tabsList.any { it.engine != forcedCore }) {
                switchBrowserCore(forcedCore)
            }
        }
        currentTab?.onHostResumed()
        // Restored to 6.1.7 behavior: do not reload tabs on resume. Re-applying
        // preferences with an immediate reload blanked the current page every time
        // the browser returned from background. Preference changes apply on next
        // manual reload or new navigation, as they did in 6.1.7.
        val contentTheme = currentContentTheme()
        if (contentTheme != appliedContentTheme) {
            appliedContentTheme = contentTheme
            model.tabsList.forEach(TabModel::applyThemePreference)
        }
        if (!bookmarksNeedRefresh) return
        bookmarksNeedRefresh = false

        refreshCurrentFolderBookmarks()

        when {
            currentTab?.url.isBookmarkUrl() -> rebuildBookmarkPageAndReload()
            currentTab?.url.isStartPageUrl() -> currentTab?.loadFromInitializer(homePageInitializer)
        }
    }

    private val mutedTabIds = mutableSetOf<Int>()
    private val tabPlaybackRates = mutableMapOf<Int, Float>()
    private val tabLastActiveMs = mutableMapOf<Int, Long>()
    private val hibernatedTabIds = mutableSetOf<Int>()
    private val recentTabModel = com.arcturus.browser.browser.tab.RecentTabModel()

    private fun TabModel.asViewState(): TabViewState = TabViewState(
        id = id,
        icon = favicon,
        title = title,
        isSelected = isForeground,
        preview = preview,
        url = url,
        engine = engine,
        isMuted = id in mutedTabIds,
        playbackRate = tabPlaybackRates[id] ?: 1.0f,
        hasPlaybackMedia = id in tabPlaybackRates || id in mutedTabIds,
        isHibernated = id in hibernatedTabIds,
        // No public per-tab memory API exists; reporting process heap here was misleading, so
        // leave it null (the rich-card memory chip hides itself) until a real stat is wired.
        memoryBytes = null,
        chipConsumptionPercent = null,
        lastUsedAtMs = tabLastActiveMs[id] ?: 0L,
    )

    fun hibernateInactiveTabs(minIdleMs: Long = 0L): Int {
        val now = System.currentTimeMillis()
        val fgId = currentTabId()
        val snapshots = model.tabsList.map {
            com.arcturus.browser.browser.tab.TabIdleSnapshot(
                id = it.id,
                lastActiveMs = tabLastActiveMs[it.id] ?: 0L,
            )
        }
        val toHibernate = com.arcturus.browser.browser.tab.TabHibernationPolicy.selectTabsToHibernate(
            tabs = snapshots,
            foregroundTabId = fgId,
            nowMs = now,
            minIdleMs = minIdleMs,
        )
        var newlyHibernated = 0
        toHibernate.forEach { tabId ->
            if (hibernatedTabIds.add(tabId)) {
                newlyHibernated++
            }
        }
        if (newlyHibernated > 0) {
            view?.renderTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
        }
        return newlyHibernated
    }

    fun hibernatedTabCount(): Int = hibernatedTabIds.size

    fun currentTabs(): List<TabModel> = model.tabsList

    fun recentlyClosedTabs(): List<com.arcturus.browser.browser.tab.ClosedTabEntry> =
        recentTabModel.history()

    fun reopenLastClosedTab(): Boolean {
        val latest = recentTabModel.history().firstOrNull() ?: return false
        return reopenClosedTab(latest.id)
    }

    fun reopenClosedTab(id: String): Boolean {
        val entry = recentTabModel.popEntry(id) ?: return false
        if (entry.url.isNotBlank()) {
            onOpenUrlInNewTab(entry.url)
        }
        return true
    }

    fun clearRecentlyClosedTabs() = recentTabModel.clear()

    fun currentTabId(): Int = model.tabsList.firstOrNull { it.isForeground }?.id ?: -1

    fun isTabMuted(tabId: Int): Boolean = tabId in mutedTabIds

    fun tabPlaybackRate(tabId: Int): Float = tabPlaybackRates[tabId] ?: 1.0f

    fun toggleTabMute(tabId: Int, muted: Boolean? = null): Boolean {
        val next = muted ?: (tabId !in mutedTabIds)
        if (next) mutedTabIds += tabId else mutedTabIds -= tabId
        view?.renderTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
        return next
    }

    fun setTabPlaybackRate(tabId: Int, rate: Float) {
        tabPlaybackRates[tabId] = rate
        view?.renderTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
    }

    fun allTabsSnapshot(): List<Triple<Int, String, String>> =
        model.tabsList.map { Triple(it.id, it.title, it.url) }

    fun selectTabById(tabId: Int) {
        val target = model.tabsList.firstOrNull { it.id == tabId } ?: return
        val targetSpace = tabSpacesStore.spaceForTab(target.id)
        if (targetSpace != tabSpacesStore.activeSpace().id) {
            onSpaceSelected(targetSpace)
        }
        val idx = tabListState.indexOfFirst { it.id == target.id }
        if (idx >= 0) onTabClick(idx)
    }

    private fun List<TabViewState>.updateId(
        id: Int,
        map: (TabViewState) -> TabViewState
    ): List<TabViewState> = map {
        if (it.id == id) {
            map(it)
        } else {
            it
        }
    }

    private fun selectTab(tabModel: TabModel?, focusTab: Boolean = true) {
        if (currentTab == tabModel) {
            view?.closeTabDrawer()
            return
        }
        if (isCustomViewShowing) {
            dismissCustomView(notifyTab = true)
        }
        currentTab?.isForeground = false
        currentTab = tabModel
        currentTab?.isForeground = true
        tabModel?.let { tabLastActiveMs[it.id] = System.currentTimeMillis() }
        updateBrowserChromeOverlayVisibility()

        view?.clearSearchFocus()

        val tab = tabModel ?: return run {
            view.updateState(
                viewState.copy(
                    displayUrl = searchBoxModel.getDisplayContent(
                        url = "",
                        title = null,
                        isLoading = false
                    ),
                    enableFullMenu = false,
                    isForwardEnabled = false,
                    isBackEnabled = false,
                    sslState = SslState.None,
                    progress = 100,
                    findInPage = ""
                )
            )
            view.updateTabs(tabListState.map { it.copy(isSelected = false) })
        }

        view?.showToolbar()
        if (focusTab) {
            view?.closeTabDrawer()
        }

        view.updateTabs(tabListState.map { it.copy(isSelected = it.id == tab.id) })

        tabDisposable.dispose()
        tabDisposable = CompositeDisposable()
        tabDisposable += Observable.combineLatest(
            tab.sslChanges().startWithItem(tab.sslState),
            tab.titleChanges().startWithItem(tab.title),
            tab.urlChanges().startWithItem(tab.url),
            tab.loadingProgress().startWithItem(tab.loadingProgress),
            tab.canGoBackChanges().startWithItem(tab.canGoBack()),
            tab.canGoForwardChanges().startWithItem(tab.canGoForward()),
            tab.urlChanges().startWithItem(tab.url).observeOn(diskScheduler)
                .flatMapSingle(bookmarkRepository::isBookmark).observeOn(mainScheduler),
            tab.urlChanges().startWithItem(tab.url).map(String::isSpecialUrl),
            tab.themeColorChanges().startWithItem(tab.themeColor)
        ) { sslState, title, url, progress, canGoBack, canGoForward, isBookmark, isSpecialUrl, themeColor ->
            viewState.copy(
                displayUrl = searchBoxModel.getDisplayContent(
                    url = url,
                    title = title,
                    isLoading = progress < 100
                ).takeIf { !isSearchViewFocused } ?: viewState.displayUrl,
                enableFullMenu = !url.isSpecialUrl(),
                themeColor = Option.Some(themeColor),
                isRefresh = (progress == 100).takeIf { !isSearchViewFocused }
                    ?: viewState.isRefresh,
                isForwardEnabled = canGoForward,
                isBackEnabled = canGoBack,
                sslState = sslState.takeIf { !isSearchViewFocused } ?: viewState.sslState,
                progress = progress,
                isBookmarked = isBookmark,
                isBookmarkEnabled = !isSpecialUrl,
                findInPage = tab.findQuery.orEmpty()
            )
        }.observeOn(mainScheduler)
            .subscribe { view.updateState(it) }

        tabDisposable += tab.downloadRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy(onNext = navigator::download)

        tabDisposable += tab.urlChanges()
            .distinctUntilChanged()
            .subscribeOn(mainScheduler)
            .subscribeBy { url ->
                url.takeIf { !it.isSpecialUrl() && it.isNotBlank() }?.let {
                    historyRecord.visit(tab.title, it)
                }
                view?.showToolbar()
            }

        tabDisposable += tab.createWindowRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy {
                createNewTabAndSelect(
                    tabInitializer = it,
                    shouldSelect = true,
                    tabType = TabModel.Type.POP_UP
                )
            }

        tabDisposable += tab.closeWindowRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy { onTabClose(tabListState.indexOfCurrentTab()) }

        tabDisposable += tab.fileChooserRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy { intent ->
                view?.let { browserView ->
                    pendingFileChooserTab = tab
                    browserView.showFileChooser(intent)
                }
            }

        tabDisposable += tab.showCustomViewRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy {
                isCustomViewShowing = true
                updateBrowserChromeOverlayVisibility()
                view?.showCustomView(it)
            }

        tabDisposable += tab.hideCustomViewRequests()
            .subscribeOn(mainScheduler)
            .subscribeBy { dismissCustomView() }

        tabDisposable += tab.hasFocusChanges()
            .subscribeOn(mainScheduler)
            .subscribeBy {
                if (it) {
                    view?.closeTabDrawer()
                }
            }
    }

    private fun List<TabModel>.subscribeToUpdates(compositeDisposable: CompositeDisposable) {
        forEach { tabModel ->
            compositeDisposable += Observables.combineLatest(
                tabModel.titleChanges().startWithItem(tabModel.title),
                tabModel.faviconChanges()
                    .startWithItem(Option.fromNullable(tabModel.favicon)),
                tabModel.previewChanges()
            ).distinctUntilChanged()
                .subscribeOn(mainScheduler)
                .observeOn(mainScheduler)
                .subscribeBy { (title, bitmap, _) ->
                    view.updateTabs(tabListState.updateId(tabModel.id) {
                        it.copy(
                            title = title,
                            icon = bitmap.value(),
                            preview = tabModel.preview,
                            url = tabModel.url,
                            engine = tabModel.engine,
                        )
                    })
                }
        }
    }

    /**
     * Call when a new action is triggered, such as the user opening a new URL in the browser.
     */
    fun onNewAction(action: BrowserContract.Action) {
        when (action) {
            is BrowserContract.Action.LoadUrl -> if (action.url.isSpecialUrl()) {
                view?.showLocalFileBlockedDialog()
                pendingAction = action
            } else if (!tabsInitialized) {
                // Cold start: initializeTabs provisions the launch intent URL
                // from InitialUrls. Stash it; the init subscriber below will
                // select the provisioned tab (or create it if absent) instead
                // of duplicating it here.
                pendingLaunchUrl = action.url
                return
            } else {
                createNewTabAndSelect(
                    tabInitializer = UrlInitializer(action.url),
                    shouldSelect = true,
                    tabType = TabModel.Type.EPHEMERAL
                )
            }

            BrowserContract.Action.Panic -> panicClean()
        }
    }

    /**
     * Call when the user confirms that they do or do not want to allow a local file to be opened
     * in the browser. This is a security gate to prevent malicious local files from being opened
     * in the browser without the user's knowledge.
     */
    fun onConfirmOpenLocalFile(allow: Boolean) {
        if (allow) {
            pendingAction?.let {
                createNewTabAndSelect(
                    tabInitializer = UrlInitializer(it.url),
                    shouldSelect = true,
                    tabType = TabModel.Type.EPHEMERAL
                )
            }
        }
        pendingAction = null
    }

    private fun panicClean() {
        createNewTabAndSelect(tabInitializer = NoOpInitializer(), shouldSelect = true)
        model.clean()

        historyPageFactory.deleteHistoryPage().subscribe()
        model.deleteAllTabs().subscribe()
        navigator.closeBrowser()

        // System exit needed in the case of receiving
        // the panic intent since finish() isn't completely
        // closing the browser
        exitProcess(1)
    }

    /**
     * Call when the user selects an option from the menu.
     */
    fun onMenuClick(menuSelection: MenuSelection) {
        when (menuSelection) {
            MenuSelection.NEW_TAB -> onNewTabClick()
            MenuSelection.NEW_INCOGNITO_TAB -> navigator.launchIncognito(url = null)
            MenuSelection.FEELING_LUCKY -> onFeelingLuckyClick()
            MenuSelection.SHARE -> currentTab?.url?.takeIf { !it.isSpecialUrl() }?.let {
                navigator.sharePage(url = it, title = currentTab?.title)
            }

            MenuSelection.HISTORY -> {
                createNewTabAndSelect(historyPageInitializer, shouldSelect = true)
            }

            MenuSelection.DOWNLOADS -> {
                createNewTabAndSelect(downloadPageInitializer, shouldSelect = true)
            }

            MenuSelection.FIND -> {
                view?.showFindInPageDialog()
            }
            MenuSelection.COPY_LINK -> currentTab?.url?.takeIf { !it.isSpecialUrl() }
                ?.let(navigator::copyPageLink)

            MenuSelection.ADD_TO_HOME -> currentTab?.url?.takeIf { !it.isSpecialUrl() }
                ?.let { addToHomeScreen() }

            MenuSelection.BOOKMARKS -> view?.openBookmarkDrawer()
            MenuSelection.ADD_BOOKMARK -> currentTab?.url?.takeIf { !it.isSpecialUrl() }
                ?.let { showAddBookmarkDialog() }

            MenuSelection.SETTINGS -> navigator.openSettings()
            MenuSelection.BACK -> onBackClick()
            MenuSelection.FORWARD -> onForwardClick()
        }
    }

    private fun addToHomeScreen() {
        currentTab?.let {
            navigator.addToHomeScreen(it.url, it.title, it.favicon)
        }
    }

    private fun onFeelingLuckyClick() {
        val query = currentTab?.title
            ?.takeIf { it.isNotBlank() && it != currentTab?.url }
            ?: currentTab?.url?.takeIf { !it.isSpecialUrl() && it.isNotBlank() }
            ?: DEFAULT_LUCKY_QUERY
        compositeDisposable += okHttpClient
            .flatMap { client ->
                Single.fromCallable {
                    val searchUrl = "$DUCKDUCKGO_HTML_SEARCH${URLEncoder.encode(query, "UTF-8")}"
                    val request = Request.Builder()
                        .url(searchUrl)
                        .header("User-Agent", LUCKY_USER_AGENT)
                        .build()
                    client.newCall(request).execute().use { response ->
                        parseDuckDuckGoResultUrls(response.body.string())
                    }
                }
            }
            .subscribeOn(diskScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onSuccess = { results ->
                    currentTab?.loadUrl(
                        results.take(MAX_LUCKY_RESULTS).randomOrNull()
                            ?: duckDuckGoLuckySearchUrl(query)
                    )
                },
                onError = {
                    currentTab?.loadUrl(duckDuckGoLuckySearchUrl(query))
                }
            )
    }

    private fun createNewTabAndSelect(
        tabInitializer: TabInitializer,
        shouldSelect: Boolean,
        tabType: TabModel.Type = TabModel.Type.NORMAL,
        parentTabId: Int? = null
    ) {
        compositeDisposable += model.createTab(tabInitializer, tabType = tabType)
            .observeOn(mainScheduler)
            .subscribe { tab ->
                // Brand new tabs opened from a foreground tab (peek promote, split promote,
                // open-in-new-tab) become its trail children so crystallize sees the branch.
                parentTabId?.let { tabTrailStore.linkChild(it, tab.id) }
                if (shouldSelect) {
                    selectTab(model.selectTab(tab.id))
                }
            }
    }

    private fun List<TabViewState>.tabIndexForId(id: Int?): Int =
        indexOfFirst { it.id == id }

    private fun List<TabViewState>.indexOfCurrentTab(): Int = tabIndexForId(currentTab?.id)

    /**
     * Call when the user selects a combination of keys to perform a shortcut.
     */
    fun onKeyComboClick(keyCombo: KeyCombo) {
        when (keyCombo) {
            KeyCombo.CTRL_F -> view?.showFindInPageDialog()
            KeyCombo.CTRL_K -> view?.showCommandPalette()
            KeyCombo.CTRL_T -> onNewTabClick()
            KeyCombo.CTRL_SHIFT_T -> reopenLastClosedTab()
            KeyCombo.CTRL_W -> onTabClose(tabListState.indexOfCurrentTab())
            KeyCombo.CTRL_Q -> view?.showCloseBrowserDialog(tabListState.indexOfCurrentTab())
            KeyCombo.CTRL_R -> onRefreshOrStopClick()
            KeyCombo.CTRL_TAB -> cycleTab(forward = true)
            KeyCombo.CTRL_SHIFT_TAB -> cycleTab(forward = false)
            KeyCombo.SEARCH -> view?.focusAddressBar()
            else -> ALT_TAB_COMBOS.indexOf(keyCombo)
                .takeIf { it >= 0 }
                ?.let { onTabClick(it.coerceAtMost(tabListState.size - 1)) }
        }
    }

    /**
     * Call when the user selects a tab to switch to at the provided [index].
     */
    fun onTabClick(index: Int) {
        hapticFeedback.tap(HapticFeedbackController.Category.TABS)
        selectTab(model.selectTab(tabListState[index].id))
    }

    private fun cycleTab(forward: Boolean) {
        if (tabListState.isEmpty()) return
        val current = tabListState.indexOfCurrentTab().takeIf { it >= 0 } ?: 0
        val offset = if (forward) 1 else -1
        onTabClick((current + offset).floorMod(tabListState.size))
    }

    fun currentUrlForEditing(): String =
        currentTab?.url?.takeIf { !it.isSpecialUrl() }.orEmpty()

    fun previewUrlBarSwipeTab(direction: Int): UrlBarTabTransition? {
        if (tabListState.size < 2) return null
        val currentIndex = tabListState.indexOfCurrentTab()
        if (currentIndex !in tabListState.indices) return null
        val nextIndex = (currentIndex + direction).floorMod(tabListState.size)
        return UrlBarTabTransition(
            currentId = tabListState[currentIndex].id,
            targetId = tabListState[nextIndex].id,
            direction = direction
        )
    }

    fun commitUrlBarSwipeTab(targetId: Int) {
        selectTab(model.selectTab(targetId))
    }

    /**
     * Call when the user long presses on a tab at the provided [index].
     */
    fun onTabLongClick(index: Int) {
        view?.showCloseBrowserDialog(tabListState[index].id)
    }

    private fun <T> List<T>.nextSelected(removedIndex: Int): T? =
        getOrNull(if (size > removedIndex + 1) removedIndex + 1 else removedIndex - 1)

    /**
     * Call when the user clicks on the close button for the tab at the provided [index]
     */
    fun onTabClose(index: Int) {
        if (index == -1) {
            // If the user clicks on close multiple times, the index may be -1 if the view is in the
            // process of being removed.
            return
        }
        hapticFeedback.tap(HapticFeedbackController.Category.TABS)
        tabTrailStore.removeTab(tabListState[index].id)
        val nextTab = tabListState.nextSelected(index)

        val currentTabId = currentTab?.id
        val needToSelectNextTab = tabListState[index].id == currentTabId
        val closingTab = model.tabsList.firstOrNull { it.id == tabListState[index].id }
        if (closingTab != null && closingTab.url.isNotBlank()) {
            recentTabModel.recordClosedTab(closingTab.title, closingTab.url, android.os.Bundle())
        }
        hibernatedTabIds -= tabListState[index].id
        tabLastActiveMs.remove(tabListState[index].id)

        compositeDisposable += model.deleteTab(tabListState[index].id)
            .observeOn(mainScheduler)
            .subscribe {
                if (needToSelectNextTab) {
                    nextTab?.id?.let {
                        selectTab(model.selectTab(it), focusTab = false)
                    } ?: run {
                        val remainingOtherSpace = model.tabsList.firstOrNull()
                        if (remainingOtherSpace != null) {
                            tabSpacesStore.setActiveSpace(tabSpacesStore.spaceForTab(remainingOtherSpace.id))
                            view.updateTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
                            selectTab(model.selectTab(remainingOtherSpace.id), focusTab = false)
                        } else {
                            selectTab(tabModel = null)
                            navigator.closeBrowser()
                        }
                    }

                }
            }
    }

    /**
     * Call when the tab drawer is opened or closed.
     *
     * @param isOpen True if the drawer is now open, false if it is now closed.
     */
    fun onTabDrawerMoved(isOpen: Boolean) {
        isTabDrawerOpen = isOpen
        updateBrowserChromeOverlayVisibility()
    }

    /**
     * Call when the bookmark drawer is opened or closed.
     *
     * @param isOpen True if the drawer is now open, false if it is now closed.
     */
    fun onBookmarkDrawerMoved(isOpen: Boolean) {
        isBookmarkDrawerOpen = isOpen
        updateBrowserChromeOverlayVisibility()
    }

    /**
     * Call when the expanded horizontal address bar is shown or hidden.
     *
     * Antares renders into a remote SurfaceView. That surface normally needs to be above the host
     * window to receive input, but must temporarily move below Arcturus chrome that overlaps the
     * page. Keep the address overlay in the same state calculation as both drawers so one overlay
     * closing cannot accidentally cover another overlay that remains open.
     */
    fun onAddressOverlayMoved(isOpen: Boolean, onApplied: () -> Unit = {}) {
        isAddressOverlayOpen = isOpen
        updateBrowserChromeOverlayVisibility(onApplied)
    }

    fun onBrowserMenuMoved(isOpen: Boolean) {
        isBrowserMenuOpen = isOpen
        updateBrowserChromeOverlayVisibility()
    }

    fun onBrowserChromeGestureMoved(isActive: Boolean) {
        isBrowserChromeGestureActive = isActive
        updateBrowserChromeOverlayVisibility()
    }

    private fun dismissCustomView(notifyTab: Boolean = false) {
        view?.hideCustomView()
        if (notifyTab) {
            currentTab?.hideCustomView()
        }
        isCustomViewShowing = false
        updateBrowserChromeOverlayVisibility()
    }

    private fun updateBrowserChromeOverlayVisibility(onApplied: () -> Unit = {}) {
        val tab = currentTab
        if (tab == null) {
            onApplied()
            return
        }
        tab.setBrowserChromeOverlayVisible(
            visible = isTabDrawerOpen || isBookmarkDrawerOpen || isAddressOverlayOpen ||
                isBrowserMenuOpen || isBrowserChromeGestureActive || isCustomViewShowing,
            onApplied = onApplied,
        )
    }

    /**
     * Called when the user clicks on the device back button or swipes to go back. Differentiated
     * from [onBackClick] which is called when the user presses the browser's back button.
     */
    fun onNavigateBack() {
        when {
            isCustomViewShowing -> dismissCustomView(notifyTab = true)

            isTabDrawerOpen -> view?.closeTabDrawer()
            isBookmarkDrawerOpen -> if (currentFolder != Bookmark.Folder.Root) {
                onBookmarkMenuClick()
            } else {
                view?.closeBookmarkDrawer()
            }

            currentTab?.canGoBack() == true -> currentTab?.goBack()
            currentTab?.canGoBack() == false -> if (incognitoMode) {
                currentTab?.id?.let {
                    view?.showCloseBrowserDialog(it)
                }
            } else {
                onTabClose(tabListState.indexOfCurrentTab())
            }
        }
    }

    /**
     * Called when the user presses the browser's back button.
     */
    fun onBackClick() {
        if (currentTab?.canGoBack() == true) {
            currentTab?.goBack()
        }
    }

    /**
     * Called when the user presses the browser's forward button.
     */
    fun onForwardClick() {
        if (currentTab?.canGoForward() == true) {
            currentTab?.goForward()
        }
    }

    /**
     * Call when the user clicks on the home button.
     */
    fun onHomeClick() {
        currentTab?.loadFromInitializer(homePageInitializer)
    }

    /**
     * Call when the user clicks on the open new tab button.
     */
    fun onNewTabClick() {
        hapticFeedback.tap(HapticFeedbackController.Category.TABS)
        createNewTabAndSelect(homePageInitializer, shouldSelect = true)
    }

    /**
     * Open [url] in a new tab and select it. Creating the tab with a [UrlInitializer] avoids
     * the homepage/new-tab race that otherwise leaves the promoted page in the previous tab.
     */
    fun onOpenUrlInNewTab(url: String) {
        if (url.isBlank()) return
        val parentTabId = currentTabId().takeIf { it >= 0 }
        createNewTabAndSelect(UrlInitializer(url), shouldSelect = true, parentTabId = parentTabId)
    }

    /**
     * Call when the user long clicks on the new tab button, indicating that they want to re-open
     * the last closed tab.
     */
    fun onNewTabLongClick() {
        compositeDisposable += model.reopenTab()
            .observeOn(mainScheduler)
            .subscribeBy { tab ->
                selectTab(model.selectTab(tab.id))
            }
    }

    /**
     * Call when the user clicks on the refresh (or stop/delete) button that is located in the
     * search bar.
     */
    fun onRefreshOrStopClick() {
        if (isSearchViewFocused) {
            view?.renderState(viewState.copy(displayUrl = ""))
            return
        }
        if (currentTab?.loadingProgress != 100) {
            currentTab?.stopLoading()
        } else {
            reload()
        }
    }

    private fun Int.floorMod(other: Int): Int = ((this % other) + other) % other

    data class UrlBarTabTransition(
        val currentId: Int,
        val targetId: Int,
        val direction: Int
    )

    fun onReloadClick() {
        reload()
    }

    /**
     * Reload the current page once without JavaScript, without changing the saved preference.
     */
    fun onJavaScriptDisabledReload() {
        currentTab?.reloadWithJavaScriptDisabled()
    }

    private fun reload() {
        val currentUrl = currentTab?.url
        if (currentUrl?.isSpecialUrl() == true) {
            when {
                currentUrl.isBookmarkUrl() -> rebuildBookmarkPageAndReload()

                currentUrl.isDownloadsUrl() ->
                    currentTab?.loadFromInitializer(downloadPageInitializer)

                currentUrl.isHistoryUrl() ->
                    currentTab?.loadFromInitializer(historyPageInitializer)

                else -> currentTab?.reload()
            }
        } else {
            currentTab?.reload()
        }
    }

    private fun rebuildBookmarkPageAndReload() {
        compositeDisposable += bookmarkPageFactory.buildPage()
            .subscribeOn(diskScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onSuccess = { currentTab?.reload() },
                onError = { throwable ->
                    logger.log(TAG, "Unable to rebuild bookmark page", throwable)
                }
            )
    }

    /**
     * Call when the focus state changes for the search bar.
     *
     * @param isFocused True if the view is now focused, false otherwise.
     */
    fun onSearchFocusChanged(isFocused: Boolean) {
        isSearchViewFocused = isFocused
        val updatedState = if (isFocused) {
            viewState.copy(
                sslState = SslState.None,
                isRefresh = false,
                displayUrl = currentTab?.url?.takeIf { !it.isSpecialUrl() }.orEmpty()
            )
        } else {
            val loadingProgress = currentTab?.loadingProgress ?: 0
            viewState.copy(
                sslState = currentTab?.sslState ?: SslState.None,
                isRefresh = loadingProgress == 100,
                displayUrl = searchBoxModel.getDisplayContent(
                    url = currentTab?.url.orEmpty(),
                    title = currentTab?.title.orEmpty(),
                    isLoading = loadingProgress < 100
                )
            )
        }
        view?.updateState(updatedState)
    }

    /**
     * Call when the user submits a search [query] to the search bar. At this point the user has
     * provided intent to search and is no longer trying to manipulate the query.
     */
    fun onSearch(query: String) {
        if (query.isEmpty()) {
            return
        }
        currentTab?.stopLoading()
        val searchUrl = searchEngineProvider.provideSearchEngine().queryUrl + QUERY_PLACE_HOLDER
        val bangUrl = com.arcturus.browser.search.SearchBangsEngine.resolveBang(query)
        var url = bangUrl ?: smartUrlFilter(query.trim(), true, searchUrl)
        if (userPreferences.httpsOnlyModeEnabled &&
            siteShieldStore.profileFor(url).allowCleartextHttp != true
        ) {
            com.arcturus.browser.security.PrivacyUrlGuard.upgradeToHttps(url)?.let { upgraded ->
                url = upgraded
            }
        }
        view?.updateState(
            viewState.copy(
                displayUrl = searchBoxModel.getDisplayContent(
                    url = url,
                    title = currentTab?.title,
                    isLoading = (currentTab?.loadingProgress ?: 0) < 100
                )
            )
        )
        currentTab?.loadUrl(url)
    }

    /**
     * Call when the user enters a [query] to look for in the current web page.
     */
    fun onFindInPage(query: String) {
        if (query.isBlank()) {
            currentTab?.clearFindMatches()
        } else {
            currentTab?.find(query)
        }
        view?.updateState(viewState.copy(findInPage = query))
    }

    /**
     * Call when the user selects to move to the next highlighted word in the web page.
     */
    fun onFindNext() {
        currentTab?.findNext()
    }

    /**
     * Call when the user selects to move to the previous highlighted word in the web page.
     */
    fun onFindPrevious() {
        currentTab?.findPrevious()
    }

    /**
     * Call when the user chooses to dismiss the find in page UI component.
     */
    fun onFindDismiss() {
        currentTab?.clearFindMatches()
        view?.updateState(viewState.copy(findInPage = ""))
    }

    /** Extract page text for the system Text to Speech action without modifying the page. */
    fun onReadPageAloud() {
        val tab = currentTab ?: return
        val webView = tab.webViewForConsole()
        val url = tab.url
        if (webView != null && (url.startsWith("http://") || url.startsWith("https://"))) {
            webView.evaluateJavascript(
                "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();"
            ) { rawJson ->
                val html = runCatching {
                    org.json.JSONTokener(rawJson).nextValue() as? String
                }.getOrNull().orEmpty()
                val extracted = if (html.isNotBlank()) {
                    ReaderModeExtractor.extractPlainText(html, url)
                } else {
                    ""
                }
                if (extracted.isNotBlank()) {
                    view?.speakPageText(extracted.take(120_000))
                } else {
                    tab.readPageText { text -> view?.speakPageText(text) }
                }
            }
        } else {
            tab.readPageText { text -> view?.speakPageText(text) }
        }
    }

    /**
     * Call when the user selects a search suggestion that was suggested by the search box.
     */
    fun onSearchSuggestionClicked(webPage: WebPage) {
        val url = when (webPage) {
            is HistoryEntry,
            is Bookmark.Entry -> webPage.url

            is SearchSuggestion -> webPage.title
            else -> null
        } ?: error("Other types cannot be search suggestions: $webPage")

        onSearch(url)
    }

    /**
     * Call when the user clicks on the SSL icon in the search box.
     */
    fun onSslIconClick() {
        val tab = currentTab ?: return
        if (tab.url.startsWith("http://") || tab.url.startsWith("https://")) {
            view?.showSiteShieldDialog(
                url = tab.url,
                currentEngine = tab.engine,
                adsAllowed = allowListModel.isUrlAllowedAds(tab.url),
            )
        } else {
            tab.sslCertificateInfo?.let { view?.showSslDialog(it) }
        }
    }

    fun onSiteShieldClick() = onSslIconClick()

    fun defaultBrowserCore(): BrowserCore = browserCorePreferences.selectedCore

    fun forceSameEngine(): Boolean = browserCorePreferences.forceSameEngine

    fun currentSslCertificateInfo() = currentTab?.sslCertificateInfo

    fun currentTabTitle(): String = currentTab?.title.orEmpty()

    fun activeUserScriptCount(url: String): Int = matchingUserScripts(url).size

    fun matchingUserScripts(url: String): List<UserScript> =
        UserScriptRunAt.entries.flatMap { runAt -> userScriptManager.matching(url, runAt) }

    fun onSiteEngineSelected(url: String, core: BrowserCore?) {
        siteShieldStore.setEngineOverride(url, core)
        val tab = currentTab ?: return
        val targetCore = core ?: browserCorePreferences.selectedCore
        if (tab.engine == targetCore) return
        val tabId = tab.id
        compositeDisposable += model.switchTabCore(tabId, targetCore)
            .observeOn(mainScheduler)
            .subscribeBy(
                onComplete = {
                    val migrated = model.tabsList.find { it.url == url } ?: model.tabsList.lastOrNull()
                    migrated?.let {
                        selectTab(model.selectTab(it.id))
                        it.onHostResumed()
                    }
                },
                onError = { view?.showBrowserCoreSwitchFailed() },
            )
    }

    fun onSiteJavaScriptOverride(url: String, block: Boolean?) {
        siteShieldStore.setBlockJavaScript(url, block)
        currentTab?.reload()
    }

    fun onSiteThirdPartyCookiesOverride(url: String, block: Boolean?) {
        siteShieldStore.setBlockThirdPartyCookies(url, block)
        currentTab?.reload()
    }

    fun onResetSiteShield(url: String) {
        siteShieldStore.clearOrigin(url)
        allowListModel.removeUrlFromAllowList(url)
        onSiteEngineSelected(url, null)
        currentTab?.reload()
    }

    fun activeSpace(): TabSpace = tabSpacesStore.activeSpace()

    fun spaces(): List<TabSpace> = tabSpacesStore.spaces()

    fun tabCountInSpace(spaceId: String): Int = tabSpacesStore.tabsInSpace(model.tabsList, spaceId).size

    fun onSpaceSelected(spaceId: String) {
        tabSpacesStore.setActiveSpace(spaceId)
        val spaceTabs = tabSpacesStore.tabsInSpace(model.tabsList, spaceId)
        view.updateTabs(spaceTabs.map { it.asViewState() })
        val target = spaceTabs.lastOrNull()
        if (target != null) {
            selectTab(model.selectTab(target.id), focusTab = false)
        } else {
            createNewTabAndSelect(homePageInitializer, shouldSelect = true)
        }
    }

    fun onCreateSpace(
        name: String,
        isVault: Boolean,
        accent: AccentPalette? = null,
        icon: String = "",
    ): TabSpace {
        val created = tabSpacesStore.createSpace(
            name = name,
            accent = accent,
            isVault = isVault,
            icon = icon,
        )
        onSpaceSelected(created.id)
        return created
    }

    fun onUpdateSpaceStyle(spaceId: String, accent: AccentPalette?, icon: String) {
        if (tabSpacesStore.updateSpaceStyle(spaceId, accent, icon)) {
            view.updateTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
        }
    }

    fun onRenameSpace(spaceId: String, newName: String) {
        if (tabSpacesStore.renameSpace(spaceId, newName)) {
            view.updateTabs(tabSpacesStore.tabsInSpace(model.tabsList).map { it.asViewState() })
        }
    }

    fun onDeleteSpace(spaceId: String) {
        if (tabSpacesStore.deleteSpace(spaceId)) {
            onSpaceSelected(tabSpacesStore.activeSpaceId())
        }
    }

    fun onMoveTabToSpace(tabId: Int, spaceId: String) {
        tabSpacesStore.assignTab(tabId, spaceId)
        val visible = tabSpacesStore.tabsInSpace(model.tabsList)
        view.updateTabs(visible.map { it.asViewState() })
        if (currentTab?.id == tabId && spaceId != tabSpacesStore.activeSpaceId()) {
            val replacement = visible.lastOrNull()
            if (replacement != null) {
                selectTab(model.selectTab(replacement.id), focusTab = false)
            } else {
                createNewTabAndSelect(homePageInitializer, shouldSelect = true)
            }
        }
    }

    fun onOfflineArchivesClick() {
        view?.showOfflineArchivesDialog()
    }

    /**
     * Call when the user clicks on a bookmark from the bookmark list at the provided [index].
     */
    fun onBookmarkClick(index: Int) {
        when (val bookmark = viewState.bookmarks.getOrNull(index) ?: return) {
            is Bookmark.Entry -> {
                currentTab?.loadUrl(bookmark.url)
                view?.closeBookmarkDrawer()
            }

            Bookmark.Folder.Root -> error("Cannot click on root folder")
            is Bookmark.Folder.Entry -> {
                currentFolder = bookmark
                refreshCurrentFolderBookmarks()
            }
        }
    }

    private fun refreshCurrentFolderBookmarks() {
        bookmarkRepository.bookmarksAndFolders(folder = currentFolder)
            .subscribeBookmarkRefresh(updateIsRootFolder = true)
    }

    private fun Completable.refreshBookmarks(
        reloadIfViewingBookmarks: Boolean = false,
        hapticSuccess: Boolean = false
    ) {
        andThen(bookmarkRepository.bookmarksAndFolders(folder = currentFolder))
            .subscribeBookmarkRefresh(
                reloadIfViewingBookmarks = reloadIfViewingBookmarks,
                hapticSuccess = hapticSuccess
            )
    }

    private fun Single<List<Bookmark>>.subscribeBookmarkRefresh(
        reloadIfViewingBookmarks: Boolean = false,
        hapticSuccess: Boolean = false,
        updateIsRootFolder: Boolean = false,
        isBookmarked: Boolean? = null
    ) {
        compositeDisposable += subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy { list ->
                if (hapticSuccess) {
                    hapticFeedback.success(HapticFeedbackController.Category.BOOKMARKS)
                }
                view?.updateState(
                    viewState.copy(
                        bookmarks = list,
                        isRootFolder = if (updateIsRootFolder) {
                            currentFolder == Bookmark.Folder.Root
                        } else {
                            viewState.isRootFolder
                        },
                        isBookmarked = isBookmarked ?: viewState.isBookmarked
                    )
                )
                if (reloadIfViewingBookmarks && currentTab?.url?.isBookmarkUrl() == true) {
                    reload()
                }
            }
    }

    private fun BookmarkRepository.bookmarksAndFolders(folder: Bookmark.Folder): Single<List<Bookmark>> =
        getBookmarksFromFolderSorted(
            folder = folder.title,
            sortOrder = userPreferences.bookmarkSortOrder
        )
            .concatWith(Single.defer {
                if (folder == Bookmark.Folder.Root) {
                    getFoldersSorted()
                } else {
                    Single.just(emptyList())
                }
            })
            .toList()
            .map(MutableList<List<Bookmark>>::flatten)

    /**
     * Call when the user long presses on a bookmark in the bookmark list at the provided [index].
     */
    fun onBookmarkLongClick(index: Int) {
        when (val item = viewState.bookmarks.getOrNull(index) ?: return) {
            is Bookmark.Entry -> view?.showBookmarkOptionsDialog(item)
            is Bookmark.Folder.Entry -> view?.showFolderOptionsDialog(item)
            Bookmark.Folder.Root -> Unit // Root is not clickable
        }
    }

    /**
     * Call when the user clicks on the page tools button.
     */
    fun onToolsClick() {
        val currentUrl = currentTab?.url ?: return
        view?.showToolsDialog(
            areAdsAllowed = allowListModel.isUrlAllowedAds(currentUrl),
            shouldShowAdBlockOption = !currentUrl.isSpecialUrl(),
            shouldShowElementPicker = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")
        )
    }

    fun onUserAgentMenuClick() {
        view?.showUserAgentDialog(userPreferences.userAgentChoice)
    }

    fun onUserAgentChoiceSelected(choice: Int) {
        userPreferences.userAgentChoice = choice.coerceIn(1, 5)
        if (userPreferences.userAgentChoice == 4) {
            view?.showCustomUserAgentDialog(userPreferences.userAgentString)
            return
        }
        applyAndReloadUserAgent()
    }

    fun onCustomUserAgentEntered(value: String) {
        val custom = value.trim()
        if (custom.isEmpty()) return
        userPreferences.userAgentString = custom
        userPreferences.userAgentChoice = 4
        applyAndReloadUserAgent()
    }

    private fun applyAndReloadUserAgent() {
        currentTab?.apply {
            applyUserAgentPreference()
            reload()
        }
    }

    private fun currentContentTheme(): Int =
        userPreferences.useTheme.toAntaresTheme(application)

    fun onPickElement() {
        currentTab?.pickElement()
    }

    /**
     * Call when the user chooses to toggle the desktop user agent on/off.
     */
    fun onToggleDesktopAgent() {
        currentTab?.toggleDesktopAgent()
        currentTab?.reload()
    }

    /**
     * Call when the user chooses to toggle ad blocking on/off for the current web page.
     */
    fun onToggleAdBlocking() {
        val currentUrl = currentTab?.url ?: return
        if (allowListModel.isUrlAllowedAds(currentUrl)) {
            allowListModel.removeUrlFromAllowList(currentUrl)
        } else {
            allowListModel.addUrlToAllowList(currentUrl)
        }
        currentTab?.reload()
    }

    /**
     * Call when the user clicks on the star icon to add a bookmark for the current page or remove
     * the existing one.
     */
    fun onStarClick() {
        val url = currentTab?.url ?: return
        val title = currentTab?.title.orEmpty()
        if (url.isSpecialUrl()) {
            return
        }
        compositeDisposable += bookmarkRepository.isBookmark(url)
            .flatMapMaybe {
                if (it) {
                    bookmarkRepository.deleteBookmark(
                        Bookmark.Entry(
                            url = url,
                            title = title,
                            position = 0,
                            folder = Bookmark.Folder.Root
                        )
                    ).toMaybe()
                } else {
                    Maybe.empty()
                }
            }
            .doOnComplete(::showAddBookmarkDialog)
            .flatMapSingle { bookmarkRepository.bookmarksAndFolders(folder = currentFolder) }
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy { list ->
                this.view?.updateState(viewState.copy(bookmarks = list))
            }
    }

    private fun showAddBookmarkDialog() {
        compositeDisposable += bookmarkRepository.getFolderNames()
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy {
                view?.showAddBookmarkDialog(
                    title = currentTab?.title.orEmpty(),
                    url = currentTab?.url.orEmpty(),
                    folders = it
                )
            }
    }

    /**
     * Persists the icon choice for a bookmark URL before the bookmark list refreshes.
     * A picked image becomes a custom override; otherwise the current tab favicon is
     * captured when the saved URL matches the open tab, and a reset clears any override.
     */
    private fun persistBookmarkIcon(url: String, icon: Bitmap?, clearIcon: Boolean): Completable =
        when {
            clearIcon -> faviconModel.clearCustomIcon(url)
            icon != null -> faviconModel.saveCustomIcon(icon, url)
            url == currentTab?.url ->
                currentTab?.favicon?.let { faviconModel.cacheFaviconForUrl(it, url) }
                    ?: Completable.complete()
            else -> Completable.complete()
        }

    /**
     * Call when the user confirms the details for adding a bookmark.
     *
     * @param title The title of the bookmark.
     * @param url The URL of the bookmark.
     * @param folder The name of the folder the bookmark is in.
     * @param icon A user-picked custom icon, or null to auto-capture the tab favicon.
     * @param clearIcon Whether a previously saved custom icon should be removed.
     */
    fun onBookmarkConfirmed(title: String, url: String, folder: String, icon: Bitmap?, clearIcon: Boolean) {
        persistBookmarkIcon(url, icon, clearIcon)
            .andThen(
                bookmarkRepository.addBookmarkIfNotExists(
                    Bookmark.Entry(
                        url = url,
                        title = title.ifBlank { url },
                        position = 0,
                        folder = folder.asFolder()
                    )
                )
            )
            .flatMap {
                bookmarkPageFactory.buildPage()
                    .onErrorReturnItem("")
                    .flatMap { bookmarkRepository.bookmarksAndFolders(folder = currentFolder) }
            }
            .subscribeBookmarkRefresh(
                reloadIfViewingBookmarks = true,
                hapticSuccess = true,
                isBookmarked = true
            )
    }

    /**
     * Call when the user confirms the details when editing a bookmark.
     *
     * @param title The title of the bookmark.
     * @param url The URL of the bookmark.
     * @param folder The name of the folder the bookmark is in.
     * @param icon A user-picked custom icon, or null to keep the current one.
     * @param clearIcon Whether a previously saved custom icon should be removed.
     */
    fun onBookmarkEditConfirmed(title: String, url: String, folder: String, icon: Bitmap?, clearIcon: Boolean) {
        persistBookmarkIcon(url, icon, clearIcon)
            .andThen(
                bookmarkRepository.editBookmark(
                    oldBookmark = Bookmark.Entry(
                        url = url,
                        title = "",
                        position = 0,
                        folder = Bookmark.Folder.Root
                    ),
                    newBookmark = Bookmark.Entry(
                        url = url,
                        title = title,
                        position = 0,
                        folder = folder.asFolder()
                    )
                )
            )
            .refreshBookmarks(reloadIfViewingBookmarks = true)
    }

    /**
     * Call when the user confirms a name change to an existing folder.
     *
     * @param oldTitle The previous title of the folder.
     * @param newTitle The new title of the folder.
     */
    fun onBookmarkFolderRenameConfirmed(oldTitle: String, newTitle: String) {
        bookmarkRepository.renameFolder(oldTitle, newTitle)
            .refreshBookmarks(reloadIfViewingBookmarks = true)
    }

    /**
     * Call when the user clicks on a menu [option] for the provided [bookmark].
     */
    fun onBookmarkOptionClick(
        bookmark: Bookmark.Entry,
        option: BrowserContract.BookmarkOptionEvent
    ) {
        when (option) {
            BrowserContract.BookmarkOptionEvent.NEW_TAB ->
                createNewTabAndSelect(UrlInitializer(bookmark.url), shouldSelect = true)

            BrowserContract.BookmarkOptionEvent.BACKGROUND_TAB ->
                createNewTabAndSelect(UrlInitializer(bookmark.url), shouldSelect = false)

            BrowserContract.BookmarkOptionEvent.INCOGNITO_TAB -> navigator.launchIncognito(bookmark.url)
            BrowserContract.BookmarkOptionEvent.SHARE ->
                navigator.sharePage(url = bookmark.url, title = bookmark.title)

            BrowserContract.BookmarkOptionEvent.COPY_LINK ->
                navigator.copyPageLink(bookmark.url)

            BrowserContract.BookmarkOptionEvent.REMOVE ->
                bookmarkRepository.deleteBookmark(bookmark)
                    .flatMap { bookmarkRepository.bookmarksAndFolders(folder = currentFolder) }
                    .subscribeBookmarkRefresh(
                        reloadIfViewingBookmarks = true,
                        hapticSuccess = true
                    )

            BrowserContract.BookmarkOptionEvent.EDIT ->
                compositeDisposable += bookmarkRepository.getFolderNames()
                    .subscribeOn(databaseScheduler)
                    .observeOn(mainScheduler)
                    .subscribeBy { folders ->
                        view?.showEditBookmarkDialog(
                            bookmark.title,
                            bookmark.url,
                            bookmark.folder.title,
                            folders
                        )
                    }

            BrowserContract.BookmarkOptionEvent.MOVE_UP -> moveBookmark(bookmark, -1)
            BrowserContract.BookmarkOptionEvent.MOVE_DOWN -> moveBookmark(bookmark, 1)
            BrowserContract.BookmarkOptionEvent.MOVE_TO_TOP -> moveBookmarkToEdge(bookmark, toTop = true)
            BrowserContract.BookmarkOptionEvent.MOVE_TO_BOTTOM -> moveBookmarkToEdge(bookmark, toTop = false)
        }
    }

    /**
     * Persists a drag-reordered bookmark list. Only [Bookmark.Entry] items carry
     * positions; folders keep their relative order at the end of the list.
     */
    fun onBookmarksReordered(orderedDisplayList: List<Bookmark>) {
        val orderedEntries = orderedDisplayList.filterIsInstance<Bookmark.Entry>()
        if (orderedEntries.size < 2) return
        persistManualOrder(orderedEntries)
    }

    private fun moveBookmark(bookmark: Bookmark.Entry, offset: Int) {
        val current = viewState.bookmarks.filterIsInstance<Bookmark.Entry>()
        val fromIndex = current.indexOfFirst { it.url == bookmark.url }
        if (fromIndex == -1) return
        val toIndex = (fromIndex + offset).coerceIn(0, current.size - 1)
        if (toIndex == fromIndex) return
        val reordered = current.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        persistManualOrder(reordered)
    }

    private fun moveBookmarkToEdge(bookmark: Bookmark.Entry, toTop: Boolean) {
        val current = viewState.bookmarks.filterIsInstance<Bookmark.Entry>()
        if (current.none { it.url == bookmark.url }) return
        val without = current.filterNot { it.url == bookmark.url }
        val reordered = if (toTop) listOf(bookmark) + without else without + bookmark
        persistManualOrder(reordered)
    }

    private fun persistManualOrder(orderedEntries: List<Bookmark.Entry>) {
        bookmarkRepository.updateBookmarkOrder(orderedEntries)
            .refreshBookmarks(hapticSuccess = true)
    }

    fun onCookieManager() {
        currentTab?.url
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?.let { view?.showCookieManager(it) }
    }

    fun onConsoleClick() {
        currentTab?.let { view?.showConsolePlusSheet(it.id) }
    }

    fun consoleTabs(): List<ConsoleBottomSheet.ConsoleHost.TabRef> {
        val selected = currentTab?.id
        return model.tabsList
            .sortedByDescending { it.id == selected }
            .map { tab ->
                ConsoleBottomSheet.ConsoleHost.TabRef(
                    tabId = tab.id,
                    engine = tab.engine,
                    label = tab.url.toConsoleLabel()
                )
            }
    }

    fun consoleStoreFor(tabId: Int): ConsoleStore? =
        model.tabsList.firstOrNull { it.id == tabId }?.consoleStore

    fun evaluateConsole(tabId: Int, code: String): Boolean =
        model.tabsList.firstOrNull { it.id == tabId }?.evaluateForConsole(code) ?: false

    fun currentWebViewForConsole(): android.webkit.WebView? =
        currentTab?.webViewForConsole()

    private fun String.toConsoleLabel(): String {
        if (isBlank()) return "Tab"
        return runCatching { java.net.URI(this).host?.removePrefix("www.") }.getOrNull()
            ?.takeIf(String::isNotBlank) ?: take(24)
    }

    fun onScreenshotClick() {
        captureScreenshot(attempt = 0)
    }

    fun onBrowserCoreSelected(core: BrowserCore) {
        if (!viewIsResumed) {
            // Debug Settings and the chooser are separate activities. Constructing and selecting
            // remote SurfaceViews while the browser window is covered races its surface/input
            // lifecycle and can leave the migrated tab black until another relaunch.
            pendingBrowserCoreSwitch = core
            return
        }
        applyBrowserCoreSelection(core)
    }

    /** True when browser chrome must be presented above Antares' remote SurfaceView window. */
    fun isUsingAntaresCore(): Boolean = browserCorePreferences.selectedCore == BrowserCore.ANTARES

    private fun applyBrowserCoreSelection(core: BrowserCore) {
        if (browserCorePreferences.forceSameEngine) {
            switchBrowserCore(core)
        } else {
            switchCurrentTabCore(core)
        }
    }

    private fun switchCurrentTabCore(core: BrowserCore) {
        val selectedIndex = currentTab?.let(model.tabsList::indexOf)?.takeIf { it >= 0 }
        if (selectedIndex == null) {
            model.setDefaultCore(core)
            return
        }
        compositeDisposable += model.switchTabCore(model.tabsList[selectedIndex].id, core)
            .observeOn(mainScheduler)
            .subscribeBy(
                onComplete = {
                    model.setDefaultCore(core)
                    val migrated = selectedIndex.let(model.tabsList::getOrNull)
                        ?: model.tabsList.lastOrNull()
                    migrated?.let {
                        selectTab(model.selectTab(it.id))
                        it.onHostResumed()
                    }
                },
                onError = { error ->
                    android.util.Log.e(
                        "BrowserCoreSwitch",
                        "Unable to switch current tab to $core",
                        error,
                    )
                    view?.showBrowserCoreSwitchFailed()
                },
            )
    }

    private fun switchBrowserCore(core: BrowserCore) {
        val selectedIndex = currentTab?.let(model.tabsList::indexOf)?.takeIf { it >= 0 }
        compositeDisposable += model.switchCore(core)
            .observeOn(mainScheduler)
            .subscribeBy(
                onComplete = {
                    val tab = selectedIndex?.let(model.tabsList::getOrNull) ?: model.tabsList.firstOrNull()
                    tab?.let {
                        selectTab(model.selectTab(it.id))
                        it.onHostResumed()
                    }
                },
                onError = { error ->
                    android.util.Log.e(
                        "BrowserCoreSwitch",
                        "Unable to switch browser core to $core",
                        error,
                    )
                    view?.showBrowserCoreSwitchFailed()
                },
            )
    }

    private fun captureScreenshot(attempt: Int) {
        currentTab?.captureVisiblePage()?.let { bitmap ->
            view?.showScreenshot(bitmap)
            return
        }
        if (attempt < MAX_SCREENSHOT_CAPTURE_RETRIES) {
            mainScheduler.scheduleDirect(
                { captureScreenshot(attempt + 1) },
                SCREENSHOT_CAPTURE_RETRY_DELAY_MS,
                TimeUnit.MILLISECONDS
            )
        } else {
            view?.showScreenshotCaptureFailed()
        }
    }

    /**
     * Call when the user clicks on a menu [option] for the provided [folder].
     */
    fun onFolderOptionClick(folder: Bookmark.Folder, option: BrowserContract.FolderOptionEvent) {
        when (option) {
            BrowserContract.FolderOptionEvent.RENAME -> view?.showEditFolderDialog(folder.title)
            BrowserContract.FolderOptionEvent.REMOVE -> {
                // Rebuild the bookmarks page in place when viewing bookmarks. Calling goBack()
                // here dropped the user on whatever page preceded the bookmarks overview (#59).
                bookmarkRepository.deleteFolder(folder.title)
                    .refreshBookmarks(reloadIfViewingBookmarks = true)
            }
        }
    }

    private fun runDbActionAndReloadIf(
        urlMatches: (String) -> Boolean,
        completable: Completable
    ) {
        compositeDisposable += completable
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy {
                if (currentTab?.url?.let(urlMatches) == true) {
                    reload()
                }
            }
    }

    /**
     * Call when the user clicks on a menu [option] for the provided [download] entry.
     */
    fun onDownloadOptionClick(
        download: DownloadEntry,
        option: BrowserContract.DownloadOptionEvent
    ) {
        when (option) {
            BrowserContract.DownloadOptionEvent.DELETE ->
                runDbActionAndReloadIf(
                    String::isDownloadsUrl,
                    downloadsRepository.deleteDownload(download.url).ignoreElement()
                )

            BrowserContract.DownloadOptionEvent.DELETE_ALL ->
                onClearAllDownloadsClick()
        }
    }

    /**
     * Call when the user clicks on a menu [option] for the provided [historyEntry].
     */
    fun onHistoryOptionClick(
        historyEntry: HistoryEntry,
        option: BrowserContract.HistoryOptionEvent
    ) {
        when (option) {
            BrowserContract.HistoryOptionEvent.NEW_TAB ->
                createNewTabAndSelect(UrlInitializer(historyEntry.url), shouldSelect = true)

            BrowserContract.HistoryOptionEvent.BACKGROUND_TAB ->
                createNewTabAndSelect(UrlInitializer(historyEntry.url), shouldSelect = false)

            BrowserContract.HistoryOptionEvent.INCOGNITO_TAB ->
                navigator.launchIncognito(historyEntry.url)

            BrowserContract.HistoryOptionEvent.SHARE ->
                navigator.sharePage(url = historyEntry.url, title = historyEntry.title)

            BrowserContract.HistoryOptionEvent.COPY_LINK -> navigator.copyPageLink(historyEntry.url)
            BrowserContract.HistoryOptionEvent.REMOVE ->
                runDbActionAndReloadIf(
                    String::isHistoryUrl,
                    historyRepository.deleteHistoryEntry(historyEntry.url)
                )
        }
    }

    fun onHistoryEntryRemove(url: String) {
        runDbActionAndReloadIf(
            String::isHistoryUrl,
            historyRepository.deleteHistoryEntry(url)
        )
    }

    fun onClearAllHistoryClick() {
        runDbActionAndReloadIf(
            String::isHistoryUrl,
            historyRepository.deleteHistory().andThen(historyPageFactory.deleteHistoryPage())
        )
    }

    fun onClearAllDownloadsClick() {
        runDbActionAndReloadIf(String::isDownloadsUrl, downloadsRepository.deleteAllDownloads())
    }

    fun onDownloadDecoyModeConfirmed() {
        runDbActionAndReloadIf(
            String::isDownloadsUrl,
            downloadsRepository.replaceWithDecoyDownloads(DecoyDownloadFactory.create(count = 8))
        )
    }

    fun onHistoryDecoyModeConfirmed(timeframe: DecoyTimeframe) {
        val now = System.currentTimeMillis()
        val startTime = when (timeframe) {
            DecoyTimeframe.FOUR_HOURS -> now - 4 * 60 * 60 * 1000L
            DecoyTimeframe.FORTY_EIGHT_HOURS -> now - 48 * 60 * 60 * 1000L
            DecoyTimeframe.ALL_TIME -> 0L
        }
        val entries = createDecoyHistoryEntries(startTime, now)
        runDbActionAndReloadIf(
            String::isHistoryUrl,
            historyRepository.replaceRecentHistory(startTime, entries)
                .andThen(historyPageFactory.deleteHistoryPage())
        )
    }

    /**
     * Call when the user clicks on the tab count button (or home button in desktop mode, or
     * incognito icon in incognito mode).
     */
    fun onTabCountViewClick(drawerIsOpen: Boolean? = null) {
        when (uiConfiguration.tabConfiguration) {
            TabConfiguration.DRAWER_SIDE -> view?.openTabDrawer()
            TabConfiguration.DRAWER_BOTTOM,
            TabConfiguration.ARCTURUS -> if (drawerIsOpen ?: isTabDrawerOpen) {
                view?.closeTabDrawer()
            } else {
                view?.openTabDrawer()
            }
            else -> currentTab?.loadFromInitializer(homePageInitializer)
        }
    }

    /**
     * Call when the user clicks on the tab menu located in the tab drawer.
     */
    fun onTabMenuClick() {
        currentTab?.let {
            view?.showCloseBrowserDialog(it.id)
        }
    }

    /**
     * Call when the user clicks on the bookmark menu (star or back arrow) located in the bookmark
     * drawer.
     */
    fun onBookmarkMenuClick() {
        if (currentFolder != Bookmark.Folder.Root) {
            currentFolder = Bookmark.Folder.Root
            refreshCurrentFolderBookmarks()
        }
    }

    /**
     * Call when the user long presses anywhere on the web page with the provided tab [id].
     */
    fun onPageLongPress(id: Int, longPress: LongPress) {
        val pageUrl = model.tabsList.find { it.id == id }?.url
        if (pageUrl?.isSpecialUrl() == true) {
            val url = longPress.targetUrl ?: return
            if (pageUrl.isBookmarkUrl()) {
                if (url.isBookmarkUrl()) {
                    val filename = requireNotNull(longPress.targetUrl.toUri().lastPathSegment) {
                        "Last segment should always exist for bookmark file"
                    }
                    val folderTitle = filename.substring(
                        0,
                        filename.length - BookmarkPageFactory.FILENAME.length - 1
                    )
                    view?.showFolderOptionsDialog(folderTitle.asFolder())
                } else {
                    compositeDisposable += bookmarkRepository.findBookmarkForUrl(url)
                        .subscribeOn(databaseScheduler)
                        .observeOn(mainScheduler)
                        .subscribeBy {
                            view?.showBookmarkOptionsDialog(it)
                        }
                }
            } else if (pageUrl.isDownloadsUrl()) {
                compositeDisposable += downloadsRepository.findDownloadForUrl(url)
                    .subscribeOn(databaseScheduler)
                    .observeOn(mainScheduler)
                    .subscribeBy {
                        view?.showDownloadOptionsDialog(it)
                    }
            } else if (pageUrl.isHistoryUrl()) {
                compositeDisposable += historyRepository.findHistoryEntriesContaining(url)
                    .subscribeOn(databaseScheduler)
                    .observeOn(mainScheduler)
                    .subscribeBy { entries ->
                        entries.firstOrNull()?.let {
                            view?.showHistoryOptionsDialog(it)
                        } ?: view?.showHistoryOptionsDialog(HistoryEntry(url = url, title = ""))
                    }

            }
        } else {
            when (longPress.hitCategory) {
                LongPress.Category.IMAGE -> view?.showImageLongPressDialog(longPress)
                LongPress.Category.LINK -> view?.showLinkLongPressDialog(longPress)
                LongPress.Category.UNKNOWN -> Unit // Do nothing
            }
        }
    }

    /**
     * Call when the user selects an option from the close browser menu that can be invoked by long
     * pressing on individual tabs.
     */
    fun onCloseBrowserEvent(id: Int, closeTabEvent: BrowserContract.CloseTabEvent) {
        when (closeTabEvent) {
            BrowserContract.CloseTabEvent.CLOSE_CURRENT ->
                onTabClose(tabListState.tabIndexForId(id))

            BrowserContract.CloseTabEvent.CLOSE_OTHERS -> model.tabsList
                .filter { it.id != id }
                .toObservable()
                .flatMapCompletable { model.deleteTab(it.id) }
                .subscribeOn(mainScheduler)
                .subscribe()

            BrowserContract.CloseTabEvent.CLOSE_ALL ->
                compositeDisposable += model.deleteAllTabs().subscribeOn(mainScheduler)
                    .subscribeBy(onComplete = navigator::closeBrowser)
        }
    }

    /**
     * Call when the user long presses on a link within the web page and selects what they want to
     * do with that link.
     */
    fun onLinkLongPressEvent(
        longPress: LongPress,
        linkLongPressEvent: BrowserContract.LinkLongPressEvent
    ) {
        val action = when (linkLongPressEvent) {
            BrowserContract.LinkLongPressEvent.NEW_TAB -> TargetUrlAction.NEW_TAB
            BrowserContract.LinkLongPressEvent.BACKGROUND_TAB -> TargetUrlAction.BACKGROUND_TAB
            BrowserContract.LinkLongPressEvent.INCOGNITO_TAB -> TargetUrlAction.INCOGNITO_TAB
            BrowserContract.LinkLongPressEvent.SHARE -> TargetUrlAction.SHARE
            BrowserContract.LinkLongPressEvent.COPY_LINK -> TargetUrlAction.COPY_LINK
            BrowserContract.LinkLongPressEvent.COPY_CLEAN_LINK -> {
                val targetUrl = longPress.targetUrl ?: return
                val clean = PrivacyUrlGuard.stripTrackingParams(targetUrl)
                if (clean.strippedCount > 0) {
                    privacyStatsStore.recordParamsStripped(clean.strippedCount)
                }
                navigator.copyPageLink(clean.url)
                return
            }
            BrowserContract.LinkLongPressEvent.SPLIT_PANE -> {
                val targetUrl = longPress.targetUrl ?: return
                view?.openInSplitPane(targetUrl)
                return
            }
        }
        handleTargetUrlAction(longPress, action)
    }

    /**
     * Call when the user long presses on an image within the web page and selects what they want to
     * do with that image.
     */
    fun onImageLongPressEvent(
        longPress: LongPress,
        imageLongPressEvent: BrowserContract.ImageLongPressEvent
    ) {
        val action = when (imageLongPressEvent) {
            BrowserContract.ImageLongPressEvent.NEW_TAB -> TargetUrlAction.NEW_TAB
            BrowserContract.ImageLongPressEvent.BACKGROUND_TAB -> TargetUrlAction.BACKGROUND_TAB
            BrowserContract.ImageLongPressEvent.INCOGNITO_TAB -> TargetUrlAction.INCOGNITO_TAB
            BrowserContract.ImageLongPressEvent.SHARE -> TargetUrlAction.SHARE
            BrowserContract.ImageLongPressEvent.COPY_LINK -> TargetUrlAction.COPY_LINK
            BrowserContract.ImageLongPressEvent.DOWNLOAD -> {
                navigator.download(
                    PendingDownload(
                        url = longPress.hitUrl.orEmpty(),
                        userAgent = null,
                        contentDisposition = "attachment",
                        mimeType = null,
                        contentLength = 0,
                        origin = currentTab?.url
                    )
                )
                return
            }
        }
        handleTargetUrlAction(longPress, action)
    }

    private fun handleTargetUrlAction(longPress: LongPress, action: TargetUrlAction) {
        val targetUrl = longPress.targetUrl ?: return
        when (action) {
            TargetUrlAction.NEW_TAB -> createNewTabAndSelect(UrlInitializer(targetUrl), shouldSelect = true)
            TargetUrlAction.BACKGROUND_TAB -> createNewTabAndSelect(UrlInitializer(targetUrl), shouldSelect = false)
            TargetUrlAction.INCOGNITO_TAB -> navigator.launchIncognito(targetUrl)
            TargetUrlAction.SHARE -> navigator.sharePage(url = targetUrl, title = null)
            TargetUrlAction.COPY_LINK -> navigator.copyPageLink(targetUrl)
        }
    }

    private enum class TargetUrlAction {
        NEW_TAB,
        BACKGROUND_TAB,
        INCOGNITO_TAB,
        SHARE,
        COPY_LINK
    }

    /**
     * Call when the user has selected a file from the file chooser to upload.
     */
    fun onFileChooserResult(activityResult: ActivityResult) {
        val requestOwner = pendingFileChooserTab ?: currentTab
        pendingFileChooserTab = null
        requestOwner?.handleFileChooserResult(activityResult)
    }

    /**
     * Call when the user clicks on the QR button.
     */
    fun onQrButtonClick() {
        view?.launchQrScanner()
    }

    /**
     * Call when the user long presses on the QR button.
     */
    fun onQrButtonLongClick() {
        currentTab?.url?.takeIf { !it.isSpecialUrl() }?.let(navigator::showQrCode)
    }

    fun onVaultButtonClick() {
        val tab = currentTab
        if (tab == null) {
            view?.showVaultSaveFailed()
            return
        }
        val url = tab.url
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            view?.showVaultSaveFailed()
            return
        }
        compositeDisposable += vaultRepository.savePage(url, tab.title)
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribe(
                { view?.showVaultSaved() },
                { view?.showVaultSaveFailed() }
            )
    }

    fun onVaultButtonLongClick() {
        view?.openVault()
    }

    private fun createDecoyHistoryEntries(startTime: Long, endTime: Long): List<HistoryEntry> = buildList {
        val random = Random(System.currentTimeMillis())
        var visitedAt = startTime + random.nextLong(4 * 60 * 1000L, 14 * 60 * 1000L)
        val windowHours = (endTime - startTime) / (60 * 60 * 1000L)
        val maxJourneys = when {
            windowHours <= 4 -> DECOY_JOURNEYS.shuffled(random).take(random.nextInt(2, 4))
            windowHours <= 48 -> DECOY_JOURNEYS.shuffled(random) + DECOY_JOURNEYS.shuffled(random)
            else -> {
                // All time: cycle through journeys enough to fill the window
                val repeats = 6
                (1..repeats).flatMap { DECOY_JOURNEYS.shuffled(random) }
            }
        }

        for (journey in maxJourneys) {
            for (step in journey.steps) {
                if (visitedAt >= endTime) {
                    return@buildList
                }
                add(
                    HistoryEntry(
                        url = step.url,
                        title = step.title,
                        lastTimeVisited = visitedAt
                    )
                )
                visitedAt += random.nextLong(step.minDelayMinutes, step.maxDelayMinutes + 1) * 60 * 1000L
            }
            visitedAt += random.nextLong(12, 35) * 60 * 1000L
        }
    }

    private data class DecoyStep(
        val title: String,
        val url: String,
        val minDelayMinutes: Long = 4,
        val maxDelayMinutes: Long = 18
    )

    private data class DecoyJourney(
        val steps: List<DecoyStep>
    )

    private fun parseDuckDuckGoResultUrls(html: String): List<String> =
        Jsoup.parse(html)
            .select("a.result__a[href], a.result-link[href], a[data-testid=result-title-a][href]")
            .mapNotNull { element -> normalizeDuckDuckGoResultUrl(element.attr("href")) }
            .distinct()
            .take(MAX_LUCKY_RESULTS)

    private fun duckDuckGoLuckySearchUrl(query: String): String =
        "$DUCKDUCKGO_SEARCH${URLEncoder.encode("\\$query", "UTF-8")}"

    private fun normalizeDuckDuckGoResultUrl(rawHref: String): String? {
        val href = when {
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "https://duckduckgo.com$rawHref"
            else -> rawHref
        }
        val uri = href.toUri()
        val redirectedUrl = uri.getQueryParameter("uddg")
        val decodedUrl = redirectedUrl?.let { URLDecoder.decode(it, "UTF-8") } ?: href
        return decodedUrl.takeIf {
            (it.startsWith("http://") || it.startsWith("https://")) &&
                !it.contains("duckduckgo.com/y.js") &&
                !it.contains("duckduckgo.com/html")
        }
    }

    private fun BrowserContract.View?.updateState(state: BrowserViewState) {
        viewState = state
        this?.renderState(viewState)
    }

    private fun BrowserContract.View?.updateTabs(tabs: List<TabViewState>) {
        tabListState = tabs
        this?.renderTabs(tabListState)
    }

    companion object {
        private const val MAX_SCREENSHOT_CAPTURE_RETRIES = 3
        private const val SCREENSHOT_CAPTURE_RETRY_DELAY_MS = 120L
        private const val TAG = "BrowserPresenter"
        private const val DUCKDUCKGO_HTML_SEARCH = "https://html.duckduckgo.com/html/?q="
        private const val DUCKDUCKGO_SEARCH = "https://duckduckgo.com/?q="
        private const val DEFAULT_LUCKY_QUERY = "interesting websites"
        private const val LUCKY_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        private const val MAX_LUCKY_RESULTS = 20
        private val ALT_TAB_COMBOS = listOf(
            KeyCombo.ALT_0, KeyCombo.ALT_1, KeyCombo.ALT_2, KeyCombo.ALT_3, KeyCombo.ALT_4,
            KeyCombo.ALT_5, KeyCombo.ALT_6, KeyCombo.ALT_7, KeyCombo.ALT_8, KeyCombo.ALT_9
        )
        private fun searchUrl(engine: String, query: String): String {
            val encoded = URLEncoder.encode(query, "UTF-8")
            return when (engine) {
                "amazon" -> "https://www.amazon.com/s?k=$encoded"
                "reddit" -> "https://www.reddit.com/search/?q=$encoded"
                "youtube" -> "https://www.youtube.com/results?search_query=$encoded"
                else -> "https://www.google.com/search?q=$encoded"
            }
        }

        private val DECOY_JOURNEYS = listOf(
            DecoyJourney(
                listOf(
                    DecoyStep("best compact desk lamp 2026 - Google Search", searchUrl("google", "best compact desk lamp 2026"), 5, 11),
                    DecoyStep("compact desk lamp dimmable - Amazon.com", searchUrl("amazon", "compact desk lamp dimmable"), 7, 16),
                    DecoyStep("Reddit - compact desk lamp recommendations", searchUrl("reddit", "compact desk lamp recommendations"), 6, 14),
                    DecoyStep("compact desk lamp review - YouTube", searchUrl("youtube", "compact desk lamp review"), 9, 22)
                )
            ),
            DecoyJourney(
                listOf(
                    DecoyStep("easy weeknight rice bowl ideas - Google Search", searchUrl("google", "easy weeknight rice bowl ideas"), 4, 12),
                    DecoyStep("rice cooker recipes - YouTube", searchUrl("youtube", "rice cooker recipes"), 8, 18),
                    DecoyStep("Reddit - meal prep rice bowl ideas", searchUrl("reddit", "meal prep rice bowl ideas"), 5, 13),
                    DecoyStep("bento lunch containers - Amazon.com", searchUrl("amazon", "bento lunch containers"), 10, 24)
                )
            ),
            DecoyJourney(
                listOf(
                    DecoyStep("android privacy settings checklist - Google Search", searchUrl("google", "android privacy settings checklist"), 6, 14),
                    DecoyStep("Reddit - android privacy settings", searchUrl("reddit", "android privacy settings"), 8, 16),
                    DecoyStep("android privacy settings explained - YouTube", searchUrl("youtube", "android privacy settings explained"), 7, 18),
                    DecoyStep("privacy screen protector phone - Amazon.com", searchUrl("amazon", "privacy screen protector phone"), 9, 20)
                )
            ),
            DecoyJourney(
                listOf(
                    DecoyStep("best walking shoes for city travel - Google Search", searchUrl("google", "best walking shoes for city travel"), 5, 12),
                    DecoyStep("Reddit - comfortable walking shoes travel", searchUrl("reddit", "comfortable walking shoes travel"), 7, 17),
                    DecoyStep("walking shoes comparison - YouTube", searchUrl("youtube", "walking shoes comparison"), 8, 19),
                    DecoyStep("walking shoes men women - Amazon.com", searchUrl("amazon", "walking shoes"), 10, 23)
                )
            ),
            DecoyJourney(
                listOf(
                    DecoyStep("usb c hub for laptop reviews - Google Search", searchUrl("google", "usb c hub for laptop reviews"), 4, 11),
                    DecoyStep("usb c hub 4k hdmi - Amazon.com", searchUrl("amazon", "usb c hub 4k hdmi"), 6, 15),
                    DecoyStep("Reddit - usb c hub recommendations", searchUrl("reddit", "usb c hub recommendations"), 7, 18),
                    DecoyStep("usb c hub review 2026 - YouTube", searchUrl("youtube", "usb c hub review 2026"), 8, 21)
                )
            )
        )
    }
}
