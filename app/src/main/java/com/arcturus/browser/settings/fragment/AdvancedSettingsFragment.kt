package com.arcturus.browser.settings.fragment

import com.arcturus.browser.Capabilities
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.browser.search.SearchBoxDisplayChoice
import com.arcturus.browser.browser.view.RenderingMode
import com.arcturus.browser.constant.TEXT_ENCODINGS
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.withSingleChoiceItems
import com.arcturus.browser.isSupported
import com.arcturus.browser.preference.UserPreferences
import android.os.Bundle
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import javax.inject.Inject

/**
 * The advanced settings of the app.
 */
class AdvancedSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences

    override fun providePreferencesXmlResource() = R.xml.preference_advanced

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        clickableDynamicPreference(
            preference = SETTINGS_RENDERING_MODE,
            summary = userPreferences.renderingMode.toDisplayString(),
            onClick = { summaryUpdater ->
                showSingleChoicePicker(
                    titleRes = R.string.rendering_mode,
                    items = RenderingMode.entries,
                    currentItem = userPreferences.renderingMode,
                    summaryUpdater = summaryUpdater,
                    displayString = { it.toDisplayString() },
                    onSelect = { userPreferences.renderingMode = it }
                )
            }
        )

        clickableDynamicPreference(
            preference = SETTINGS_TEXT_ENCODING,
            summary = userPreferences.textEncoding,
            onClick = { summaryUpdater ->
                showSingleChoicePicker(
                    titleRes = R.string.text_encoding,
                    items = TEXT_ENCODINGS.asList(),
                    currentItem = userPreferences.textEncoding,
                    summaryUpdater = summaryUpdater,
                    displayString = { it },
                    onSelect = { userPreferences.textEncoding = it }
                )
            }
        )

        clickableDynamicPreference(
            preference = SETTINGS_URL_CONTENT,
            summary = userPreferences.urlBoxContentChoice.toDisplayString(),
            onClick = { summaryUpdater ->
                showSingleChoicePicker(
                    titleRes = R.string.url_contents,
                    items = SearchBoxDisplayChoice.entries,
                    currentItem = userPreferences.urlBoxContentChoice,
                    summaryUpdater = summaryUpdater,
                    displayString = { it.toDisplayString() },
                    onSelect = { userPreferences.urlBoxContentChoice = it }
                )
            }
        )

        togglePreference(
            preference = SETTINGS_NEW_WINDOW,
            isChecked = userPreferences.popupsEnabled,
            onCheckChange = { userPreferences.popupsEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_BLOCK_AUTOMATIC_POPUPS,
            isChecked = userPreferences.blockAutomaticPopups,
            isEnabled = userPreferences.popupsEnabled,
            onCheckChange = { userPreferences.blockAutomaticPopups = it }
        )

        val incognitoCheckboxPreference = togglePreference(
            preference = SETTINGS_COOKIES_INCOGNITO,
            isEnabled = !Capabilities.FULL_INCOGNITO.isSupported,
            isChecked = if (Capabilities.FULL_INCOGNITO.isSupported) {
                userPreferences.cookiesEnabled
            } else {
                userPreferences.incognitoCookiesEnabled
            },
            summary = if (Capabilities.FULL_INCOGNITO.isSupported) {
                getString(R.string.incognito_cookies_pie)
            } else {
                null
            },
            onCheckChange = { userPreferences.incognitoCookiesEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_ENABLE_COOKIES,
            isChecked = userPreferences.cookiesEnabled,
            onCheckChange = {
                userPreferences.cookiesEnabled = it
                if (Capabilities.FULL_INCOGNITO.isSupported) {
                    incognitoCheckboxPreference.isChecked = it
                }
            }
        )

        togglePreference(
            preference = SETTINGS_RESTORE_TABS,
            isChecked = userPreferences.restoreLostTabsEnabled,
            onCheckChange = { userPreferences.restoreLostTabsEnabled = it }
        )

    }

    /**
     * Shows a single-choice dialog for [items] and updates [summaryUpdater] on selection.
     */
    private fun <T> showSingleChoicePicker(
        @StringRes titleRes: Int,
        items: List<T>,
        currentItem: T,
        summaryUpdater: SummaryUpdater,
        displayString: (T) -> String,
        onSelect: (T) -> Unit
    ) {
        activity?.let(::MaterialAlertDialogBuilder)?.apply {
            setTitle(titleRes)
            withSingleChoiceItems(items.map { it to displayString(it) }, currentItem) {
                onSelect(it)
                summaryUpdater.updateSummary(displayString(it))
            }
            setPositiveButton(R.string.action_ok, null)
        }?.resizeAndShow()
    }

    private fun SearchBoxDisplayChoice.toDisplayString(): String {
        val stringArray = resources.getStringArray(R.array.url_content_array)
        return when (this) {
            SearchBoxDisplayChoice.DOMAIN -> stringArray[0]
            SearchBoxDisplayChoice.URL -> stringArray[1]
            SearchBoxDisplayChoice.TITLE -> stringArray[2]
        }
    }

    private fun RenderingMode.toDisplayString(): String = getString(
        when (this) {
            RenderingMode.NORMAL -> R.string.name_normal
            RenderingMode.INVERTED -> R.string.name_inverted
            RenderingMode.GRAYSCALE -> R.string.name_grayscale
            RenderingMode.INVERTED_GRAYSCALE -> R.string.name_inverted_grayscale
            RenderingMode.INCREASE_CONTRAST -> R.string.name_increase_contrast
        }
    )

    companion object {
        private const val SETTINGS_NEW_WINDOW = "allow_new_window"
        private const val SETTINGS_BLOCK_AUTOMATIC_POPUPS = "block_automatic_popups"
        private const val SETTINGS_ENABLE_COOKIES = "allow_cookies"
        private const val SETTINGS_COOKIES_INCOGNITO = "incognito_cookies"
        private const val SETTINGS_RESTORE_TABS = "restore_tabs"
        private const val SETTINGS_RENDERING_MODE = "rendering_mode"
        private const val SETTINGS_URL_CONTENT = "url_contents"
        private const val SETTINGS_TEXT_ENCODING = "text_encoding"
    }

}
