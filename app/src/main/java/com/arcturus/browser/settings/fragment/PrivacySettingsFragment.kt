package com.arcturus.browser.settings.fragment

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.DatabaseScheduler
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.browser.data.CookieManagerDialog
import com.arcturus.browser.browser.data.CookieManagerRepository
import com.arcturus.browser.browser.tab.WebViewFactory
import com.arcturus.browser.database.history.HistoryRepository
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.utils.WebUtils
import com.arcturus.browser.utils.Utils
import com.arcturus.browser.vault.ProfileSnapshot
import com.arcturus.browser.vault.ProfileSnapshotManager
import com.arcturus.browser.vault.ProfileSnapshotSections
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import android.os.Bundle
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.lifecycle.lifecycleScope
import com.arcturus.browser.extensions.setViewWithDialogMargins
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.disposables.CompositeDisposable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.reflect.KMutableProperty0

class PrivacySettingsFragment : AbstractSettingsFragment() {

    private val disposables = CompositeDisposable()

    @Inject internal lateinit var historyRepository: HistoryRepository
    @Inject internal lateinit var userPreferences: UserPreferences
    @Inject @DatabaseScheduler internal lateinit var databaseScheduler: Scheduler
    @Inject @MainScheduler internal lateinit var mainScheduler: Scheduler
    @Inject internal lateinit var cookieManagerRepository: CookieManagerRepository
    @Inject internal lateinit var profileSnapshotManager: ProfileSnapshotManager

    private var pendingExportPassphrase: CharArray? = null

