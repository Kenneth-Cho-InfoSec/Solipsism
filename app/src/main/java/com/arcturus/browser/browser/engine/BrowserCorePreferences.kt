package com.arcturus.browser.browser.engine

import android.content.Context
import androidx.core.content.edit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BrowserCorePreferences @Inject constructor(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var selectedCore: BrowserCore
        get() = BrowserCore.fromPreference(preferences.getString(KEY_SELECTED_CORE, null))
        set(value) = preferences.edit { putString(KEY_SELECTED_CORE, value.preferenceValue) }

    var onboardingComplete: Boolean
        get() = preferences.getBoolean(KEY_ONBOARDING_COMPLETE, false)
        set(value) = preferences.edit { putBoolean(KEY_ONBOARDING_COMPLETE, value) }

    /**
     * When false, the selected core is only the default for new tabs and the browser-core chooser
     * changes just the current tab, leaving other tabs on their own engines.
     */
    var forceSameEngine: Boolean
        get() = preferences.getBoolean(KEY_FORCE_SAME_ENGINE, false)
        set(value) = preferences.edit { putBoolean(KEY_FORCE_SAME_ENGINE, value) }

    fun select(core: BrowserCore) {
        preferences.edit {
            putString(KEY_SELECTED_CORE, core.preferenceValue)
            putBoolean(KEY_ONBOARDING_COMPLETE, true)
        }
    }

    var antaresCrashArmed: Boolean
        get() = preferences.getBoolean(KEY_ANTARES_CRASH_ARMED, false)
        private set(value) = preferences.edit { putBoolean(KEY_ANTARES_CRASH_ARMED, value) }

    /** Arm before (re)starting the Antares renderer; a native crash leaves it set. */
    fun armAntaresCrashGuard() {
        antaresCrashArmed = true
    }

    /** Clear after the first successful Antares page load. */
    fun disarmAntaresCrashGuard() {
        if (antaresCrashArmed) antaresCrashArmed = false
    }

    /**
     * If a previous process died while Antares was starting, switch back to
     * WebView once. Returns true when a fallback happened.
     */
    fun consumePendingAntaresCrash(): Boolean {
        if (!antaresCrashArmed) return false
        if (selectedCore != BrowserCore.ANTARES) {
            antaresCrashArmed = false
            return false
        }
        preferences.edit {
            putString(KEY_SELECTED_CORE, BrowserCore.WEBVIEW.preferenceValue)
            putBoolean(KEY_ONBOARDING_COMPLETE, true)
            putBoolean(KEY_ANTARES_CRASH_ARMED, false)
        }
        return true
    }

    private companion object {
        const val FILE_NAME = "browser_core"
        const val KEY_SELECTED_CORE = "selected_core"
        const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        const val KEY_FORCE_SAME_ENGINE = "force_same_engine"
        const val KEY_ANTARES_CRASH_ARMED = "antares_crash_armed"
    }
}
