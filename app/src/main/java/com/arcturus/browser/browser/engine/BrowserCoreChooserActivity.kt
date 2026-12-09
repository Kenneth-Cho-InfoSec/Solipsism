package com.arcturus.browser.browser.engine

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.FrameLayout
import android.widget.ArrayAdapter
import android.widget.Filter
import android.widget.GridLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.net.toUri
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.arcturus.browser.AccentPalette
import com.arcturus.browser.AppTheme
import com.arcturus.browser.DefaultBrowserActivity
import com.arcturus.browser.R
import com.arcturus.browser.ThemeApplication
import com.arcturus.browser.browser.ui.ArcturusRailPosition
import com.arcturus.browser.browser.DonationPromptPreferences
import com.arcturus.browser.device.ScreenSize
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.settings.activity.SettingsActivity
import com.arcturus.browser.settings.fragment.AccessibilitySettingsFragment
import com.arcturus.browser.search.SearchEngineProvider
import com.arcturus.browser.search.SearchEngineDisplayNames
import com.arcturus.browser.search.Suggestions
import com.arcturus.browser.search.engine.DuckSearch
import com.arcturus.browser.utils.NavigationSecurity
import com.arcturus.browser.utils.openUrlInOwnBrowser

/** First-run setup flow and settings entry point for the global browser-core choice. */
class BrowserCoreChooserActivity : AppCompatActivity() {
    private lateinit var preferences: BrowserCorePreferences
    private lateinit var userPreferences: UserPreferences
    private lateinit var enginePackage: AntaresEnginePackage
    private lateinit var statusView: TextView
    private lateinit var explanationView: TextView
    private lateinit var continueButton: MaterialButton
    private lateinit var webViewCard: MaterialCardView
    private lateinit var antaresCard: MaterialCardView

    private var selectedCore = BrowserCore.WEBVIEW
    private var selectedAccent = AccentPalette.TEAL
    private var selectedTheme = AppTheme.LIGHT
    private var selectedSearchIndex = SearchEngineProvider.DEFAULT_SEARCH_ENGINE_INDEX
    private var currentStep = SetupStep.CORE
    private var launchBrowserAfterChoice = true

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        ThemeApplication.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        preferences = BrowserCorePreferences(applicationContext)
        userPreferences = UserPreferences(
            getSharedPreferences(USER_PREFERENCES, MODE_PRIVATE),
            ScreenSize(applicationContext)
        )
        enginePackage = AntaresEnginePackage(applicationContext)
        launchBrowserAfterChoice = !intent.getBooleanExtra(EXTRA_MANAGE_ONLY, false)

        if (launchBrowserAfterChoice && preferences.onboardingComplete && selectionIsUsable()) {
            launchBrowser()
            return
        }

