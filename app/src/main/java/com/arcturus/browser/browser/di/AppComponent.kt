package com.arcturus.browser.browser.di

import com.arcturus.browser.BrowserApp
import com.arcturus.browser.ThemableBrowserActivity
import com.arcturus.browser.device.BuildInfo
import com.arcturus.browser.dialog.ArcturusDialogBuilder
import com.arcturus.browser.search.SuggestionsAdapter
import com.arcturus.browser.settings.activity.ThemableSettingsActivity
import com.arcturus.browser.settings.activity.UserScriptEditorActivity
import com.arcturus.browser.settings.fragment.HapticsSettingsFragment
import com.arcturus.browser.settings.fragment.AccessibilitySettingsFragment
import com.arcturus.browser.settings.fragment.AdBlockSettingsFragment
import com.arcturus.browser.settings.fragment.AdvancedSettingsFragment
import com.arcturus.browser.settings.fragment.AudioSettingsFragment
import com.arcturus.browser.settings.fragment.BookmarkSettingsFragment
import com.arcturus.browser.settings.fragment.DebugSettingsFragment
import com.arcturus.browser.settings.fragment.DisplaySettingsFragment
import com.arcturus.browser.settings.fragment.GeneralSettingsFragment
import com.arcturus.browser.settings.fragment.AboutSettingsFragment
import com.arcturus.browser.settings.fragment.PrivacySettingsFragment
import com.arcturus.browser.settings.fragment.RootSettingsFragment
import com.arcturus.browser.settings.fragment.SitePermissionsSettingsFragment
import com.arcturus.browser.settings.fragment.UserScriptsSettingsFragment
import com.arcturus.browser.settings.fragment.VirusTotalSettingsFragment
import com.arcturus.browser.qr.QrScannerActivity
import com.arcturus.browser.vault.VaultActivity
import android.app.Application
import dagger.BindsInstance
import dagger.Component
import dagger.Module
import javax.inject.Singleton

@Singleton
@Component(modules = [AppModule::class, AppBindsModule::class, Submodules::class])
interface AppComponent {

    @Component.Builder
    interface Builder {

        @BindsInstance
        fun application(application: Application): Builder

        @BindsInstance
        fun buildInfo(buildInfo: BuildInfo): Builder

        fun build(): AppComponent
    }

    fun inject(fragment: BookmarkSettingsFragment)

    fun inject(builder: ArcturusDialogBuilder)

    fun inject(activity: ThemableBrowserActivity)

    fun inject(advancedSettingsFragment: AdvancedSettingsFragment)

    fun inject(audioSettingsFragment: AudioSettingsFragment)

    fun inject(app: BrowserApp)

    fun inject(activity: ThemableSettingsActivity)

    fun inject(activity: UserScriptEditorActivity)

    fun inject(activity: QrScannerActivity)

    fun inject(activity: VaultActivity)

    fun inject(fragment: HapticsSettingsFragment)

    fun inject(fragment: PrivacySettingsFragment)

    fun inject(fragment: SitePermissionsSettingsFragment)

    fun inject(fragment: DebugSettingsFragment)

    fun inject(suggestionsAdapter: SuggestionsAdapter)

    fun inject(activity: RootSettingsFragment)

    fun inject(generalSettingsFragment: GeneralSettingsFragment)

    fun inject(aboutSettingsFragment: AboutSettingsFragment)

    fun inject(displaySettingsFragment: DisplaySettingsFragment)

    fun inject(adBlockSettingsFragment: AdBlockSettingsFragment)

    fun inject(accessibilitySettingsFragment: AccessibilitySettingsFragment)

    fun inject(userScriptsSettingsFragment: UserScriptsSettingsFragment)

    fun inject(virusTotalSettingsFragment: VirusTotalSettingsFragment)

    fun browser2ComponentBuilder(): Browser2Component.Builder

}

@Module(subcomponents = [Browser2Component::class])
internal class Submodules
