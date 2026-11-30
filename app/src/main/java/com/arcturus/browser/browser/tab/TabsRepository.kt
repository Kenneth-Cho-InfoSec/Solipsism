package com.arcturus.browser.browser.tab

import com.arcturus.browser.constant.SCHEME_ANTARES_HOMEPAGE

import com.arcturus.browser.browser.BrowserContract
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.di.InitialUrls
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.tab.bundle.BundleStore
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.engine.BrowserCorePreferences
import com.arcturus.browser.utils.isFileUrl
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import android.view.View
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.PublishSubject
import javax.inject.Inject

/**
 * The repository for tabs that implements the [BrowserContract.Model] interface. Manages the state
 * of the tabs list and adding new tabs to it or removing tabs from it.
 */
class TabsRepository @Inject constructor(
    private val webViewFactory: WebViewFactory,
    private val tabPager: TabPager,
    @DiskScheduler private val diskScheduler: Scheduler,
    @MainScheduler private val mainScheduler: Scheduler,
    private val bundleStore: BundleStore,
    private val recentTabModel: RecentTabModel,
    private val tabFactory: TabFactory,
    private val antaresTabAdapterFactory: AntaresTabAdapter.Factory,
    private val browserCorePreferences: BrowserCorePreferences,
    private val userPreferences: UserPreferences,
    private val homePageInitializer: HomePageInitializer,
    @InitialUrls private val initialUrls: List<String>,
    private val permissionInitializerFactory: PermissionInitializer.Factory,
    private val tabContentHostFactory: TabContentHost.Factory,
    private val siteShieldStore: SiteShieldStore,
    private val tabSpacesStore: TabSpacesStore,
) : BrowserContract.Model {

    private var isInitialized = BehaviorSubject.createDefault(false)
    private var activeCore = browserCorePreferences.selectedCore
    private var selectedTab: TabModel? = null
    private val tabsListObservable = PublishSubject.create<List<TabModel>>()

    private fun afterInitialization(): Single<Boolean> =
        isInitialized.filter { it }.firstOrError()

    override fun deleteTab(id: Int): Completable = Completable.fromAction {
        if (selectedTab?.id == id) {
            tabPager.clearTab()
        }
        val tab = tabsList.forId(id)
        recentTabModel.addClosedTab(tab.freeze())
        // Detach the tab view before destroying it. WebView.destroy() must run after the
        // view leaves its parent, otherwise the native surface and compositor resources leak
        // and tab memory is retained after close.
        tabPager.removeTab(id)
        tab.destroy()
        tabSpacesStore.removeTab(id)
        tabsList = tabsList - tab
    }.doOnComplete {
        tabsListObservable.onNext(tabsList)
    }.subscribeOn(mainScheduler)

    override fun deleteAllTabs(): Completable =
        afterInitialization().flatMapCompletable {
            Completable.fromAction {
                tabPager.clearTab()

                tabsList.forEach {
                    tabSpacesStore.removeTab(it.id)
                    it.destroy()
                }
                tabsList = emptyList()
                tabPager.replaceTabs(emptyMap())
            }
        }.doOnComplete {
            tabsListObservable.onNext(tabsList)
        }.subscribeOn(mainScheduler)

    override fun createTab(
        tabInitializer: TabInitializer,
        tabType: TabModel.Type
    ): Single<TabModel> = afterInitialization()
        .flatMap { createTabUnsafe(tabInitializer, tabType) }
        .subscribeOn(mainScheduler)

    /**
     * Creates a tab without waiting for the browser to be initialized.
     */
    private data class ConstructedTab(
        val view: Lazy<View>,
        val model: TabModel,
    )

    private data class CoreReplacement(
        val oldId: Int,
        val constructed: ConstructedTab,
    )

    private fun constructTabForCore(
        tabInitializer: TabInitializer,
        tabType: TabModel.Type,
        core: BrowserCore,
    ): Single<ConstructedTab> = if (core == BrowserCore.ANTARES) {
        Single.fromCallable {
            val tab = antaresTabAdapterFactory.create(tabInitializer, tabType)
            ConstructedTab(
                lazyOf(tabContentHostFactory.create(tab, lazyOf(tab.engineView))),
                tab,
            )
        }
    } else {
        Single.fromCallable(webViewFactory::createWebView)
            .flatMap { webViewLazy ->
                tabFactory.constructTab(tabInitializer, webViewLazy, tabType)
                    .map { tab ->
                        ConstructedTab(
                            lazyOf(tabContentHostFactory.create(tab, webViewLazy)),
                            tab,
                        )
                    }
            }
    }

    private fun createTabUnsafe(
        tabInitializer: TabInitializer,
        tabType: TabModel.Type
    ): Single<TabModel> {
        val requestedCore = when {
            browserCorePreferences.forceSameEngine -> activeCore
            else -> tabInitializer.savedCore()
                ?: tabInitializer.initialUrl()
                    ?.let { siteShieldStore.engineFor(it, activeCore) }
                ?: activeCore
        }
        return constructTabForCore(
            tabInitializer,
            tabType,
            requestedCore,
        )
            .doOnSuccess { constructed ->
                tabPager.addTab(constructed.model.id, constructed.view)
                val preservedSpace = (tabInitializer as? BundleInitializer)?.bundle
                    ?.getString(TabStateKeys.SPACE_ID)
                if (!preservedSpace.isNullOrBlank()) {
                    tabSpacesStore.assignTab(constructed.model.id, preservedSpace)
                } else if (tabSpacesStore.spaceForTab(constructed.model.id) == TabSpacesStore.DEFAULT_SPACE_ID) {
                    tabSpacesStore.assignTab(constructed.model.id, tabSpacesStore.activeSpaceId())
                }
            }
            .map(ConstructedTab::model)
            .doOnSuccess {
                val selectedIndex = selectedTab?.let(tabsList::indexOf)
                tabsList = if (selectedIndex == null || selectedIndex < 0) {
                    tabsList + it
                } else {
                    tabsList.toMutableList().apply { add(selectedIndex + 1, it) }
                }
                tabsListObservable.onNext(tabsList)
            }
            .subscribeOn(mainScheduler)
    }

    private fun TabInitializer.initialUrl(): String? = when (this) {
        is UrlInitializer -> url
        is EngineMigrationInitializer -> url
        is BundleInitializer -> bundle.getString(TabStateKeys.ENGINE_URL)
        else -> null
    }

    /** Engine a previously frozen tab was using, when the user allowed mixed engines. */
    private fun TabInitializer.savedCore(): BrowserCore? = (this as? BundleInitializer)?.bundle
        ?.getString(TabStateKeys.ENGINE_CORE)
        ?.let { runCatching { BrowserCore.valueOf(it) }.getOrNull() }

    override fun reopenTab(): Maybe<TabModel> = Maybe.fromCallable(recentTabModel::lastClosed)
        .flatMapSingle { createTab(BundleInitializer(it)) }
        .subscribeOn(mainScheduler)

    override fun selectTab(id: Int): TabModel {
        val selected = tabsList.forId(id)
        selectedTab = selected
        tabPager.selectTab(id)

        return selected
    }

    override var tabsList = emptyList<TabModel>()
        private set

    override fun tabsListChanges(): Observable<List<TabModel>> = tabsListObservable.hide()

    override fun initializeTabs(): Maybe<List<TabModel>> =
        Single.fromCallable(bundleStore::retrieve)
            .subscribeOn(diskScheduler)
            .observeOn(mainScheduler)
            .flatMapObservable { Observable.fromIterable(it) }
            .flatMapSingle { createTabUnsafe(it, tabType = TabModel.Type.NORMAL) }
            .toList()
            .flatMapObservable { restored ->
                // Skip launch URLs that were already restored. The task's base
                // intent survives process death (sticky external VIEW intent),
                // so without this every restart re-adds the same tabs and the
                // count grows on each resume/wake (#50).
                val restoredUrls = restored.mapTo(mutableSetOf()) { it.url }
                Observable.fromIterable(initialUrls)
                    .filter { url -> restoredUrls.add(url) }
                    .map { url ->
                        if (url.isFileUrl()) permissionInitializerFactory.create(url) else UrlInitializer(url)
                    }
                    .flatMapSingle { createTabUnsafe(it, tabType = TabModel.Type.EPHEMERAL) }
                    .startWithIterable(restored)
            }
            .toList()
            .filter(List<TabModel>::isNotEmpty)
            .doAfterTerminate {
                isInitialized.onNext(true)
            }

    override fun markAllNonEphemeral() {
        tabsList.forEach { it.tabType = TabModel.Type.NORMAL }
    }

    override fun freeze() {
        if (userPreferences.restoreLostTabsEnabled) {
            bundleStore.save(tabsList)
        }
    }

    override fun clean() {
        bundleStore.deleteAll()
    }

    override fun switchCore(core: BrowserCore): Completable = afterInitialization()
        .flatMapCompletable {
            val previousTabs = tabsList
            val tabsToMigrate = previousTabs.filter { it.engine != core }
            if (tabsToMigrate.isEmpty()) {
                browserCorePreferences.selectedCore = core
                activeCore = core
                return@flatMapCompletable Completable.complete()
            }

            val selectedIndex = selectedTab?.let(previousTabs::indexOf)?.takeIf { it >= 0 }
            val selectedOldId = selectedTab?.id
            val prepared = mutableListOf<CoreReplacement>()
            Observable.fromIterable(tabsToMigrate)
                .concatMapSingle { oldTab ->
                    constructTabForCore(
                        migrationInitializer(oldTab, core),
                        oldTab.tabType,
                        core,
                    ).map { CoreReplacement(oldTab.id, it) }
                }
                .doOnNext(prepared::add)
                .toList()
                .flatMapCompletable { replacements ->
                    Completable.fromAction {
                        val replacementByOldId = replacements.associateBy(CoreReplacement::oldId)
                        val selectedWasMigrated = selectedOldId != null &&
                            replacementByOldId.containsKey(selectedOldId)
                        if (selectedWasMigrated) tabPager.clearTab()

                        replacements.forEach { replacement ->
                            val newTab = replacement.constructed
                            tabPager.addTab(newTab.model.id, newTab.view)
                            val spaceId = tabSpacesStore.spaceForTab(replacement.oldId)
                            tabPager.removeTab(replacement.oldId)
                            tabSpacesStore.assignTab(newTab.model.id, spaceId)
                            tabSpacesStore.removeTab(replacement.oldId)
                        }

                        browserCorePreferences.selectedCore = core
                        activeCore = core
                        val replacementModels = replacementByOldId.mapValues { it.value.constructed.model }
                        tabsList = previousTabs.map { replacementModels[it.id] ?: it }
                        selectedTab = selectedIndex?.let(tabsList::getOrNull) ?: tabsList.firstOrNull()
                        selectedTab?.let {
                            tabPager.selectTab(it.id)
                            it.isForeground = true
                        }
                        tabsToMigrate.forEach(TabModel::destroy)
                        tabsListObservable.onNext(tabsList)
                    }
                }
                .doOnError { prepared.forEach { it.constructed.model.destroy() } }
        }
        .subscribeOn(mainScheduler)

    override fun setDefaultCore(core: BrowserCore) {
        browserCorePreferences.selectedCore = core
        activeCore = core
    }

    override fun switchTabCore(id: Int, targetCore: BrowserCore): Completable = afterInitialization()
        .flatMapCompletable {
            val oldTab = tabsList.find { it.id == id }
                ?: return@flatMapCompletable Completable.complete()
            if (oldTab.engine == targetCore) return@flatMapCompletable Completable.complete()
            val spaceId = tabSpacesStore.spaceForTab(oldTab.id)
            constructTabForCore(
                migrationInitializer(oldTab, targetCore),
                oldTab.tabType,
                targetCore,
            ).flatMapCompletable { replacement ->
                Completable.fromAction {
                    tabPager.addTab(replacement.model.id, replacement.view)
                    if (selectedTab?.id == id) {
                        tabPager.clearTab()
                        selectedTab = replacement.model
                        tabPager.selectTab(replacement.model.id)
                        replacement.model.isForeground = true
                    }
                    tabPager.removeTab(id)
                    oldTab.destroy()
                    tabsList = tabsList.map { if (it.id == id) replacement.model else it }
                    tabSpacesStore.assignTab(replacement.model.id, spaceId)
                    tabSpacesStore.removeTab(id)
                    tabsListObservable.onNext(tabsList)
                }
            }
        }
        .subscribeOn(mainScheduler)

    private fun List<TabModel>.forId(id: Int): TabModel = requireNotNull(find { it.id == id })

    private fun migrationInitializer(tab: TabModel, targetCore: BrowserCore): TabInitializer =
        if (tab.contentKind == TabContentKind.NATIVE_HOMEPAGE ||
            (targetCore == BrowserCore.WEBVIEW && tab.url == SCHEME_ANTARES_HOMEPAGE) ||
            // Blank tabs (interrupted loads, crashed state) cannot migrate to a visible page;
            // fall back to homepage rather than a permanently blank tab with no URL.
            tab.url.isBlank()
        ) {
            homePageInitializer
        } else {
            EngineMigrationInitializer(tab.url, tab.title, tab.contentKind)
        }
}
