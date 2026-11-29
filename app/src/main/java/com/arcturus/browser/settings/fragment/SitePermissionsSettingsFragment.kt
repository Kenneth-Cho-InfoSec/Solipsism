package com.arcturus.browser.settings.fragment

import android.os.Bundle
import android.widget.EditText
import androidx.annotation.StringRes
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.preference.SitePermissionDecision
import com.arcturus.browser.preference.SitePermissionKey
import com.arcturus.browser.preference.SitePermissionStore
import com.arcturus.browser.preference.UserPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import javax.inject.Inject

class SitePermissionsSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences
    @Inject internal lateinit var sitePermissionStore: SitePermissionStore

    override fun providePreferencesXmlResource() = R.xml.preference_site_permissions

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        updateAllSitesSummary()
        clickablePreference(SETTINGS_ADD_SITE, onClick = ::addSite)
        togglePreference(
            preference = SETTINGS_LOCATION_MASTER,
            isChecked = userPreferences.locationEnabled,
            onCheckChange = { userPreferences.locationEnabled = it }
        )
        clickablePreference(SETTINGS_ALL_SITES, onClick = ::chooseSite)
        clickablePreference(SETTINGS_CLEAR_ALL, onClick = ::clearAll)

        PERMISSION_SPECS.forEach { (permission, spec) ->
            clickablePreference(spec.prefKey) {
                if (spec.experimental) {
                    showExperimentalWarning { chooseSiteFor(permission) }
                } else {
                    chooseSiteFor(permission)
                }
            }
        }
    }

    private fun chooseSite() = withSavedOrigins { origins ->
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.site_permission_choose_site)
            .setItems(origins.toTypedArray()) { _, which -> showSiteOverview(origins[which]) }
            .show()
    }

    private fun addSite() {
        val input = EditText(requireContext()).apply {
            hint = "https://example.com"
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.site_permission_add_site)
            .setMessage(R.string.site_permission_add_site_message)
            .setViewWithDialogMargins(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (sitePermissionStore.ensureOrigin(input.text.toString())) {
                    updateAllSitesSummary()
                } else {
                    MaterialAlertDialogBuilder(requireContext())
                        .setMessage(R.string.site_permission_invalid_site)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
            .show()
    }

    private fun chooseSiteFor(permission: SitePermissionKey) = withSavedOrigins { origins ->
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.site_permission_choose_decision, permissionLabel(permission)))
            .setItems(origins.toTypedArray()) { _, which ->
                showDecisionDialog(origins[which], permission)
            }
            .show()
    }

    private fun withSavedOrigins(onLoaded: (List<String>) -> Unit) {
        val origins = sitePermissionStore.savedOrigins()
        if (origins.isEmpty()) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.site_permission_choose_site)
                .setMessage(R.string.site_permission_no_saved_sites)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        onLoaded(origins)
    }

    private fun showSiteOverview(origin: String) {
        val permissions = SitePermissionKey.entries.filter {
            sitePermissionStore.decision(origin, it) != SitePermissionDecision.DEFAULT
        }
        val message = if (permissions.isEmpty()) {
            getString(R.string.site_permission_default)
        } else {
            permissions.joinToString("\n") {
                "${permissionLabel(it)}: ${decisionLabel(sitePermissionStore.decision(origin, it))}"
            }
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(origin)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.site_permission_reset) { _, _ ->
                sitePermissionStore.clearOrigin(origin)
                updateAllSitesSummary()
            }
            .show()
    }

    private fun showDecisionDialog(origin: String, permission: SitePermissionKey) {
        val decisions = SitePermissionDecision.entries
        val labels = decisions.map(::decisionLabel).toTypedArray()
        val checked = decisions.indexOf(sitePermissionStore.decision(origin, permission))
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.site_permission_choose_decision, permissionLabel(permission)))
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                sitePermissionStore.setDecision(origin, permission, decisions[which])
                updateAllSitesSummary()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showExperimentalWarning(onContinue: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.site_permission_warning_title)
            .setMessage(R.string.site_permission_warning_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> onContinue() }
            .show()
    }

    private fun clearAll() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.site_permission_clear_all)
            .setMessage(R.string.site_permission_clear_all_summary)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_yes) { _, _ ->
                sitePermissionStore.clearAll()
                updateAllSitesSummary()
            }
            .show()
    }

    private fun updateAllSitesSummary() {
        val origins = sitePermissionStore.savedOrigins()
        findPreference<androidx.preference.Preference>(SETTINGS_ALL_SITES)?.summary =
            if (origins.isEmpty()) {
                getString(R.string.site_permission_no_saved_sites)
            } else {
                origins.joinToString("\n")
            }
    }

    private fun permissionLabel(permission: SitePermissionKey): String =
        getString(PERMISSION_SPECS.getValue(permission).labelRes)

    private fun decisionLabel(decision: SitePermissionDecision): String = getString(
        when (decision) {
            SitePermissionDecision.DEFAULT -> R.string.site_permission_default
            SitePermissionDecision.ALLOW -> R.string.action_allow
            SitePermissionDecision.ASK -> R.string.site_permission_ask
            SitePermissionDecision.DENY -> R.string.action_dont_allow
        }
    )

    private data class PermissionSpec(
        val key: SitePermissionKey,
        val prefKey: String,
        @param:StringRes @get:StringRes val labelRes: Int,
        val experimental: Boolean = false
    )

    private companion object {
        const val SETTINGS_ALL_SITES = "all_sites"
        const val SETTINGS_ADD_SITE = "add_site"
        const val SETTINGS_CLEAR_ALL = "clear_all"
        const val SETTINGS_LOCATION_MASTER = "location_master"
        val PERMISSION_SPECS = listOf(
            PermissionSpec(SitePermissionKey.LOCATION, "location", R.string.location),
            PermissionSpec(SitePermissionKey.CAMERA, "camera", R.string.site_permission_camera),
            PermissionSpec(SitePermissionKey.MICROPHONE, "microphone", R.string.site_permission_microphone),
            PermissionSpec(SitePermissionKey.NOTIFICATIONS, "notifications", R.string.site_permission_notifications),
            PermissionSpec(SitePermissionKey.CLIPBOARD, "clipboard", R.string.site_permission_clipboard),
            PermissionSpec(SitePermissionKey.MOTION_SENSORS, "motion_sensors", R.string.site_permission_motion_sensors),
            PermissionSpec(SitePermissionKey.PROTECTED_CONTENT, "protected_content", R.string.site_permission_protected_content),
            PermissionSpec(SitePermissionKey.EMBEDDED_CONTENT, "embedded_content", R.string.site_permission_embedded_content),
            PermissionSpec(SitePermissionKey.LOCAL_NETWORK, "local_network", R.string.site_permission_local_network),
            PermissionSpec(SitePermissionKey.AUTOMATIC_DOWNLOADS, "automatic_downloads", R.string.site_permission_automatic_downloads),
            PermissionSpec(SitePermissionKey.NFC, "nfc", R.string.site_permission_nfc, experimental = true),
            PermissionSpec(SitePermissionKey.USB, "usb", R.string.site_permission_usb, experimental = true),
            PermissionSpec(SitePermissionKey.SERIAL, "serial", R.string.site_permission_serial, experimental = true),
            PermissionSpec(SitePermissionKey.FILE_EDITING, "file_editing", R.string.site_permission_file_editing, experimental = true),
            PermissionSpec(SitePermissionKey.VIRTUAL_REALITY, "virtual_reality", R.string.site_permission_virtual_reality, experimental = true),
            PermissionSpec(SitePermissionKey.AUGMENTED_REALITY, "augmented_reality", R.string.site_permission_augmented_reality, experimental = true),
            PermissionSpec(SitePermissionKey.DEVICE_USE, "device_use", R.string.site_permission_device_use, experimental = true),
            PermissionSpec(SitePermissionKey.APPS_ON_DEVICE, "apps_on_device", R.string.site_permission_apps_on_device, experimental = true),
            PermissionSpec(SitePermissionKey.JAVASCRIPT_JIT, "javascript_jit", R.string.site_permission_javascript_jit, experimental = true)
        ).associateBy(PermissionSpec::key)
    }
}
