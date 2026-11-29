package com.arcturus.browser.browser.di

import com.arcturus.browser.browser.BrowserContract
import com.arcturus.browser.browser.BrowserNavigator
import com.arcturus.browser.browser.cleanup.DelegatingExitCleanup
import com.arcturus.browser.browser.cleanup.ExitCleanup
import com.arcturus.browser.browser.image.FaviconImageLoader
import com.arcturus.browser.browser.image.ImageLoader
import com.arcturus.browser.browser.tab.TabsRepository
import com.arcturus.browser.browser.theme.DefaultThemeProvider
import com.arcturus.browser.browser.theme.ThemeProvider
import android.app.Activity
import androidx.fragment.app.FragmentActivity
import dagger.Binds
import dagger.Module

/**
 * Binds implementations to interfaces for the browser scope.
 */
@Module
interface Browser2BindsModule {

    @Binds
    fun bindsActivity(fragmentActivity: FragmentActivity): Activity

    @Binds
    fun bindsBrowserModel(tabsRepository: TabsRepository): BrowserContract.Model

    @Binds
    fun bindsFaviconImageLoader(faviconImageLoader: FaviconImageLoader): ImageLoader

    @Binds
    fun bindsBrowserNavigator(browserNavigator: BrowserNavigator): BrowserContract.Navigator

    @Binds
    fun bindsExitCleanup(delegatingExitCleanup: DelegatingExitCleanup): ExitCleanup

    @Binds
    fun bindsThemeProvider(legacyThemeProvider: DefaultThemeProvider): ThemeProvider
}
