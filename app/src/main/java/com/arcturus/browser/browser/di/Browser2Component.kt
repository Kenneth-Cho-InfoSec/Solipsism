package com.arcturus.browser.browser.di

import com.arcturus.browser.browser.BrowserActivity
import com.arcturus.browser.databinding.BrowserBottomTabsBinding
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import dagger.BindsInstance
import dagger.Subcomponent
import javax.inject.Qualifier

/**
 * The component for the browser scope.
 */
@Browser2Scope
@Subcomponent(modules = [Browser2Module::class, Browser2BindsModule::class])
interface Browser2Component {

    @Subcomponent.Builder
    interface Builder {

        @BindsInstance
        fun activity(activity: FragmentActivity): Builder

        @BindsInstance
        fun browserFrame(frameLayout: FrameLayout): Builder

        @BindsInstance
        fun toolbarRoot(@ToolbarRoot viewGroup: ViewGroup): Builder

        @BindsInstance
        fun browserRoot(@BrowserRoot viewGroup: ViewGroup?): Builder

        @BindsInstance
        fun bottomTabsLayout(bottomTabsBinding: BrowserBottomTabsBinding?): Builder

        @BindsInstance
        fun toolbar(toolbar: View): Builder

        @BindsInstance
        fun initialIntent(@InitialIntent intent: Intent?): Builder

        @BindsInstance
        fun incognitoMode(@IncognitoMode incognitoMode: Boolean): Builder

        fun build(): Browser2Component

    }

    fun inject(browserActivity: BrowserActivity)

}

@Qualifier
annotation class InitialIntent

@Qualifier
annotation class InitialUrls

@Qualifier
annotation class IncognitoMode

@Qualifier
annotation class ToolbarRoot

@Qualifier
annotation class BrowserRoot