        currentStep = savedInstanceState
            ?.getString(STATE_STEP)
            ?.let(SetupStep::valueOf)
            ?: if (launchBrowserAfterChoice) SetupStep.APPEARANCE else SetupStep.CORE
        selectedCore = savedInstanceState
            ?.getString(STATE_CORE)
            ?.let(BrowserCore::valueOf)
            ?: preferences.selectedCore
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = navigateBack()
            }
        )
        showCurrentStep()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_STEP, currentStep.name)
        outState.putString(STATE_CORE, selectedCore.name)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (currentStep == SetupStep.CORE && ::statusView.isInitialized) updateStatus()
    }

    private fun showCurrentStep() {
        when (currentStep) {
            SetupStep.APPEARANCE -> showAppearanceStep()
            SetupStep.RAIL -> showRailStep()
            SetupStep.CORE -> showCoreStep()
            SetupStep.SEARCH -> showSearchStep()
        }
    }

    private fun showAppearanceStep() {
        currentStep = SetupStep.APPEARANCE
        setContentView(R.layout.activity_onboarding_appearance)
        bindBackNavigation()
        val themeChoices = themeChoices()
        val themeField = findViewById<MaterialAutoCompleteTextView>(R.id.onboarding_theme)
        val systemAccent = findViewById<MaterialSwitch>(R.id.onboarding_match_system_accent)
        val accentGrid = findViewById<GridLayout>(R.id.onboarding_accent_grid)
        selectedAccent = AccentPalette.fromValue(userPreferences.accentPalette)
        selectedTheme = userPreferences.useTheme
        findViewById<View>(R.id.onboarding_brand_icon).setOnLongClickListener { icon ->
            icon.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            startAntaresQuickStart()
            true
        }
        findViewById<View>(R.id.onboarding_language_button).setOnClickListener {
            showOnboardingLanguagePicker()
        }
        findViewById<View>(R.id.onboarding_accessibility_button).setOnClickListener {
            startActivity(
                Intent(this, SettingsActivity::class.java)
                    .putExtra(
                        SettingsActivity.EXTRA_INITIAL_FRAGMENT,
                        AccessibilitySettingsFragment::class.java.name
                    )
                    .putExtra(SettingsActivity.EXTRA_RETURN_TO_CALLER, true)
            )
        }

        themeField.setAdapter(
            UnfilteredDropdownAdapter(this, themeChoices.map(ThemeChoice::title))
        )
        themeField.setText(themeChoices.first { it.theme == selectedTheme }.title, false)
        themeField.setOnItemClickListener { _, _, position, _ ->
            val newTheme = themeChoices[position].theme
            if (newTheme == userPreferences.useTheme) return@setOnItemClickListener
            selectedTheme = newTheme
            if (selectedTheme == AppTheme.SYSTEM && systemAccent.isEnabled) {
                systemAccent.isChecked = true
            }
            saveAppearancePreferences(systemAccent)
            themeField.dismissDropDown()
            themeField.clearFocus()
            recreate()
        }
        systemAccent.isChecked = userPreferences.matchSystemAccent
        systemAccent.isEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        populateAccentGrid(accentGrid, systemAccent)
        systemAccent.setOnCheckedChangeListener { _, _ -> populateAccentGrid(accentGrid, systemAccent) }

        findViewById<MaterialButton>(R.id.onboarding_appearance_continue).setOnClickListener {
            saveAppearancePreferences(systemAccent)
            currentStep = SetupStep.RAIL
            recreate()
        }
    }

    private fun saveAppearancePreferences(systemAccent: MaterialSwitch) {
        userPreferences.useTheme = selectedTheme
        userPreferences.accentPalette = selectedAccent.ordinal
        userPreferences.matchSystemAccent =
            selectedTheme == AppTheme.SYSTEM || systemAccent.isChecked
    }

    private fun populateAccentGrid(grid: GridLayout, systemAccent: MaterialSwitch) {
        grid.removeAllViews()
        AccentPalette.entries.forEach { palette ->
            val cell = FrameLayout(this).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 64.dp
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
                contentDescription = getString(
                    R.string.settings_accent_palette_name,
                    accentName(palette)
                )
                isClickable = true
                isFocusable = true
            }
            cell.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(44.dp, 44.dp, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.previewColor)
                    setStroke(
                        if (palette == selectedAccent && !systemAccent.isChecked) 4.dp else 1.dp,
                        if (palette == selectedAccent && !systemAccent.isChecked) {
                            MaterialColors.getColor(cell, com.google.android.material.R.attr.colorOnSurface)
                        } else {
                            Color.TRANSPARENT
                        }
                    )
                }
            })
            cell.setOnClickListener {
                selectedAccent = palette
                if (systemAccent.isChecked) {
                    systemAccent.isChecked = false
                } else {
                    populateAccentGrid(grid, systemAccent)
                }
            }
            grid.addView(cell)
        }
    }

    private fun showRailStep() {
        currentStep = SetupStep.RAIL
        setContentView(R.layout.activity_onboarding_rail_position)
        bindBackNavigation()
        val railBindings = listOf(
            ArcturusRailPosition.LEFT to R.id.onboarding_rail_left,
            ArcturusRailPosition.RIGHT to R.id.onboarding_rail_right,
            ArcturusRailPosition.TOP to R.id.onboarding_rail_top,
            ArcturusRailPosition.BOTTOM to R.id.onboarding_rail_bottom
        )
        val railChoices = findViewById<RadioGroup>(R.id.onboarding_rail_choices)
        railChoices.check(
            railBindings.first { it.first == userPreferences.arcturusRailPosition }.second
        )
        findViewById<MaterialButton>(R.id.onboarding_rail_continue).setOnClickListener {
            val checkedId = railChoices.checkedRadioButtonId
            val position = railBindings.firstOrNull { it.second == checkedId }?.first
                ?: ArcturusRailPosition.LEFT
            userPreferences.arcturusRailPosition = position
            userPreferences.arcturusRailOnLeft = position != ArcturusRailPosition.RIGHT
            currentStep = SetupStep.CORE
            showCoreStep()
        }
    }

    private fun showCoreStep() {
        currentStep = SetupStep.CORE
        setContentView(R.layout.activity_browser_core_chooser)
        bindBackNavigation()
        statusView = findViewById(R.id.browser_core_antares_status)
        explanationView = findViewById(R.id.browser_core_explanation)
        continueButton = findViewById(R.id.browser_core_continue)
        webViewCard = findViewById(R.id.browser_core_webview_card)
        antaresCard = findViewById(R.id.browser_core_antares_card)

        webViewCard.setOnClickListener { selectCore(BrowserCore.WEBVIEW) }
        antaresCard.setOnClickListener { selectCore(BrowserCore.ANTARES) }
        selectCore(selectedCore)
        continueButton.setOnClickListener { confirmSelection() }
        updateEngineModeExplanation()
        updateStatus()
    }

    private fun confirmSelection() {
        if (selectedCore == BrowserCore.WEBVIEW) {
            if (!launchBrowserAfterChoice) {
                commitSelection(BrowserCore.WEBVIEW)
                return
            }
            currentStep = SetupStep.SEARCH
            showSearchStep()
            return
        }
        val status = enginePackage.status()
        if (!status.usable) {
            openAntaresListing()
            return
        }
        enforceDuckDuckGoForAntares()
        commitSelection(BrowserCore.ANTARES)
    }

    private fun selectCore(core: BrowserCore) {
        selectedCore = core
        val webViewSelected = core == BrowserCore.WEBVIEW
        webViewCard.isChecked = webViewSelected
        antaresCard.isChecked = !webViewSelected
        updateStatus()
    }

    private fun showSearchStep() {
        currentStep = SetupStep.SEARCH
        setContentView(R.layout.activity_onboarding_search_engine)
        bindBackNavigation()
        val choices = searchChoices()
        selectedSearchIndex = userPreferences.searchChoice
            .takeIf { saved -> choices.any { it.index == saved } }
            ?: SearchEngineProvider.DEFAULT_SEARCH_ENGINE_INDEX
        val searchField =
            findViewById<MaterialAutoCompleteTextView>(R.id.onboarding_search_engine)
        searchField.setAdapter(
            UnfilteredDropdownAdapter(this, choices.map(SearchChoice::title))
        )
        searchField.setText(choices.first { it.index == selectedSearchIndex }.title, false)
        searchField.setOnItemClickListener { _, _, position, _ ->
            selectedSearchIndex = choices[position].index
        }
        findViewById<MaterialButton>(R.id.onboarding_search_continue).setOnClickListener {
            userPreferences.searchChoice = selectedSearchIndex
            userPreferences.searchSuggestionChoice = suggestionForSearch(selectedSearchIndex).index
            commitSelection(BrowserCore.WEBVIEW)
        }
    }

    private fun enforceDuckDuckGoForAntares() {
        userPreferences.searchChoice = SearchEngineProvider.DEFAULT_SEARCH_ENGINE_INDEX
        userPreferences.searchUrl = DuckSearch().queryUrl
        userPreferences.searchSuggestionChoice = Suggestions.DUCK.index
        Toast.makeText(
            this,
            R.string.browser_core_antares_duckduckgo_message,
            Toast.LENGTH_LONG
        ).show()
    }

    /**
     * Standalone copy of the General settings language picker so onboarding can switch
     * locales without leaving the setup flow.
     */
    private fun showOnboardingLanguagePicker() {
        val entries = resources.getStringArray(R.array.language_entries)
        val values = resources.getStringArray(R.array.language_values)
        val selectedTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            .takeIf { it.isNotBlank() } ?: "system"
        val selectedIndex = values.indexOf(selectedTag).takeIf { it >= 0 } ?: 0

        BrowserDialog.showCustomDialog(this) {
            setTitle(R.string.settings_language)
            setSingleChoiceItems(entries, selectedIndex) { dialog, which ->
                val languageTag = values[which]
                AppCompatDelegate.setApplicationLocales(
                    if (languageTag == "system") LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(languageTag)
                )
                dialog.dismiss()
            }
        }
    }

    /**
     * Hidden one-gesture path for experienced users who already have Antares installed. It resets
     * only choices offered by onboarding, never personal browsing data or privacy preferences.
     */
    private fun startAntaresQuickStart() {
        if (!enginePackage.status().usable) {
            openAntaresListing()
            return
        }
        userPreferences.useTheme = AppTheme.BLACK
        userPreferences.accentPalette = AccentPalette.TEAL.ordinal
        userPreferences.matchSystemAccent = false
        userPreferences.arcturusRailPosition = ArcturusRailPosition.RIGHT
        userPreferences.arcturusRailOnLeft = false
        enforceDuckDuckGoForAntares()
        getSharedPreferences(DonationPromptPreferences.FILE_NAME, MODE_PRIVATE).edit {
            putBoolean(DonationPromptPreferences.KEY_SHOWN, true)
        }
        preferences.select(BrowserCore.ANTARES)
        launchBrowser(OnboardingStarterTabs.urls)
    }

    private fun commitSelection(core: BrowserCore) {
        if (launchBrowserAfterChoice) {
            preferences.select(core)
            launchBrowser()
        } else {
            if (preferences.forceSameEngine) {
                // The broadcast switches every open tab; keep the stored default in sync so new
                // tabs continue to use the engine the user just chose.
                preferences.select(core)
            }
            sendBroadcast(
                Intent(BrowserCoreSwitchRequest.ACTION)
                    .setPackage(packageName)
                    .putExtra(BrowserCoreSwitchRequest.EXTRA_CORE, core.preferenceValue)
            )
            finish()
        }
    }

    private fun updateEngineModeExplanation() {
        explanationView.setText(
            if (preferences.forceSameEngine) {
                R.string.browser_core_explanation
            } else {
                R.string.browser_core_explanation_per_tab
            }
        )
    }

    private fun updateStatus() {
        val status = enginePackage.status()
        statusView.text = when {
            status.usable -> getString(
                R.string.browser_core_antares_ready,
                status.versionName.orEmpty()
            )
            !status.installed -> getString(R.string.browser_core_antares_not_installed)
            !status.platformSupported -> getString(R.string.browser_core_antares_unsupported)
            !status.trusted -> getString(R.string.browser_core_antares_not_trusted)
            else -> status.reason ?: getString(R.string.browser_core_antares_unavailable)
        }
        continueButton.setText(
            when {
                selectedCore == BrowserCore.ANTARES && !status.usable ->
                    R.string.browser_core_install_antares
                selectedCore == BrowserCore.WEBVIEW -> R.string.onboarding_next
                else -> R.string.browser_core_continue
            }
        )
    }

    private fun selectionIsUsable(): Boolean = when (preferences.selectedCore) {
        BrowserCore.WEBVIEW -> true
        BrowserCore.ANTARES -> enginePackage.status().usable
    }

    private fun openAntaresListing() {
        openUrlInOwnBrowser("https://github.com/Kenneth-Cho-InfoSec/Antares/releases")
    }

    private fun launchBrowser(starterUrls: ArrayList<String>? = null) {
        // Rebuild as a brand-new explicit intent carrying only validated fields.
        // Forwarding `Intent(intent)` verbatim trips StrictMode's
        // UnsafeIntentLaunchViolation and risks smuggling ClipData / URI grants
        // from the external VIEW intent into the privileged browser task.
        val incomingData = intent.dataString
            ?.let(NavigationSecurity::sanitizeUserInput)
            ?.takeIf(NavigationSecurity::isAllowedFromExternalIntent)
        val forwarded = Intent(Intent.ACTION_VIEW).apply {
            setClass(this@BrowserCoreChooserActivity, DefaultBrowserActivity::class.java)
            if (incomingData != null) data = incomingData.toUri()
            starterUrls
                ?.mapNotNull(NavigationSecurity::sanitizeUserInput)
                ?.filter(NavigationSecurity::isAllowedFromExternalIntent)
                ?.let { putStringArrayListExtra(OnboardingStarterTabs.EXTRA_URLS, ArrayList(it)) }
            addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT or Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP)
        }
        startActivity(forwarded)
        finish()
    }

    private fun bindBackNavigation() {
        val root = findViewById<View>(R.id.onboarding_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            view.updatePadding(
                top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
        findViewById<MaterialToolbar>(R.id.onboarding_top_app_bar)
            .setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    private fun navigateBack() {
        when (currentStep) {
            SetupStep.APPEARANCE -> finish()
            SetupStep.RAIL -> showAppearanceStep()
            SetupStep.CORE -> {
                if (launchBrowserAfterChoice) showRailStep() else finish()
            }
            SetupStep.SEARCH -> showCoreStep()
        }
    }

    private fun searchChoices(): List<SearchChoice> = listOf(
        SearchChoice(7, "DuckDuckGo (Recommended)")
    ) + listOf(
        1 to R.string.search_engine_google,
        2 to R.string.search_engine_ask,
        3 to R.string.search_engine_bing,
        4 to R.string.search_engine_yahoo,
        5 to R.string.search_engine_startpage,
        6 to R.string.search_engine_startpage_mobile,
        8 to R.string.search_engine_duckduckgo_lite,
        9 to R.string.search_engine_baidu,
        10 to R.string.search_engine_yandex,
        11 to R.string.search_engine_naver
    ).map { (index, titleRes) ->
        SearchChoice(index, SearchEngineDisplayNames.get(this, titleRes))
    }

    private fun themeChoices(): List<ThemeChoice> = listOf(
        ThemeChoice(AppTheme.LIGHT, getString(R.string.light_theme)),
        ThemeChoice(AppTheme.DARK, getString(R.string.dark_theme)),
        ThemeChoice(AppTheme.BLACK, getString(R.string.black_theme)),
        ThemeChoice(AppTheme.SYSTEM, getString(R.string.system_theme))
    )

    private fun suggestionForSearch(searchIndex: Int): Suggestions = when (searchIndex) {
        1 -> Suggestions.GOOGLE
        7, 8 -> Suggestions.DUCK
        9 -> Suggestions.BAIDU
        11 -> Suggestions.NAVER
        else -> Suggestions.NONE
    }

    private fun accentName(palette: AccentPalette): String = getString(
        when (palette) {
            AccentPalette.TEAL -> R.string.settings_accent_teal
            AccentPalette.BLUE -> R.string.settings_accent_blue
            AccentPalette.INDIGO -> R.string.settings_accent_indigo
            AccentPalette.PURPLE -> R.string.settings_accent_purple
            AccentPalette.PINK -> R.string.settings_accent_pink
            AccentPalette.RED -> R.string.settings_accent_red
            AccentPalette.ORANGE -> R.string.settings_accent_orange
            AccentPalette.GREEN -> R.string.settings_accent_green
        }
    )

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private data class SearchChoice(val index: Int, val title: String)

    private data class ThemeChoice(val theme: AppTheme, val title: String)

    private class UnfilteredDropdownAdapter(
        context: Context,
        private val items: List<String>
    ) : ArrayAdapter<String>(
        context,
        R.layout.item_dropdown_simple,
        items
    ) {
        private val unfiltered = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults =
                FilterResults().apply {
                    values = items
                    count = items.size
                }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                notifyDataSetChanged()
            }

            override fun convertResultToString(resultValue: Any?): CharSequence =
                resultValue?.toString().orEmpty()
        }

        override fun getFilter(): Filter = unfiltered
    }

    private enum class SetupStep {
        APPEARANCE,
        RAIL,
        CORE,
        SEARCH
    }

    companion object {
        const val EXTRA_MANAGE_ONLY = "manage_only"
        private const val USER_PREFERENCES = "settings"
        private const val STATE_STEP = "setup_step"
        private const val STATE_CORE = "setup_core"
    }
}
