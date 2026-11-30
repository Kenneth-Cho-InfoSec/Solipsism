package com.arcturus.browser.settings.fragment

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.preference.DeveloperPreferences
import android.os.Bundle
import android.content.Intent
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.engine.BrowserCoreChooserActivity
import com.arcturus.browser.browser.engine.BrowserCorePreferences
import javax.inject.Inject

class DebugSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var developerPreferences: DeveloperPreferences
    private lateinit var browserCorePreferences: BrowserCorePreferences

    override fun providePreferencesXmlResource() = R.xml.preference_debug

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        browserCorePreferences = BrowserCorePreferences(requireContext().applicationContext)
        clickablePreference(
            preference = BROWSER_CORE,
            summary = browserCoreSummary(),
            onClick = {
                startActivity(
                    Intent(requireContext(), BrowserCoreChooserActivity::class.java)
                        .putExtra(BrowserCoreChooserActivity.EXTRA_MANAGE_ONLY, true)
                )
            }
        )

        togglePreference(
            preference = FORCE_SAME_ENGINE,
            isChecked = browserCorePreferences.forceSameEngine,
            onCheckChange = { change ->
                browserCorePreferences.forceSameEngine = change
                if (change) {
                    activity?.snackbar(R.string.debug_browser_core_mode_forced)
                }
            },
        )
        togglePreference(
            preference = ANTARES_COORDINATE_BRIDGE,
            isChecked = developerPreferences.antaresCoordinateBridgeEnabled,
            onCheckChange = { change ->
                developerPreferences.antaresCoordinateBridgeEnabled = change
                activity?.snackbar(R.string.debug_antares_coordinate_bridge_applies_to_new_tabs)
            },
        )
        togglePreference(
            preference = ELEMENTS_HTML_BEAUTIFY,
            isChecked = developerPreferences.elementsHtmlBeautify,
            onCheckChange = { developerPreferences.elementsHtmlBeautify = it },
        )
        togglePreference(
            preference = LEAK_CANARY,
            isChecked = developerPreferences.useLeakCanary,
            onCheckChange = { change ->
                activity?.snackbar(R.string.app_restart)
                developerPreferences.useLeakCanary = change
            }
        )
    }

    override fun onResume() {
        super.onResume()
        if (::browserCorePreferences.isInitialized) {
            findPreference<androidx.preference.Preference>(BROWSER_CORE)?.summary = browserCoreSummary()
        }
    }

    private fun browserCoreSummary(): String {
        val core = if (browserCorePreferences.selectedCore == BrowserCore.ANTARES) {
            getString(R.string.debug_browser_core_summary_antares)
        } else {
            getString(R.string.debug_browser_core_summary_webview)
        }
        val mode = if (browserCorePreferences.forceSameEngine) {
            getString(R.string.debug_browser_core_mode_forced)
        } else {
            getString(R.string.debug_browser_core_mode_per_tab)
        }
        return "$core $mode"
    }

    companion object {
        private const val ANTARES_COORDINATE_BRIDGE = "antares_coordinate_bridge"
        private const val BROWSER_CORE = "browser_core"
        private const val FORCE_SAME_ENGINE = "force_same_engine"
        private const val ELEMENTS_HTML_BEAUTIFY = "elements_html_beautify"
        private const val LEAK_CANARY = "leak_canary_enabled"
    }
}
