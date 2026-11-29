/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.settings.fragment

import com.arcturus.browser.BuildConfig
import com.arcturus.browser.R
import android.os.Bundle
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.release.installerPackageName
import com.arcturus.browser.release.isStoreInstaller
import javax.inject.Inject

class AboutSettingsFragment : AbstractSettingsFragment() {

    @Inject lateinit var userPreferences: UserPreferences

    override fun providePreferencesXmlResource() = R.xml.preference_about

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)
        val hideUpdateControls = !BuildConfig.ENABLE_UPDATE_CHECK ||
            isStoreInstaller(requireContext().installerPackageName())
        if (hideUpdateControls) {
            findPreference<androidx.preference.Preference>(RELEASE_NOTES_ENABLED)?.isVisible = false
            findPreference<androidx.preference.Preference>(UPDATE_NOTIFICATIONS_ENABLED)?.isVisible = false
        } else {
            togglePreference(
                preference = RELEASE_NOTES_ENABLED,
                isChecked = userPreferences.releaseNotesEnabled,
                onCheckChange = { userPreferences.releaseNotesEnabled = it }
            )
            togglePreference(
                preference = UPDATE_NOTIFICATIONS_ENABLED,
                isChecked = userPreferences.updateNotificationsEnabled,
                onCheckChange = { userPreferences.updateNotificationsEnabled = it }
            )
        }
    }

    companion object {
        private const val RELEASE_NOTES_ENABLED = "release_notes_enabled"
        private const val UPDATE_NOTIFICATIONS_ENABLED = "update_notifications_enabled"
    }
}
