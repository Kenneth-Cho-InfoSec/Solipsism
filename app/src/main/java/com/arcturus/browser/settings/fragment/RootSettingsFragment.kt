package com.arcturus.browser.settings.fragment

import com.arcturus.browser.BuildConfig
import com.arcturus.browser.R
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceGroup

/**
 * The root settings list.
 */
class RootSettingsFragment : AbstractSettingsFragment() {
    override fun providePreferencesXmlResource(): Int = R.xml.preference_root

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        if (!BuildConfig.DEBUG) removePreferenceByKey(preferenceScreen, DEBUG_KEY)
    }

    private fun removePreferenceByKey(group: PreferenceGroup, key: String): Boolean {
        val pref = group.findPreference<Preference>(key) ?: return false
        fun findParent(current: PreferenceGroup): PreferenceGroup? {
            if ((0 until current.preferenceCount).any { current.getPreference(it) === pref }) return current
            for (i in 0 until current.preferenceCount) {
                val child = current.getPreference(i)
                if (child is PreferenceGroup) findParent(child)?.let { return it }
            }
            return null
        }
        return findParent(group)?.removePreference(pref) ?: false
    }

    private companion object {
        const val DEBUG_KEY = "DEBUG"
    }
}
