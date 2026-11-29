package com.arcturus.browser.preference

import com.arcturus.browser.browser.di.DevPrefs
import com.arcturus.browser.preference.delegates.booleanPreference
import android.content.SharedPreferences
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Preferences related to development debugging.
 *
 * Created by anthonycr on 2/19/18.
 */
@Singleton
class DeveloperPreferences @Inject constructor(
    @DevPrefs preferences: SharedPreferences
) {

    var useLeakCanary by preferences.booleanPreference(LEAK_CANARY, false)

    /**
     * Runs an off-screen WebView beside Antares so debug builds can compare the semantic target
     * under a tap before forwarding it to the experimental engine.
     */
    var antaresCoordinateBridgeEnabled by preferences.booleanPreference(
        ANTARES_COORDINATE_BRIDGE,
        false,
    )

    /** Pretty-print/indent HTML in Console+ Elements view. */
    var elementsHtmlBeautify by preferences.booleanPreference(ELEMENTS_HTML_BEAUTIFY, true)
}

private const val LEAK_CANARY = "leakCanary"
private const val ANTARES_COORDINATE_BRIDGE = "antaresCoordinateBridge"
private const val ELEMENTS_HTML_BEAUTIFY = "elementsHtmlBeautify"
