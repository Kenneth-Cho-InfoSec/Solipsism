package com.arcturus.browser.settings.fragment

import com.arcturus.browser.BuildConfig
import com.arcturus.browser.R
import com.arcturus.browser.adblock.BloomFilterAdBlocker
import com.arcturus.browser.adblock.allowlist.AllowListModel
import com.arcturus.browser.adblock.custom.CustomFilterRepository
import com.arcturus.browser.database.allowlist.AdBlockAllowListRepository
import com.arcturus.browser.adblock.lists.AddListResult
import com.arcturus.browser.adblock.lists.FilterListEntry
import com.arcturus.browser.adblock.lists.FilterListKind
import com.arcturus.browser.adblock.lists.RemoteFilterListManager
import com.arcturus.browser.adblock.source.HostsSourceType
import com.arcturus.browser.adblock.snapshot.AdblockSnapshotManager
import com.arcturus.browser.adblock.source.selectedHostsSource
import com.arcturus.browser.adblock.source.toPreferenceIndex
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.preference.UserPreferences
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.arcturus.browser.extensions.setViewWithDialogMargins
import io.reactivex.rxjava3.core.Maybe
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.kotlin.subscribeBy
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * Settings for the ad block mechanic.
 */
class AdBlockSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences
    @Inject @MainScheduler internal lateinit var mainScheduler: Scheduler
    @Inject @DiskScheduler internal lateinit var diskScheduler: Scheduler
    @Inject internal lateinit var bloomFilterAdBlocker: BloomFilterAdBlocker
    @Inject internal lateinit var customFilterRepository: CustomFilterRepository
    @Inject internal lateinit var filterListManager: RemoteFilterListManager
    @Inject internal lateinit var snapshotManager: AdblockSnapshotManager
    @Inject internal lateinit var allowListRepository: AdBlockAllowListRepository
    @Inject internal lateinit var allowListModel: AllowListModel

    private var recentSummaryUpdater: SummaryUpdater? = null
    private val compositeDisposable = CompositeDisposable()
    private val openHostsFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            compositeDisposable += readTextFromUri(uri)
                .subscribeOn(diskScheduler)
                .observeOn(mainScheduler)
                .subscribeBy(
                    onComplete = { activity?.toast(R.string.action_message_canceled) },
                    onSuccess = { file ->
                        userPreferences.hostsSource =
                            HostsSourceType.Local(file).toPreferenceIndex()
                        userPreferences.hostsLocalFile = file.path
                        recentSummaryUpdater?.updateSummary(
                            userPreferences.selectedHostsSource().toSummary()
                        )
                        updateForNewHostsSource()
                    }
                )
        } else {
            activity?.toast(R.string.action_message_canceled)
        }
    }
    private var forceRefreshHostsPreference: Preference? = null

    override fun providePreferencesXmlResource(): Int = R.xml.preference_ad_block

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        togglePreference(
            preference = "cb_block_ads",
            isChecked = userPreferences.adBlockEnabled,
            onCheckChange = { userPreferences.adBlockEnabled = it }
        )
        togglePreference(
            preference = "cb_ublock_origin",
            isChecked = userPreferences.uBlockOriginEnabled,
            onCheckChange = { userPreferences.uBlockOriginEnabled = it }
        )
        togglePreference(
            preference = "cb_filter_auto_update",
            isChecked = userPreferences.filterListsAutoUpdate,
            onCheckChange = { userPreferences.filterListsAutoUpdate = it }
        )
        togglePreference(
            preference = "cb_filter_wifi_only",
            isChecked = userPreferences.filterListsWifiOnly,
            onCheckChange = { userPreferences.filterListsWifiOnly = it }
        )
        togglePreference(
            preference = "cb_cosmetic_filters",
            isChecked = userPreferences.cosmeticFiltersEnabled,
            onCheckChange = { userPreferences.cosmeticFiltersEnabled = it }
        )
        togglePreference(
            preference = "cb_block_gif",
            isChecked = userPreferences.blockGifImagesEnabled,
            onCheckChange = { userPreferences.blockGifImagesEnabled = it }
        )

        clickablePreference("preference_adblock_allowlist", summary = getString(R.string.adblock_allowlist_summary)) {
            showAllowListManager()
        }

        clickablePreference("custom_filters", summary = customFilterSummary()) {
            showCustomFilterEditor()
        }

        clickablePreference("preference_filter_lists", summary = filterListsSummary()) {
            showFilterListsManager()
        }

        clickableDynamicPreference(
            preference = "preference_hosts_source",
            isEnabled = BuildConfig.FULL_VERSION,
            summary = if (BuildConfig.FULL_VERSION) {
                userPreferences.selectedHostsSource().toSummary()
            } else {
                getString(R.string.block_ads_upsell_source)
            },
            onClick = ::showHostsSourceChooser
        )

        forceRefreshHostsPreference = clickableDynamicPreference(
            preference = "preference_hosts_refresh_force",
            isEnabled = true,
            summary = snapshotSummary(),
            onClick = {
                forceRefreshHostsPreference?.isEnabled = false
                snapshotManager.refreshAsync(force = true) { changed ->
                    updateRefreshHostsEnabledStatus()
                    activity?.toast(
                        when {
                            changed -> R.string.filter_snapshot_refresh_done
                            snapshotManager.status().let { it.hostsPresent || it.uboPresent } ->
                                R.string.filter_snapshot_refresh_uptodate
                            else -> R.string.filter_snapshot_refresh_failed
                        }
                    )
                    bloomFilterAdBlocker.populateAdBlockerFromDataSource(forceRefresh = true)
                }
            }
        )
    }

    private fun updateRefreshHostsEnabledStatus() {
        forceRefreshHostsPreference?.isEnabled = true
        forceRefreshHostsPreference?.summary = snapshotSummary()
    }

    private fun snapshotSummary(): String {
        val status = snapshotManager.status()
        return if (!status.hostsPresent && !status.uboPresent) {
            getString(R.string.filter_snapshot_bundled)
        } else {
            val updatedAt = maxOf(status.hostsUpdatedAt, status.uboUpdatedAt)
            val date = android.text.format.DateUtils.getRelativeTimeSpanString(
                updatedAt,
                System.currentTimeMillis(),
                android.text.format.DateUtils.DAY_IN_MILLIS
            )
            val hostsText = resources.getQuantityString(
                R.plurals.filter_snapshot_hosts,
                status.hostsCount,
                status.hostsCount
            )
            val rulesText = resources.getQuantityString(
                R.plurals.filter_snapshot_rules,
                status.uboRuleCount,
                status.uboRuleCount
            )
            getString(
                R.string.filter_snapshot_status,
                getString(
                    R.string.filter_snapshot_updated,
                    date,
                    hostsText,
                    rulesText
                )
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onDestroy() {
        super.onDestroy()
        compositeDisposable.clear()
    }

    private fun HostsSourceType.toSummary(): String = when (this) {
        HostsSourceType.Default -> getString(R.string.block_source_default)
        is HostsSourceType.Local -> getString(R.string.block_source_local_description, file.path)
        is HostsSourceType.Remote -> getString(R.string.block_source_remote_description, httpUrl)
    }

    private fun showHostsSourceChooser(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showListChoices(
            requireActivity(),
            R.string.block_ad_source,
            DialogItem(
                title = R.string.block_source_default,
                isConditionMet = userPreferences.selectedHostsSource() == HostsSourceType.Default,
                onClick = {
                    userPreferences.hostsSource = HostsSourceType.Default.toPreferenceIndex()
                    summaryUpdater.updateSummary(userPreferences.selectedHostsSource().toSummary())
                    updateForNewHostsSource()
                }
            ),
            DialogItem(
                title = R.string.block_source_local,
                isConditionMet = userPreferences.selectedHostsSource() is HostsSourceType.Local,
                onClick = {
                    showFileChooser(summaryUpdater)
                }
            ),
            DialogItem(
                title = R.string.block_source_remote,
                isConditionMet = userPreferences.selectedHostsSource() is HostsSourceType.Remote,
                onClick = {
                    showUrlChooser(summaryUpdater)
                }
            )
        )
    }

    private fun showFileChooser(summaryUpdater: SummaryUpdater) {
        this.recentSummaryUpdater = summaryUpdater
        openHostsFileLauncher.launch(arrayOf(TEXT_MIME_TYPE))
    }

    private fun showUrlChooser(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showEditText(
            requireActivity(),
            title = R.string.block_source_remote,
            hint = R.string.hint_url,
            currentText = userPreferences.hostsRemoteFile,
            action = R.string.action_ok,
            textInputListener = {
                val url = it.toHttpUrlOrNull()
                    ?: return@showEditText run { activity?.toast(R.string.problem_download) }
                userPreferences.hostsSource = HostsSourceType.Remote(url).toPreferenceIndex()
                userPreferences.hostsRemoteFile = it
                summaryUpdater.updateSummary(it)
                updateForNewHostsSource()
            }
        )
    }

    private fun updateForNewHostsSource() {
        bloomFilterAdBlocker.populateAdBlockerFromDataSource(forceRefresh = true)
        updateRefreshHostsEnabledStatus()
    }

    private fun customFilterSummary(): String {
        val manual = customFilterRepository.manualRules().count { it.enabled }
        val base = getString(R.string.custom_filters_count, manual)
        val imported = customFilterRepository.importedRuleCount()
        return if (imported > 0) {
            "$base; ${getString(R.string.custom_filters_imported, imported)}"
        } else {
            base
        }
    }

    private fun filterListsSummary(): String {
        val lists = filterListManager.lists()
        val countText = resources.getQuantityString(
            R.plurals.filter_lists_count,
            lists.size,
            lists.size
        )
        val enabledCount = lists.count { it.enabled }
        val enabledText = resources.getQuantityString(
            R.plurals.filter_lists_enabled,
            enabledCount,
            enabledCount
        )
        return getString(
            R.string.filter_lists_summary,
            countText,
            enabledText
        )
    }

    private fun showFilterListsManager() {
        val context = requireContext()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroller = ScrollView(context).apply { addView(container) }

        fun rebuild() {
            container.removeAllViews()
            val lists = filterListManager.lists()
            if (lists.isEmpty()) {
                container.addView(
                    TextView(context).apply {
                        text = getString(R.string.filter_list_empty)
                        setPadding(8.dp, 16.dp, 8.dp, 16.dp)
                    }
                )
            }
            lists.forEach { entry ->
                container.addView(filterListRow(entry, ::rebuild))
            }
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.filter_lists)
            .setViewWithDialogMargins(scroller)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.filter_list_suggested) { _, _ ->
                showSuggestedFilterLists { showFilterListsManager() }
            }
            .setNegativeButton(R.string.filter_list_add_list) { _, _ ->
                showAddFilterListUrl { showFilterListsManager() }
            }
            .show()
        rebuild()
    }

    /**
     * One-tap suggested subscriptions so users get curated blocking without
     * pasting URLs. Downloads go through the same validation as manual adds.
     */
    private fun showSuggestedFilterLists(onAdded: () -> Unit) {
        val presets = listOf(
            R.string.filter_preset_easylist to SUGGESTED_EASYLIST_URL,
            R.string.filter_preset_easyprivacy to SUGGESTED_EASYPRIVACY_URL,
            R.string.filter_preset_stevenblack to SUGGESTED_STEVENBLACK_URL,
            R.string.filter_preset_adaway to SUGGESTED_ADAWAY_URL
        )
        BrowserDialog.showListChoices(
            requireActivity(),
            R.string.filter_list_suggested_title,
            *presets.map { (nameRes, url) ->
                DialogItem(
                    title = nameRes,
                    isConditionMet = filterListManager.lists().none { it.url == url },
                    onClick = { addFilterList(url, onAdded) }
                )
            }.toTypedArray()
        )
    }

    private fun filterListRow(entry: FilterListEntry, onChanged: () -> Unit): LinearLayout {
        val context = requireContext()
        val host = entry.url.toHttpUrlOrNull()?.host ?: entry.url
        val kindLabel = getString(
            if (entry.kind == FilterListKind.ABP) {
                R.string.filter_list_kind_abp
            } else {
                R.string.filter_list_kind_hosts
            }
        )
        val updated = if (entry.lastUpdated > 0) {
            getString(
                R.string.filter_list_updated,
                java.text.DateFormat
                    .getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                    .format(java.util.Date(entry.lastUpdated))
            )
        } else {
            getString(R.string.filter_list_never)
        }

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = host })
            addView(
                TextView(context).apply {
                    text = getString(R.string.filter_list_meta_format, kindLabel, updated)
                    textSize = 12f
                }
            )
        }
        val toggle = MaterialSwitch(context).apply {
            isChecked = entry.enabled
            contentDescription = host
            setOnCheckedChangeListener { _, checked ->
                filterListManager.setListEnabled(entry.url, checked) { onChanged() }
            }
        }
        val refreshButton = ImageButton(context).apply {
            setImageResource(R.drawable.ic_action_refresh)
            contentDescription = getString(R.string.filter_list_refresh)
            setBackgroundResource(android.R.color.transparent)
            setOnClickListener {
                filterListManager.refreshList(entry.url) { ok ->
                    activity?.toast(
                        if (ok) R.string.filter_list_refreshed else R.string.filter_list_refresh_failed
                    )
                    onChanged()
                }
            }
        }
        val deleteButton = ImageButton(context).apply {
            setImageResource(R.drawable.ic_action_delete)
            contentDescription = getString(R.string.filter_list_delete)
            setBackgroundResource(android.R.color.transparent)
            setOnClickListener {
                filterListManager.removeList(entry.url) {
                    activity?.toast(R.string.filter_list_removed)
                    onChanged()
                }
            }
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8.dp, 0, 8.dp)
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(toggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(refreshButton, LinearLayout.LayoutParams(48.dp, 48.dp))
            addView(deleteButton, LinearLayout.LayoutParams(48.dp, 48.dp))
        }
    }

    private fun showAddFilterListUrl(onAdded: () -> Unit) {
        BrowserDialog.showEditText(
            requireActivity(),
            title = R.string.filter_list_add_list,
            hint = R.string.hint_url,
            currentText = "https://",
            action = R.string.filter_list_add_button,
            textInputListener = { input -> addFilterList(input, onAdded) }
        )
    }

    private fun addFilterList(url: String, onAdded: () -> Unit) {
        filterListManager.addList(url) { result ->
            activity?.toast(
                when (result) {
                    is AddListResult.Added ->
                        if (result.kind == FilterListKind.ABP) {
                            R.string.filter_list_added_abp
                        } else {
                            R.string.filter_list_added_hosts
                        }
                    AddListResult.Duplicate -> R.string.filter_list_duplicate
                    AddListResult.InvalidUrl,
                    AddListResult.DownloadFailed -> R.string.problem_download
                    AddListResult.UnrecognizedFormat -> R.string.filter_list_unrecognized
                }
            )
            if (result is AddListResult.Added) onAdded()
        }
    }

    private fun showCustomFilterEditor() {
        val context = requireContext()
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 8
            setText(customFilterRepository.manualRules().joinToString("\n") { it.line })
            hint = getString(R.string.custom_filters_hint)
        }
        val help = ImageButton(context).apply {
            setImageResource(android.R.drawable.ic_menu_info_details)
            contentDescription = getString(R.string.custom_filters_help)
            setOnClickListener { showFilterLanguageHelp() }
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(help, LinearLayout.LayoutParams(48.dp, 48.dp))
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.custom_filters)
            .setViewWithDialogMargins(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val errors = customFilterRepository.replaceManual(input.text.toString().lineSequence().toList())
                if (errors.isEmpty()) {
                    activity?.toast(R.string.custom_filters_saved)
                } else {
                    android.widget.Toast.makeText(
                        context,
                        getString(R.string.custom_filters_invalid, errors.size),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun showFilterLanguageHelp() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.custom_filters_help)
            .setMessage(R.string.custom_filters_help_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private fun readTextFromUri(uri: Uri): Maybe<File> = Maybe.create { emitter ->
        val externalFilesDir = activity?.getExternalFilesDir("")
        if (externalFilesDir == null) {
            emitter.onComplete()
            return@create
        }
        val inputStream = activity?.contentResolver?.openInputStream(uri)
        if (inputStream == null) {
            emitter.onComplete()
            return@create
        }

        try {
            val outputFile = File(externalFilesDir, AD_HOSTS_FILE)
            inputStream.source().use { input ->
                outputFile.sink().buffer().use { output ->
                    output.writeAll(input)
                }
            }
            emitter.onSuccess(outputFile)
        } catch (exception: IOException) {
            emitter.onComplete()
        }
    }

    private fun showAllowListManager() {
        val ctx = context ?: return
        compositeDisposable += allowListRepository.allAllowListItems()
            .subscribeOn(diskScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onSuccess = { entries ->
                    val domains = entries.map { it.domain }.sorted().toMutableList()
                    findPreference<Preference>("preference_adblock_allowlist")?.summary =
                        if (domains.isEmpty()) getString(R.string.adblock_allowlist_summary)
                        else getString(R.string.adblock_allowlist_count, domains.size)
                    if (domains.isEmpty()) {
                        MaterialAlertDialogBuilder(ctx)
                            .setTitle(R.string.adblock_allowlist_title)
                            .setMessage(R.string.adblock_allowlist_empty)
                            .setPositiveButton(R.string.adblock_allowlist_add) { _, _ ->
                                showAddAllowListDialog()
                            }
                            .setNegativeButton(R.string.action_ok, null)
                            .show()
                    } else {
                        MaterialAlertDialogBuilder(ctx)
                            .setTitle(R.string.adblock_allowlist_title)
                            .setItems(domains.toTypedArray()) { _, which ->
                                val target = domains[which]
                                allowListModel.removeUrlFromAllowList("https://$target")
                                showAllowListManager()
                            }
                            .setPositiveButton(R.string.adblock_allowlist_add) { _, _ ->
                                showAddAllowListDialog()
                            }
                            .setNegativeButton(R.string.action_ok, null)
                            .show()
                    }
                }
            )
    }

    private fun showAddAllowListDialog() {
        val ctx = context ?: return
        val input = EditText(ctx).apply {
            hint = getString(R.string.adblock_allowlist_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.adblock_allowlist_add)
            .setViewWithDialogMargins(input)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val raw = input.text?.toString()?.trim().orEmpty()
                val normalizedUrl = if (raw.contains("://")) raw else "https://$raw"
                val host = normalizedUrl.toHttpUrlOrNull()?.host
                if (!host.isNullOrBlank()) {
                    allowListModel.addUrlToAllowList("https://$host")
                    showAllowListManager()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    companion object {
        private const val AD_HOSTS_FILE = "local_hosts.txt"
        private const val TEXT_MIME_TYPE = "text/*"

        private const val SUGGESTED_EASYLIST_URL = "https://easylist.to/easylist/easylist.txt"
        private const val SUGGESTED_EASYPRIVACY_URL = "https://easylist.to/easyprivacy/easyprivacy.txt"
        private const val SUGGESTED_STEVENBLACK_URL =
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        private const val SUGGESTED_ADAWAY_URL = "https://adaway.org/hosts.txt"
    }
}