    private val snapshotExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val passphrase = pendingExportPassphrase
            pendingExportPassphrase = null
            if (uri == null || passphrase == null) return@registerForActivityResult
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = profileSnapshotManager.exportEncrypted(passphrase)
                        requireContext().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            ?: error("Unable to open output stream")
                    }
                }
                passphrase.fill('\u0000')
                if (result.isSuccess) {
                    requireActivity().snackbar(R.string.profile_snapshot_export_success)
                } else {
                    requireActivity().snackbar(R.string.profile_snapshot_error)
                }
            }
        }

    private val snapshotImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@registerForActivityResult
            promptImportPassphrase(uri)
        }

    override fun providePreferencesXmlResource() = R.xml.preference_privacy

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        clickablePreference("cookie_manager") {
            CookieManagerDialog.promptForUrl(requireContext(), cookieManagerRepository)
        }
        clickablePreference("profile_snapshot_export") { promptExportPassphrase() }
        clickablePreference("profile_snapshot_import") {
            snapshotImportLauncher.launch(arrayOf("*/*"))
        }

        clickablePreference(preference = SETTINGS_CLEARCACHE, onClick = this::clearCache)
        clickablePreference(preference = SETTINGS_CLEARHISTORY) {
            confirmClearAction(
                titleRes = R.string.title_clear_history,
                messageRes = R.string.dialog_history,
                doneRes = R.string.message_clear_history,
                action = this::clearHistory
            )
        }
        clickablePreference(preference = SETTINGS_CLEARCOOKIES) {
            confirmClearAction(
                titleRes = R.string.title_clear_cookies,
                messageRes = R.string.dialog_cookies,
                doneRes = R.string.message_cookies_cleared,
                action = this::clearCookies
            )
        }
        clickablePreference(preference = SETTINGS_CLEARWEBSTORAGE, onClick = this::clearWebStorage)

        togglePreference(SETTINGS_HTTPS_ONLY, userPreferences::httpsOnlyModeEnabled)
        togglePreference(SETTINGS_STRIP_TRACKING, userPreferences::stripTrackingParamsEnabled)
        togglePreference(SETTINGS_THREAT_GUARD, userPreferences::navigationThreatGuardEnabled)
        togglePreference(SETTINGS_THIRDPCOOKIES, userPreferences::blockThirdPartyCookiesEnabled)
        togglePreference(SETTINGS_CACHEEXIT, userPreferences::clearCacheExit)
        togglePreference(SETTINGS_HISTORYEXIT, userPreferences::clearHistoryExitEnabled)
        togglePreference(SETTINGS_COOKIEEXIT, userPreferences::clearCookiesExitEnabled)
        togglePreference(SETTINGS_WEBSTORAGEEXIT, userPreferences::clearWebStorageExitEnabled)
        togglePreference(SETTINGS_DONOTTRACK, userPreferences::doNotTrackEnabled)
        togglePreference(SETTINGS_WEBRTC, userPreferences::webRtcEnabled)
        togglePreference(
            key = SETTINGS_IDENTIFYINGHEADERS,
            property = userPreferences::removeIdentifyingHeadersEnabled,
            summary = "${WebViewFactory.HEADER_REQUESTED_WITH}, ${WebViewFactory.HEADER_WAP_PROFILE}"
        )

    }

    override fun onDestroyView() {
        disposables.clear()
        super.onDestroyView()
    }

    private fun togglePreference(
        key: String,
        property: KMutableProperty0<Boolean>,
        summary: String? = null
    ) {
        togglePreference(
            preference = key,
            isChecked = property.get(),
            summary = summary,
            onCheckChange = { property.set(it) }
        )
    }

    private fun confirmClearAction(
        @StringRes titleRes: Int,
        @StringRes messageRes: Int,
        @StringRes doneRes: Int,
        action: () -> Completable
    ) {
        BrowserDialog.showPositiveNegativeDialog(
            activity = requireActivity(),
            title = titleRes,
            message = messageRes,
            positiveButton = DialogItem(title = R.string.action_yes) {
                action()
                    .subscribeOn(databaseScheduler)
                    .observeOn(mainScheduler)
                    .subscribe {
                        requireActivity().snackbar(doneRes)
                    }.also(disposables::add)
            },
            negativeButton = DialogItem(title = R.string.action_no) {},
            onCancel = {}
        )
    }

    private fun clearCache() {
        WebUtils.clearCache(requireActivity())
        requireActivity().snackbar(R.string.message_cache_cleared)
    }

    private fun clearHistory(): Completable {
        val currentActivity = activity ?: return Completable.error(
            IllegalStateException("Activity was null in clearHistory")
        )
        return historyRepository.deleteHistory().andThen(Completable.fromAction {
            // Complete only after stored history and WebView auth data are cleared.
            val webViewDatabase = android.webkit.WebViewDatabase.getInstance(currentActivity)
            webViewDatabase.clearHttpAuthUsernamePassword()
            Utils.trimCache(currentActivity)
        })
    }

    private fun clearCookies(): Completable = Completable.fromAction {
        WebUtils.clearCookies()
    }

    private fun clearWebStorage() {
        WebUtils.clearWebStorage()
        requireActivity().snackbar(R.string.message_web_storage_cleared)
    }

    private fun promptExportPassphrase() {
        val context = requireContext()
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val passInput = EditText(context).apply {
            hint = getString(R.string.profile_snapshot_passphrase_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val confirmInput = EditText(context).apply {
            hint = getString(R.string.profile_snapshot_passphrase_confirm_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(passInput)
        container.addView(confirmInput)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_profile_snapshot_export)
            .setViewWithDialogMargins(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val p1 = passInput.text.toString()
                val p2 = confirmInput.text.toString()
                if (p1.length < 4 || p1 != p2) {
                    requireActivity().snackbar(R.string.profile_snapshot_passphrase_invalid)
                    return@setPositiveButton
                }
                pendingExportPassphrase = p1.toCharArray()
                snapshotExportLauncher.launch("arcturus-profile.arcturus")
            }
            .show()
    }

    private fun promptImportPassphrase(uri: android.net.Uri) {
        val context = requireContext()
        val passInput = EditText(context).apply {
            hint = getString(R.string.profile_snapshot_passphrase_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_profile_snapshot_import)
            .setViewWithDialogMargins(passInput)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val passphrase = passInput.text.toString().toCharArray()
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = requireContext().contentResolver.openInputStream(uri)?.use {
                                it.readBytes()
                            } ?: error("Unable to read snapshot")
                            profileSnapshotManager.inspectEncrypted(bytes, passphrase)
                        }
                    }
                    passphrase.fill('\u0000')
                    result.onSuccess(::showImportPreviewDialog)
                        .onFailure { requireActivity().snackbar(R.string.profile_snapshot_error) }
                }
            }
            .show()
    }

    private fun showImportPreviewDialog(snapshot: ProfileSnapshot) {
        val context = requireContext()
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val summary = TextView(context).apply {
            text = getString(
                R.string.profile_snapshot_preview_summary,
                snapshot.bookmarks.size,
                snapshot.customFilters.size,
                snapshot.userScripts.size,
            )
        }
        val cbBookmarks = CheckBox(context).apply { text = getString(R.string.action_bookmarks); isChecked = true }
        val cbSpaces = CheckBox(context).apply { text = getString(R.string.tab_spaces_title); isChecked = true }
        val cbShields = CheckBox(context).apply { text = getString(R.string.site_shield_title); isChecked = true }
        val cbFilters = CheckBox(context).apply { text = getString(R.string.settings_adblock); isChecked = true }
        val cbScripts = CheckBox(context).apply { text = getString(R.string.userscripts); isChecked = true }
        val cbAudio = CheckBox(context).apply { text = getString(R.string.settings_audio); isChecked = true }
        val cbTheme = CheckBox(context).apply { text = getString(R.string.settings_ui_theme_presets); isChecked = true }
        val mergeSwitch = SwitchMaterial(context).apply {
            text = getString(R.string.profile_snapshot_merge_existing)
            isChecked = true
        }
        listOf(summary, cbBookmarks, cbSpaces, cbShields, cbFilters, cbScripts, cbAudio, cbTheme, mergeSwitch)
            .forEach(container::addView)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_profile_snapshot_import)
            .setViewWithDialogMargins(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val sections = ProfileSnapshotSections(
                    bookmarks = cbBookmarks.isChecked,
                    spaces = cbSpaces.isChecked,
                    siteShields = cbShields.isChecked,
                    customFilters = cbFilters.isChecked,
                    userScripts = cbScripts.isChecked,
                    audio = cbAudio.isChecked,
                    theme = cbTheme.isChecked,
                )
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        profileSnapshotManager.restore(snapshot, sections, merge = mergeSwitch.isChecked)
                    }
                    requireActivity().snackbar(R.string.profile_snapshot_import_success)
                }
            }
            .show()
    }

    companion object {
        private const val SETTINGS_THIRDPCOOKIES = "third_party"
        private const val SETTINGS_HTTPS_ONLY = "https_only_mode"
        private const val SETTINGS_STRIP_TRACKING = "strip_tracking_params"
        private const val SETTINGS_THREAT_GUARD = "navigation_threat_guard"
        private const val SETTINGS_CACHEEXIT = "clear_cache_exit"
        private const val SETTINGS_HISTORYEXIT = "clear_history_exit"
        private const val SETTINGS_COOKIEEXIT = "clear_cookies_exit"
        private const val SETTINGS_CLEARCACHE = "clear_cache"
        private const val SETTINGS_CLEARHISTORY = "clear_history"
        private const val SETTINGS_CLEARCOOKIES = "clear_cookies"
        private const val SETTINGS_CLEARWEBSTORAGE = "clear_webstorage"
        private const val SETTINGS_WEBSTORAGEEXIT = "clear_webstorage_exit"
        private const val SETTINGS_DONOTTRACK = "do_not_track"
        private const val SETTINGS_WEBRTC = "webrtc_support"
        private const val SETTINGS_IDENTIFYINGHEADERS = "remove_identifying_headers"
    }

}
