package com.arcturus.browser.browser.di

import com.arcturus.browser.R
import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.adblock.PreferenceAwareAdBlocker
import com.arcturus.browser.browser.BrowserContract
import com.arcturus.browser.browser.data.CookieAdministrator
import com.arcturus.browser.browser.data.DefaultCookieAdministrator
import com.arcturus.browser.browser.history.DefaultHistoryRecord
import com.arcturus.browser.browser.history.HistoryRecord
import com.arcturus.browser.browser.history.NoOpHistoryRecord
import com.arcturus.browser.browser.image.IconFreeze
import com.arcturus.browser.browser.notification.DefaultTabCountNotifier
import com.arcturus.browser.browser.notification.IncognitoTabCountNotifier
import com.arcturus.browser.browser.notification.TabCountNotifier
import com.arcturus.browser.browser.search.IntentExtractor
import com.arcturus.browser.browser.engine.OnboardingStarterTabs
import com.arcturus.browser.browser.tab.DefaultUserAgent
import com.arcturus.browser.browser.tab.bundle.BundleStore
import com.arcturus.browser.browser.tab.bundle.DefaultBundleStore
import com.arcturus.browser.browser.tab.bundle.IncognitoBundleStore
import com.arcturus.browser.browser.ui.BookmarkConfiguration
import com.arcturus.browser.browser.ui.TabConfiguration
import com.arcturus.browser.browser.ui.UiConfiguration
import com.arcturus.browser.extensions.drawable
import com.arcturus.browser.utils.IntentUtils
import com.arcturus.browser.utils.NavigationSecurity
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.WebSettings
import androidx.core.graphics.drawable.toBitmap
import dagger.Module
import dagger.Provides

/**
 * Constructs dependencies for the browser scope.
 */
@Module
class Browser2Module {

    @Provides
    fun providesAdBlocker(
        preferenceAwareAdBlocker: PreferenceAwareAdBlocker,
    ): AdBlocker = preferenceAwareAdBlocker

    @Provides
    @InitialUrls
    fun providesInitialUrls(
        @InitialIntent initialIntent: Intent?,
        intentExtractor: IntentExtractor,
    ): List<String> {
        val starterUrls = initialIntent
            ?.getStringArrayListExtra(OnboardingStarterTabs.EXTRA_URLS)
            ?.mapNotNull(NavigationSecurity::sanitizeUserInput)
            ?.filter(NavigationSecurity::isAllowedFromExternalIntent)
            .orEmpty()
        // The external VIEW URL is authoritative and must not be dropped when
        // starter tabs are present (previously `if (starterUrls.isNotEmpty())
        // return starterUrls` lost the requested URL and the shared Antares
        // renderer ended up navigating site -> google starter).
        val intentUrl =
            (intentExtractor.extractUrlFromIntent(initialIntent) as? BrowserContract.Action.LoadUrl)?.url
        return (listOfNotNull(intentUrl) + starterUrls).distinct()
    }

    // Construct the activity-scoped helper here so URL handling shares the browser activity.
    @Provides
    fun providesIntentUtils(activity: Activity): IntentUtils = IntentUtils(activity)

    @Provides
    fun providesUiConfiguration(): UiConfiguration = UiConfiguration(
        tabConfiguration = TabConfiguration.ARCTURUS,
        bookmarkConfiguration = BookmarkConfiguration.RIGHT
    )

    @DefaultUserAgent
    @Provides
    fun providesDefaultUserAgent(application: Application): String =
        WebSettings.getDefaultUserAgent(application)


    @Provides
    fun providesHistoryRecord(
        @IncognitoMode incognitoMode: Boolean,
        defaultHistoryRecord: DefaultHistoryRecord
    ): HistoryRecord = if (incognitoMode) {
        NoOpHistoryRecord
    } else {
        defaultHistoryRecord
    }

    @Provides
    fun providesCookieAdministrator(
        @IncognitoMode incognitoMode: Boolean,
        defaultCookieAdministrator: DefaultCookieAdministrator,
        incognitoCookieAdministrator: DefaultCookieAdministrator
    ): CookieAdministrator = if (incognitoMode) {
        incognitoCookieAdministrator
    } else {
        defaultCookieAdministrator
    }

    @Provides
    fun providesTabCountNotifier(
        @IncognitoMode incognitoMode: Boolean,
        incognitoTabCountNotifier: IncognitoTabCountNotifier
    ): TabCountNotifier = if (incognitoMode) {
        incognitoTabCountNotifier
    } else {
        DefaultTabCountNotifier
    }

    @Provides
    fun providesBundleStore(
        @IncognitoMode incognitoMode: Boolean,
        defaultBundleStore: DefaultBundleStore
    ): BundleStore = if (incognitoMode) {
        IncognitoBundleStore
    } else {
        defaultBundleStore
    }

    @IconFreeze
    @Provides
    fun providesFrozenIcon(activity: Activity): Bitmap =
        activity.drawable(R.drawable.ic_frozen).toBitmap()

}
