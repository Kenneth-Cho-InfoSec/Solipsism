package com.arcturus.browser.settings.fragment

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.browser.download.CustomDownloadManager
import com.arcturus.browser.browser.proxy.ProxyChoice
import com.arcturus.browser.constant.SCHEME_BLANK
import com.arcturus.browser.constant.SCHEME_BOOKMARKS
import com.arcturus.browser.constant.SCHEME_HOMEPAGE
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.extensions.color
import com.arcturus.browser.extensions.withSingleChoiceItems
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.html.homepage.HomepageSource
import com.arcturus.browser.search.SearchEngineProvider
import com.arcturus.browser.search.SearchEngineDisplayNames
import com.arcturus.browser.search.Suggestions
import com.arcturus.browser.search.engine.BaseSearchEngine
import com.arcturus.browser.search.engine.CustomSearch
import com.arcturus.browser.utils.FileUtils
import com.arcturus.browser.utils.ProxyUtils
import com.arcturus.browser.utils.ThemeUtils
import com.arcturus.browser.i18n.TranslationOverrides
import android.app.Activity
import android.net.Uri
import androidx.core.net.toUri
import android.os.Bundle
import android.os.Environment
import android.text.InputFilter
import java.util.Locale
import android.view.LayoutInflater
import android.webkit.URLUtil
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import javax.inject.Inject

/**
 * The general settings of the app.
 */
open class GeneralSettingsFragment : AbstractSettingsFragment() {

    @Inject lateinit var searchEngineProvider: SearchEngineProvider
    @Inject lateinit var userPreferences: UserPreferences

    private val customLanguagePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        loadCustomLanguage(uri)
    }

    override fun providePreferencesXmlResource() = R.xml.preference_general

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        clickableDynamicPreference(
            preference = SETTINGS_LANGUAGE,
            summary = currentLanguageName(),
            onClick = ::showLanguagePicker
        )

        val overrideCount = TranslationOverrides.count(requireContext())
        clickablePreference(
            preference = SETTINGS_CUSTOM_LANGUAGE,
            summary = if (overrideCount == 0) {
                getString(R.string.settings_custom_language_summary)
            } else {
                getString(R.string.settings_custom_language_loaded, overrideCount)
            },
            onClick = ::showCustomLanguageDialog
        )

        clickableDynamicPreference(
            preference = SETTINGS_PROXY,
            summary = userPreferences.proxyChoice.toSummary(),
            onClick = ::showProxyPicker
        )

        val displayAsPreference = clickableDynamicPreference(
            preference = SETTINGS_USER_AGENT,
            summary = choiceToUserAgent(userPreferences.userAgentChoice),
            onClick = ::showUserAgentChooserDialog
        )
        displayAsPreference.title = getString(
            R.string.display_as_current,
            choiceToUserAgent(userPreferences.userAgentChoice)
        )

        togglePreference(
            preference = SETTINGS_CHROMPATIBILITY,
            isChecked = userPreferences.chrompatibilityModeEnabled,
            summary = getString(R.string.chrompatibility_mode_summary),
            onCheckChange = { userPreferences.chrompatibilityModeEnabled = it }
        )

        clickableDynamicPreference(
            preference = SETTINGS_DOWNLOAD,
            summary = userPreferences.downloadDirectory,
            onClick = ::showDownloadLocationDialog
        )

        togglePreference(
            preference = SETTINGS_SAVE_IMAGES_AS_JPEG,
            isChecked = userPreferences.saveImagesAsJpeg,
            summary = getString(R.string.save_images_as_jpeg_summary),
            onCheckChange = { userPreferences.saveImagesAsJpeg = it }
        )

        togglePreference(
            preference = SETTINGS_CUSTOM_DOWNLOAD_MANAGER_ENABLED,
            isChecked = userPreferences.customDownloadManagerEnabled,
            onCheckChange = { userPreferences.customDownloadManagerEnabled = it }
        )

        clickableDynamicPreference(
            preference = SETTINGS_CUSTOM_DOWNLOAD_MANAGER,
            summary = selectedDownloadManagerSummary(),
            onClick = ::showCustomDownloadManagerPicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_HOME,
            summary = homePageUrlToDisplayTitle(userPreferences.homepage),
            onClick = ::showHomePageDialog
        )

        clickableDynamicPreference(
            preference = SETTINGS_SEARCH_ENGINE,
            summary = getSearchEngineSummary(searchEngineProvider.provideSearchEngine()),
            onClick = ::showSearchProviderDialog
        )

        clickableDynamicPreference(
            preference = SETTINGS_SUGGESTIONS,
            summary = searchSuggestionChoiceToTitle(Suggestions.from(userPreferences.searchSuggestionChoice)),
            onClick = ::showSearchSuggestionsDialog
        )

        togglePreference(
            preference = SETTINGS_IMAGES,
            isChecked = userPreferences.blockImagesEnabled,
            onCheckChange = { userPreferences.blockImagesEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_SAVEDATA,
            isChecked = userPreferences.saveDataEnabled,
            onCheckChange = { userPreferences.saveDataEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_JAVASCRIPT,
            isChecked = userPreferences.javaScriptEnabled,
            onCheckChange = { userPreferences.javaScriptEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_COLOR_MODE,
            isChecked = userPreferences.colorModeEnabled,
            onCheckChange = { userPreferences.colorModeEnabled = it }
        )
    }

    private fun languageSelection(): Triple<Array<String>, Array<String>, Int> {
        val entries = resources.getStringArray(R.array.language_entries)
        val values = resources.getStringArray(R.array.language_values)
        val selectedTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            .takeIf { it.isNotBlank() } ?: "system"
        val selectedIndex = values.indexOf(selectedTag).takeIf { it >= 0 } ?: 0
        return Triple(entries, values, selectedIndex)
    }

    private fun currentLanguageName(): String {
        val (entries, _, selectedIndex) = languageSelection()
        return entries[selectedIndex]
    }

    private fun showLanguagePicker(summaryUpdater: SummaryUpdater) {
        val (entries, values, selectedIndex) = languageSelection()

        BrowserDialog.showCustomDialog(requireActivity()) {
            setTitle(R.string.settings_language)
            setSingleChoiceItems(entries, selectedIndex) { _, which ->
                val languageTag = values[which]
                summaryUpdater.updateSummary(entries[which])
                AppCompatDelegate.setApplicationLocales(
                    if (languageTag == "system") LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(languageTag)
                )
            }
            setPositiveButton(R.string.action_ok, null)
        }
    }

    private fun showCustomLanguageDialog() {
        BrowserDialog.showCustomDialog(requireActivity()) {
            setTitle(R.string.settings_custom_language_format_title)
            setMessage(R.string.settings_custom_language_format_message)
            setPositiveButton(R.string.settings_custom_language_choose) { _, _ ->
                customLanguagePicker.launch(arrayOf("text/xml", "application/xml", "text/plain"))
            }
            if (TranslationOverrides.count(requireContext()) > 0) {
                setNeutralButton(R.string.settings_custom_language_clear) { _, _ ->
                    TranslationOverrides.clear(requireContext())
                    requireContext().toast(R.string.settings_custom_language_cleared)
                    requireActivity().recreate()
                }
            }
            setNegativeButton(R.string.action_cancel, null)
        }
    }

    private fun loadCustomLanguage(uri: Uri) {
        runCatching {
            requireContext().contentResolver.openInputStream(uri)
                ?.let { TranslationOverrides.import(requireContext(), it) }
                ?: error("could not open file")
        }.onSuccess { count ->
            Toast.makeText(
                requireContext(),
                getString(R.string.settings_custom_language_loaded, count),
                Toast.LENGTH_SHORT
            ).show()
            requireActivity().recreate()
        }.onFailure { error ->
            BrowserDialog.showCustomDialog(requireActivity()) {
                setTitle(R.string.settings_custom_language)
                setMessage(
                    getString(
                        R.string.settings_custom_language_invalid,
                        error.message ?: "Unknown error"
                    )
                )
                setPositiveButton(R.string.action_ok, null)
            }
        }
    }

    private fun ProxyChoice.label(
        choices: Array<String> = resources.getStringArray(R.array.proxy_choices_array)
    ): String = choices[when (this) {
        ProxyChoice.NONE -> 0
        ProxyChoice.ORBOT -> 1
        // ProxyChoice.I2P -> 2
        ProxyChoice.MANUAL -> 2
    }]

    private fun ProxyChoice.toSummary(): String = when (this) {
        ProxyChoice.MANUAL -> "${userPreferences.proxyHost}:${userPreferences.proxyPort}"
        else -> label()
    }

    private fun showProxyPicker(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(R.string.http_proxy)
            val choices = resources.getStringArray(R.array.proxy_choices_array)
            val values = ProxyChoice.entries.map { it to it.label(choices) }
            withSingleChoiceItems(values, userPreferences.proxyChoice) {
                updateProxyChoice(it, requireActivity(), summaryUpdater)
            }
            setPositiveButton(R.string.action_ok, null)
        }
    }

    private fun updateProxyChoice(
        choice: ProxyChoice,
        activity: Activity,
        summaryUpdater: SummaryUpdater
    ) {
        val sanitizedChoice = ProxyUtils.sanitizeProxyChoice(choice, activity)
        if (sanitizedChoice == ProxyChoice.MANUAL) {
            showManualProxyPicker(activity, summaryUpdater)
        }

        userPreferences.proxyChoice = sanitizedChoice
        summaryUpdater.updateSummary(sanitizedChoice.toSummary())
    }

    private fun showManualProxyPicker(activity: Activity, summaryUpdater: SummaryUpdater) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_manual_proxy, null)
        val eProxyHost = v.findViewById<TextView>(R.id.proxyHost)
        val eProxyPort = v.findViewById<TextView>(R.id.proxyPort)

        // Limit the number of characters since the port needs to be of type int
        // Use input filters to limit the EditText length and determine the max
        // length by using length of Int.MAX_VALUE
        val maxCharacters = Int.MAX_VALUE.toString().length
        eProxyPort.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(maxCharacters - 1))

        eProxyHost.text = userPreferences.proxyHost
        eProxyPort.text = String.format(Locale.ROOT, "%d", userPreferences.proxyPort)

        BrowserDialog.showCustomDialog(activity) {
            setTitle(R.string.manual_proxy)
            setView(v)
            setPositiveButton(R.string.action_ok) { _, _ ->
                val proxyHost = eProxyHost.text.toString()
                // Fallback to the current port if input is empty or exceeds Int.MAX_VALUE
                val proxyPort = eProxyPort.text.toString().toIntOrNull()
                    ?: userPreferences.proxyPort

                userPreferences.proxyHost = proxyHost
                userPreferences.proxyPort = proxyPort
                summaryUpdater.updateSummary("$proxyHost:$proxyPort")
            }
        }
    }

    private fun choiceToUserAgent(index: Int) = getString(
        when (index) {
            2 -> R.string.agent_desktop
            3 -> R.string.agent_mobile
            4 -> R.string.agent_custom
            5 -> R.string.agent_folding
            else -> R.string.agent_default
        }
    )

    private fun showUserAgentChooserDialog(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(resources.getString(R.string.display_as))
            setSingleChoiceItems(
                R.array.user_agent,
                userPreferences.userAgentChoice - 1
            ) { _, which ->
                userPreferences.userAgentChoice = which + 1
                val selectedLabel = choiceToUserAgent(userPreferences.userAgentChoice)
                summaryUpdater.updateSummary(selectedLabel)
                findPreference<androidx.preference.Preference>(SETTINGS_USER_AGENT)?.title =
                    getString(R.string.display_as_current, selectedLabel)
                if (which == 3) {
                    showCustomUserAgentPicker(summaryUpdater)
                }
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }
    }

    private fun showCustomUserAgentPicker(summaryUpdater: SummaryUpdater) {
        activity?.let {
            BrowserDialog.showEditText(
                it,
                R.string.display_as,
                R.string.display_as,
                userPreferences.userAgentString,
                R.string.action_ok
            ) { s ->
                userPreferences.userAgentString = s
                val selectedLabel = it.getString(R.string.agent_custom)
                summaryUpdater.updateSummary(selectedLabel)
                findPreference<androidx.preference.Preference>(SETTINGS_USER_AGENT)?.title =
                    it.getString(R.string.display_as_current, selectedLabel)
            }
        }
    }

    private fun showDownloadLocationDialog(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(resources.getString(R.string.title_download_location))
            val n: Int =
                if (userPreferences.downloadDirectory.contains(Environment.DIRECTORY_DOWNLOADS)) {
                    0
                } else {
                    1
                }

            setSingleChoiceItems(R.array.download_folder, n) { _, which ->
                when (which) {
                    0 -> {
                        userPreferences.downloadDirectory = FileUtils.DEFAULT_DOWNLOAD_PATH
                        summaryUpdater.updateSummary(FileUtils.DEFAULT_DOWNLOAD_PATH)
                    }

                    1 -> {
                        showCustomDownloadLocationPicker(summaryUpdater)
                    }
                }
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }
    }


    private fun showCustomDownloadLocationPicker(summaryUpdater: SummaryUpdater) {
        activity?.let { activity ->
            val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_edit_text, null)
            val getDownload = dialogView.findViewById<EditText>(R.id.dialog_edit_text)

            val errorColor = activity.color(R.color.error_red)
            val regularColor = ThemeUtils.getTextColor(activity)
            getDownload.setTextColor(regularColor)
            getDownload.doAfterTextChanged { text ->
                getDownload.setTextColor(
                    if (FileUtils.isWriteAccessAvailable(text?.toString().orEmpty())) {
                        regularColor
                    } else {
                        errorColor
                    }
                )
            }
            getDownload.setText(userPreferences.downloadDirectory)

            BrowserDialog.showCustomDialog(activity) {
                setTitle(R.string.title_download_location)
                setView(dialogView)
                setPositiveButton(R.string.action_ok) { _, _ ->
                    var text = getDownload.text.toString()
                    text = FileUtils.addNecessarySlashes(text)
                    userPreferences.downloadDirectory = text
                    summaryUpdater.updateSummary(text)
                }
            }
        }
    }

    private fun homePageUrlToDisplayTitle(url: String): String =
        BUILT_IN_HOMEPAGES.firstOrNull { it.first == url }?.let { getString(it.second) } ?: url

    private fun showHomePageDialog(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(R.string.home)
            val n = BUILT_IN_HOMEPAGES.indexOfFirst { it.first == userPreferences.homepage }
                .takeIf { it >= 0 } ?: BUILT_IN_HOMEPAGES.size

            setSingleChoiceItems(R.array.homepage, n) { _, which ->
                val builtIn = BUILT_IN_HOMEPAGES.getOrNull(which)
                if (builtIn != null) {
                    userPreferences.homepage = builtIn.first
                    userPreferences.homepageSource = HomepageSource.BUILT_IN.value
                    summaryUpdater.updateSummary(getString(builtIn.second))
                } else if (which == BUILT_IN_HOMEPAGES.size) {
                    showCustomHomePagePicker(summaryUpdater)
                }
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }
    }

    private fun showCustomHomePagePicker(summaryUpdater: SummaryUpdater) {
        val currentHomepage: String = if (!URLUtil.isAboutUrl(userPreferences.homepage)) {
            userPreferences.homepage
        } else {
            "https://www.google.com"
        }

        activity?.let {
            BrowserDialog.showEditText(
                it,
                R.string.title_custom_homepage,
                R.string.title_custom_homepage,
                currentHomepage,
                R.string.action_ok
            ) { url ->
                val uri = url.trim().toUri()
                if ((uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) {
                    userPreferences.homepage = uri.toString()
                    userPreferences.homepageSource = HomepageSource.DOMAIN.value
                    summaryUpdater.updateSummary(uri.toString())
                }
            }
        }
    }

    private fun getSearchEngineSummary(baseSearchEngine: BaseSearchEngine): String {
        return if (baseSearchEngine is CustomSearch) {
            baseSearchEngine.queryUrl
        } else {
            SearchEngineDisplayNames.get(requireContext(), baseSearchEngine.titleRes)
        }
    }

    private fun formatDownloadManagerLabel(packageName: String): String {
        val installed = CustomDownloadManager.installedLabel(requireContext(), packageName)
        return installed ?: "$packageName (${getString(R.string.custom_download_manager_unavailable)})"
    }

    private fun selectedDownloadManagerSummary(): String =
        getString(
            R.string.custom_download_manager_selected,
            formatDownloadManagerLabel(userPreferences.customDownloadManagerPackage)
        )

    private fun showCustomDownloadManagerPicker(summaryUpdater: SummaryUpdater) {
        val packageNames = userPreferences.customDownloadManagerPackages
            .split(',').map(String::trim)
            .filter { it.isNotEmpty() && CustomDownloadManager.isValidPackageName(it) }
            .distinct().toMutableList()
        val labels = packageNames.map(::formatDownloadManagerLabel).toMutableList()
        labels.add(getString(R.string.custom_download_manager_add))
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.custom_download_manager)
            .setSingleChoiceItems(labels.toTypedArray(), packageNames.indexOf(userPreferences.customDownloadManagerPackage)) { dialog, which ->
                if (which == packageNames.size) {
                    dialog.dismiss()
                    BrowserDialog.showEditText(
                        requireActivity(),
                        R.string.custom_download_manager_add,
                        R.string.custom_download_manager_add_hint,
                        R.string.action_ok
                    ) { input ->
                        val packageName = input.trim()
                        if (!CustomDownloadManager.isValidPackageName(packageName) || CustomDownloadManager.installedLabel(requireContext(), packageName) == null) {
                            activity?.toast(R.string.custom_download_manager_invalid_package)
                        } else {
                            packageNames.add(packageName)
                            userPreferences.customDownloadManagerPackages = packageNames.joinToString(",")
                            userPreferences.customDownloadManagerPackage = packageName
                            summaryUpdater.updateSummary(selectedDownloadManagerSummary())
                        }
                    }
                } else {
                    userPreferences.customDownloadManagerPackage = packageNames[which]
                    summaryUpdater.updateSummary(selectedDownloadManagerSummary())
                    dialog.dismiss()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSearchProviderDialog(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(resources.getString(R.string.title_search_engine))

            val searchEngineList = searchEngineProvider.provideAllSearchEngines()

            val chars = searchEngineList
                .map { SearchEngineDisplayNames.get(requireContext(), it.titleRes) }
                .toTypedArray()

            val n = userPreferences.searchChoice

            setSingleChoiceItems(chars, n) { _, which ->
                val searchEngine = searchEngineList[which]

                // Store the search engine preference
                val preferencesIndex =
                    searchEngineProvider.mapSearchEngineToPreferenceIndex(searchEngine)
                userPreferences.searchChoice = preferencesIndex

                if (searchEngine is CustomSearch) {
                    // Show the URL picker
                    showCustomSearchDialog(searchEngine, summaryUpdater)
                } else {
                    // Set the new search engine summary
                    summaryUpdater.updateSummary(getSearchEngineSummary(searchEngine))
                }
            }
            setPositiveButton(R.string.action_ok, null)
        }
    }

    private fun showCustomSearchDialog(customSearch: CustomSearch, summaryUpdater: SummaryUpdater) {
        activity?.let {
            BrowserDialog.showEditText(
                it,
                R.string.search_engine_custom,
                R.string.search_engine_custom,
                userPreferences.searchUrl,
                R.string.action_ok
            ) { searchUrl ->
                userPreferences.searchUrl = searchUrl
                summaryUpdater.updateSummary(getSearchEngineSummary(customSearch))
            }

        }
    }

    private fun searchSuggestionChoiceToTitle(choice: Suggestions): String =
        when (choice) {
            Suggestions.NONE -> getString(R.string.search_suggestions_off)
            Suggestions.GOOGLE -> "Google"
            Suggestions.DUCK -> "DuckDuckGo"
            Suggestions.BAIDU -> "Baidu"
            Suggestions.NAVER -> "Naver"
        }

    private fun showSearchSuggestionsDialog(summaryUpdater: SummaryUpdater) {
        BrowserDialog.showCustomDialog(activity) {
            setTitle(resources.getString(R.string.search_suggestions))

            val currentChoice = SUGGESTION_CHOICES.indexOf(
                Suggestions.from(userPreferences.searchSuggestionChoice)
            )

            setSingleChoiceItems(R.array.suggestions, currentChoice) { _, which ->
                val suggestionsProvider = SUGGESTION_CHOICES.getOrElse(which) { Suggestions.DUCK }
                userPreferences.searchSuggestionChoice = suggestionsProvider.index
                summaryUpdater.updateSummary(searchSuggestionChoiceToTitle(suggestionsProvider))
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }
    }

    companion object {
        private val BUILT_IN_HOMEPAGES = listOf(
            SCHEME_HOMEPAGE to R.string.action_homepage,
            SCHEME_BLANK to R.string.action_blank,
            SCHEME_BOOKMARKS to R.string.action_bookmarks
        )
        private val SUGGESTION_CHOICES = listOf(
            Suggestions.GOOGLE,
            Suggestions.DUCK,
            Suggestions.BAIDU,
            Suggestions.NAVER,
            Suggestions.NONE
        )

        private const val SETTINGS_LANGUAGE = "app_language"
        private const val SETTINGS_CUSTOM_LANGUAGE = "custom_language_xml"
        private const val SETTINGS_PROXY = "proxy"
        private const val SETTINGS_IMAGES = "cb_images"
        private const val SETTINGS_SAVEDATA = "savedata"
        private const val SETTINGS_JAVASCRIPT = "cb_javascript"
        private const val SETTINGS_COLOR_MODE = "cb_colormode"
        private const val SETTINGS_USER_AGENT = "agent"
        private const val SETTINGS_CHROMPATIBILITY = "chrompatibility_mode"
        private const val SETTINGS_DOWNLOAD = "download"
        private const val SETTINGS_SAVE_IMAGES_AS_JPEG = "save_images_as_jpeg"
        private const val SETTINGS_CUSTOM_DOWNLOAD_MANAGER_ENABLED = "custom_download_manager_enabled"
        private const val SETTINGS_CUSTOM_DOWNLOAD_MANAGER = "custom_download_manager"
        private const val SETTINGS_HOME = "home"
        private const val SETTINGS_SEARCH_ENGINE = "search"
        private const val SETTINGS_SUGGESTIONS = "suggestions_choice"
    }
}
