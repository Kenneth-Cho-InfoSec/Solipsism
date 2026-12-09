/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.settings.fragment

import com.arcturus.browser.AppTheme
import com.arcturus.browser.AccentPalette
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.extensions.withSingleChoiceItems
import com.arcturus.browser.utils.CustomFontManager
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.browser.ui.RailUtilityAction
import com.arcturus.browser.browser.ui.ArcturusRailPosition
import com.arcturus.browser.browser.ui.ChromeSurfaceStyle
import com.arcturus.browser.browser.ui.GestureAction
import com.arcturus.browser.browser.ui.RailMenuStudioActivity
import com.arcturus.browser.browser.ui.TabDrawerLayoutMode
import com.arcturus.browser.browser.ui.UiDensity
import com.arcturus.browser.browser.ui.UiThemePreset
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Spinner
import com.arcturus.browser.html.homepage.HomepageSource
import com.arcturus.browser.html.homepage.StaticHomepageSanitizer
import com.arcturus.browser.posttab.PeekButtonOrder
import com.arcturus.browser.posttab.PeekTapGestureMode
import android.net.Uri
import androidx.core.net.toUri
import android.os.Bundle
import android.content.Intent
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.text.InputType
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.SeekBar
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.color.MaterialColors
import com.google.android.material.switchmaterial.SwitchMaterial
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

open class DisplaySettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences
    private var wallpaperSummaryUpdater: SummaryUpdater? = null
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::copyHomepageWallpaper)
    }
    private var homepageSourceSummaryUpdater: SummaryUpdater? = null
    private val htmlHomepagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importStaticHomepage)
    }
    private val customFontPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importCustomFont)
    }

    override fun providePreferencesXmlResource() = R.xml.preference_display

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        // preferences storage
        clickableDynamicPreference(
            preference = SETTINGS_THEME,
            summary = userPreferences.useTheme.toDisplayString(),
            onClick = ::showThemePicker
        )

        clickablePreference(
            preference = SETTINGS_TEXTSIZE,
            onClick = ::showTextSizePicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_CUSTOM_FONT,
            summary = customFontSummary(),
            onClick = { customFontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) }
        )

        clickableDynamicPreference(
            preference = SETTINGS_HOMEPAGE_WALLPAPER,
            summary = userPreferences.homepageWallpaperMode.toWallpaperModeDisplayString(),
            onClick = ::showHomepageWallpaperPicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_HOMEPAGE_SOURCE,
            summary = homepageSourceDisplayName(),
            onClick = ::showHomepageSourcePicker
        )

        clickablePreference(
            preference = SETTINGS_HOMEPAGE_LAYOUT,
            onClick = ::showHomepageLayoutEditor
        )
        clickablePreference(
            preference = SETTINGS_HOMEPAGE_EDITOR,
            onClick = ::showHomepageCodeEditor
        )

        clickableDynamicPreference(
            preference = SETTINGS_ACCENT_PALETTE,
            summary = if (userPreferences.matchSystemAccent) {
                getString(R.string.settings_match_system_accent)
            } else {
                AccentPalette.fromValue(userPreferences.accentPalette).displayName()
            },
            // Keep the picker available while system matching is enabled; selecting a
            // swatch explicitly switches back to a user-selected palette.
            isEnabled = true,
            onClick = ::showAccentPalettePicker
        )
        togglePreference(
            preference = SETTINGS_MATCH_SYSTEM_ACCENT,
            isChecked = userPreferences.matchSystemAccent,
            isEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            summary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getString(R.string.settings_match_system_accent_summary)
            } else {
                getString(R.string.settings_match_system_accent_unavailable)
            },
            onCheckChange = {
                userPreferences.matchSystemAccent = it
                requireActivity().recreate()
            }
        )

        val timeFormatPreference = clickableDynamicPreference(
            preference = SETTINGS_HOMEPAGE_TIME_FORMAT,
            summary = userPreferences.homepageTimeFormat,
            onClick = ::showTimeFormatPicker
        )
        val dateFormatPreference = clickableDynamicPreference(
            preference = SETTINGS_HOMEPAGE_DATE_FORMAT,
            summary = userPreferences.homepageDateFormat,
            onClick = ::showDateFormatPicker
        )
        val opacityPreference = clickableDynamicPreference(
            preference = SETTINGS_HOMEPAGE_DATETIME_OPACITY,
            summary = getString(R.string.settings_homepage_opacity_summary, userPreferences.homepageDateTimeOpacity),
            onClick = ::showDateTimeOpacityPicker
        )
        val dateTimeControls = listOf(timeFormatPreference, dateFormatPreference, opacityPreference)
        togglePreference(
            preference = SETTINGS_HOMEPAGE_DATETIME_ENABLED,
            isChecked = userPreferences.homepageDateTimeEnabled,
            onCheckChange = { enabled -> dateTimeControls.forEach { it.isEnabled = enabled } }
        )
        togglePreference(
            preference = SETTINGS_HOMEPAGE_SHIELD_STATS,
            isChecked = userPreferences.homepageShowShieldStats,
            onCheckChange = { userPreferences.homepageShowShieldStats = it }
        )
        dateTimeControls.forEach { it.isEnabled = userPreferences.homepageDateTimeEnabled }

        clickableDynamicPreference(
            preference = SETTINGS_RAIL_POSITION,
            summary = userPreferences.arcturusRailPosition.toRailPositionDisplayString(),
            onClick = ::showRailPositionPicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_RAIL_SIZE,
            summary = userPreferences.arcturusRailSize.toRailSizeDisplayString(),
            onClick = ::showRailSizePicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_RAIL_UTILITY_ACTION,
            summary = getString(userPreferences.railUtilityAction.labelRes),
            onClick = ::showRailUtilityActionPicker
        )

        clickablePreference(SETTINGS_RAIL_MENU_STUDIO) {
            startActivity(Intent(requireContext(), RailMenuStudioActivity::class.java))
        }

        clickableDynamicPreference(
            preference = SETTINGS_SURFACE_GEOMETRY,
            summary = surfaceGeometrySummary(),
            onClick = ::showSurfaceGeometryStudio
        )

        clickableDynamicPreference(
            preference = SETTINGS_RAIL_BG_IMAGE,
            summary = backgroundImageSummary(
                userPreferences.railBackgroundImagePath,
                userPreferences.railBackgroundImageOpacity,
            ),
            onClick = { showBackgroundImageDialog(isRail = true, summaryUpdater = it) }
        )

        clickableDynamicPreference(
            preference = SETTINGS_SETTINGS_BG_IMAGE,
            summary = backgroundImageSummary(
                userPreferences.settingsBackgroundImagePath,
                userPreferences.settingsBackgroundImageOpacity,
            ),
            onClick = { showBackgroundImageDialog(isRail = false, summaryUpdater = it) }
        )

        clickableDynamicPreference(
            preference = SETTINGS_TAB_DRAWER_LAYOUT,
            summary = tabDrawerLayoutSummary(),
            onClick = ::showTabDrawerLayoutPicker
        )

        clickablePreference(SETTINGS_GESTURE_STUDIO) {
            showGestureStudio()
        }

        clickablePreference(SETTINGS_UI_THEME_PRESETS) {
            showUiThemePresetsDialog()
        }

        togglePreference(
            preference = SETTINGS_HIDESTATUSBAR,
            isChecked = userPreferences.hideStatusBarEnabled,
            onCheckChange = { userPreferences.hideStatusBarEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_FULLSCREEN,
            isChecked = userPreferences.fullScreenEnabled,
            onCheckChange = { userPreferences.fullScreenEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_HIDE_RAIL_IN_FULLSCREEN,
            isChecked = userPreferences.hideRailInFullscreen,
            onCheckChange = { userPreferences.hideRailInFullscreen = it }
        )

        togglePreference(
            preference = SETTINGS_RAIL_AUTO_HIDE,
            isChecked = userPreferences.railAutoHideOnScroll,
            summary = getString(R.string.rail_auto_hide_on_scroll_summary),
            onCheckChange = { userPreferences.railAutoHideOnScroll = it }
        )

        togglePreference(
            preference = SETTINGS_VIEWPORT,
            isChecked = userPreferences.useWideViewPortEnabled,
            onCheckChange = { userPreferences.useWideViewPortEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_OVERVIEWMODE,
            isChecked = userPreferences.overviewModeEnabled,
            onCheckChange = { userPreferences.overviewModeEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_REFLOW,
            isChecked = userPreferences.textReflowEnabled,
            onCheckChange = { userPreferences.textReflowEnabled = it }
        )

        togglePreference(
            preference = SETTINGS_BLACK_STATUS,
            isChecked = userPreferences.useBlackStatusBar,
            onCheckChange = { userPreferences.useBlackStatusBar = it }
        )

        val postTabChildKeys = listOf(
            "post_tab_peek_enabled",
            "post_tab_peek_external_only",
            "peek_button_order",
            "peek_tap_gesture_mode",
            "post_tab_trails_enabled",
            "post_tab_watchpins_enabled",
            "post_tab_crystallize_enabled",
        )
        fun syncPostTabChildren(enabled: Boolean) {
            postTabChildKeys.forEach { key ->
                findPreference<androidx.preference.Preference>(key)?.isEnabled = enabled
            }
        }
        togglePreference(
            preference = "post_tab_mode_enabled",
            isChecked = userPreferences.postTabModeEnabled,
            onCheckChange = {
                userPreferences.postTabModeEnabled = it
                syncPostTabChildren(it)
            }
        )
        togglePreference(
            preference = "post_tab_peek_enabled",
            isChecked = userPreferences.postTabPeekEnabled,
            onCheckChange = { userPreferences.postTabPeekEnabled = it }
        )
        togglePreference(
            preference = "post_tab_peek_external_only",
            isChecked = userPreferences.postTabPeekExternalOnly,
            onCheckChange = { userPreferences.postTabPeekExternalOnly = it }
        )
        clickableDynamicPreference(
            preference = "peek_button_order",
            summary = peekButtonOrderSummary(),
            onClick = { showPeekButtonOrderPicker() },
        )
        clickableDynamicPreference(
            preference = "peek_tap_gesture_mode",
            summary = getString(userPreferences.peekTapGesture.labelRes),
            onClick = { showPeekTapGestureModePicker() },
        )
        togglePreference(
            preference = "post_tab_trails_enabled",
            isChecked = userPreferences.postTabTrailsEnabled,
            onCheckChange = { userPreferences.postTabTrailsEnabled = it }
        )
        togglePreference(
            preference = "post_tab_watchpins_enabled",
            isChecked = userPreferences.postTabWatchpinsEnabled,
            onCheckChange = { userPreferences.postTabWatchpinsEnabled = it }
        )
        togglePreference(
            preference = "post_tab_crystallize_enabled",
            isChecked = userPreferences.postTabCrystallizeEnabled,
            onCheckChange = { userPreferences.postTabCrystallizeEnabled = it }
        )
        syncPostTabChildren(userPreferences.postTabModeEnabled)

    }

    private fun showPeekTapGestureModePicker() {
        val modes = PeekTapGestureMode.entries
        val labels = modes.map { getString(it.labelRes) }.toTypedArray()
        val current = modes.indexOf(userPreferences.peekTapGesture).coerceAtLeast(0)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_peek_tap_gesture_mode)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                val chosen = modes[which]
                userPreferences.peekTapGestureMode = chosen.id
                findPreference<androidx.preference.Preference>("peek_tap_gesture_mode")?.summary =
                    getString(chosen.labelRes)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun peekButtonOrderSummary(): String =
        userPreferences.peekButtonActions.joinToString(" · ") { getString(it.labelRes) }

    private fun showPeekButtonOrderPicker() {
        val context = requireContext()
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val actions = userPreferences.peekButtonActions.toMutableList()
        val tint = MaterialColors.getColor(
            requireView(),
            com.google.android.material.R.attr.colorOnSurface,
        )
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }

        fun arrowButton(
            iconRes: Int,
            description: String,
            enabled: Boolean,
            onClick: () -> Unit,
        ) = ImageButton(context).apply {
            setImageResource(iconRes)
            setColorFilter(tint)
            contentDescription = description
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.3f
            setBackgroundResource(R.drawable.arcturus_blend_button_background)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { onClick() }
        }

        lateinit var render: () -> Unit
        render = {
            rows.removeAllViews()
            actions.forEachIndexed { index, action ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                row.addView(ImageView(context).apply {
                    setImageResource(action.iconRes)
                    setColorFilter(tint)
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                })
                row.addView(TextView(context).apply {
                    text = getString(action.labelRes)
                    textSize = 16f
                    setTextColor(tint)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply { marginStart = dp(16) }
                })
                row.addView(
                    arrowButton(
                        R.drawable.ic_peek_arrow_up,
                        getString(R.string.settings_peek_button_move_up),
                        index > 0,
                    ) {
                        val moved = actions.removeAt(index)
                        actions.add(index - 1, moved)
                        render()
                    }
                )
                row.addView(
                    arrowButton(
                        R.drawable.ic_peek_arrow_down,
                        getString(R.string.settings_peek_button_move_down),
                        index < actions.lastIndex,
                    ) {
                        val moved = actions.removeAt(index)
                        actions.add(index + 1, moved)
                        render()
                    }
                )
                rows.addView(row)
            }
        }
        render()

        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_peek_button_order)
            .setView(rows)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                userPreferences.peekButtonOrder = PeekButtonOrder.encode(actions)
                findPreference<androidx.preference.Preference>("peek_button_order")?.summary =
                    peekButtonOrderSummary()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showTextSizePicker() {
        val maxValue = 5
        MaterialAlertDialogBuilder(requireActivity()).apply {
            val layoutInflater = requireActivity().layoutInflater
            val customView =
                (layoutInflater.inflate(R.layout.dialog_seek_bar, null) as LinearLayout).apply {
                    val text = TextView(activity).apply {
                        setText(R.string.untitled)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.WRAP_CONTENT
                        )
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    addView(text)
                    findViewById<SeekBar>(R.id.text_size_seekbar).apply {
                        setOnSeekBarChangeListener(TextSeekBarListener(text))
                        max = maxValue
                        progress = maxValue - userPreferences.textSize
                    }
                }
            setView(customView)
            setTitle(R.string.title_text_size)
            setPositiveButton(android.R.string.ok) { _, _ ->
                val seekBar = customView.findViewById<SeekBar>(R.id.text_size_seekbar)
                userPreferences.textSize = maxValue - seekBar.progress
            }
        }.resizeAndShow()
    }

    private fun customFontSummary(): String = userPreferences.customFontPath
        ?.let(::File)
        ?.takeIf(File::isFile)
        ?.name
        ?: getString(R.string.settings_custom_font_default)

    private fun importCustomFont(uri: Uri) {
        val context = requireContext()
        val target = File(context.filesDir, "custom-font.ttf")
        var temporary: File? = null
        try {
            temporary = File.createTempFile("custom-font-", ".tmp", context.cacheDir)
            check(
                copyUriBounded(uri, MAX_CUSTOM_FONT_BYTES, { "Font file is too large" }) {
                    temporary.outputStream()
                }
            ) { "Unable to read font file" }

            check(CustomFontManager.load(temporary.absolutePath) != null) { "Unsupported font file" }
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
            userPreferences.customFontPath = target.absolutePath
            findPreference<androidx.preference.Preference>(SETTINGS_CUSTOM_FONT)?.summary = customFontSummary()
            CustomFontManager.applyToViewTree(requireActivity().window.decorView, userPreferences.customFontPath)
        } catch (_: Exception) {
            temporary?.delete()
            Toast.makeText(context, R.string.settings_custom_font_invalid, Toast.LENGTH_LONG).show()
        }
    }

    private fun showThemePicker(summaryUpdater: SummaryUpdater) {
        val themes = AppTheme.entries
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.theme)
            .setSingleChoiceItems(
                themes.map { it.toDisplayString() }.toTypedArray(),
                themes.indexOf(userPreferences.useTheme)
            ) { dialog, which ->
                val selectedTheme = themes[which]
                if (selectedTheme != userPreferences.useTheme) {
                    userPreferences.useTheme = selectedTheme
                    summaryUpdater.updateSummary(selectedTheme.toDisplayString())
                    dialog.dismiss()
                    requireActivity().recreate()
                }
            }
            .setPositiveButton(R.string.action_ok, null)
            .resizeAndShow()
    }

    private fun showRailSizePicker(summaryUpdater: SummaryUpdater) {
        MaterialAlertDialogBuilder(requireActivity()).apply {
            setTitle(R.string.settings_rail_size)
            val values = listOf(
                RAIL_SIZE_SUPER_COMPACT,
                RAIL_SIZE_SMALL,
                RAIL_SIZE_MEDIUM,
                RAIL_SIZE_LARGE
            ).map { it to it.toRailSizeDisplayString() }
            withSingleChoiceItems(values, userPreferences.arcturusRailSize.coerceToKnownRailSize()) {
                userPreferences.arcturusRailSize = it
                summaryUpdater.updateSummary(it.toRailSizeDisplayString())
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }.resizeAndShow()
    }

    private fun showRailUtilityActionPicker(summaryUpdater: SummaryUpdater) {
        val actions = RailUtilityAction.values()
        MaterialAlertDialogBuilder(requireActivity()).apply {
            setTitle(R.string.settings_rail_utility_action)
            setSingleChoiceItems(
                actions.map { getString(it.labelRes) }.toTypedArray(),
                actions.indexOf(userPreferences.railUtilityAction)
            ) { dialog, which ->
                val selected = actions[which]
                userPreferences.railUtilityAction = selected
                summaryUpdater.updateSummary(getString(selected.labelRes))
                dialog.dismiss()
            }
            setPositiveButton(R.string.action_ok, null)
        }.resizeAndShow()
    }

    private fun showHomepageWallpaperPicker(summaryUpdater: SummaryUpdater) {
        wallpaperSummaryUpdater = summaryUpdater
        MaterialAlertDialogBuilder(requireActivity()).apply {
            setTitle(R.string.settings_homepage_wallpaper)
            val values = listOf(
                HOMEPAGE_WALLPAPER_DEFAULT,
                HOMEPAGE_WALLPAPER_CUSTOM,
                HOMEPAGE_WALLPAPER_BLACK
            ).map { it to it.toWallpaperModeDisplayString() }
            withSingleChoiceItems(values, userPreferences.homepageWallpaperMode.coerceToKnownWallpaperMode()) {
                when (it) {
                    HOMEPAGE_WALLPAPER_CUSTOM -> wallpaperPicker.launch(arrayOf("image/*"))
                    else -> {
                        userPreferences.homepageWallpaperMode = it
                        summaryUpdater.updateSummary(it.toWallpaperModeDisplayString())
                    }
                }
            }
            setPositiveButton(resources.getString(R.string.action_ok), null)
        }.resizeAndShow()
    }

    private fun showHomepageSourcePicker(summaryUpdater: SummaryUpdater) {
        homepageSourceSummaryUpdater = summaryUpdater
        val values = arrayOf(
            getString(R.string.settings_homepage_source_builtin),
            getString(R.string.settings_homepage_source_html),
            getString(R.string.settings_homepage_source_domain)
        )
        val selected = HomepageSource.fromValue(userPreferences.homepageSource).value
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_homepage_source)
            .setSingleChoiceItems(values, selected) { dialog, which ->
                when (HomepageSource.fromValue(which)) {
                    HomepageSource.BUILT_IN -> {
                        userPreferences.homepageSource = HomepageSource.BUILT_IN.value
                        userPreferences.homepage = com.arcturus.browser.constant.SCHEME_HOMEPAGE
                        summaryUpdater.updateSummary(homepageSourceDisplayName())
                        dialog.dismiss()
                    }
                    HomepageSource.STATIC_HTML -> {
                        dialog.dismiss()
                        htmlHomepagePicker.launch(arrayOf("text/html", "text/plain"))
                    }
                    HomepageSource.DOMAIN -> {
                        dialog.dismiss()
                        showHomepageDomainEditor(summaryUpdater)
                    }
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showHomepageDomainEditor(summaryUpdater: SummaryUpdater) {
        val input = EditText(requireContext()).apply {
            setText(userPreferences.homepage.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty())
            hint = getString(R.string.settings_homepage_domain_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_homepage_domain)
            .setMessage(R.string.settings_homepage_domain_safe_mode)
            .setViewWithDialogMargins(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val uri = input.text.toString().trim().toUri()
                if ((uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) {
                    userPreferences.homepage = uri.toString()
                    userPreferences.homepageSource = HomepageSource.DOMAIN.value
                    summaryUpdater.updateSummary(homepageSourceDisplayName())
                } else {
                    input.error = getString(R.string.settings_homepage_domain_invalid)
                }
            }
            .show()
    }

    private fun showHomepageLayoutEditor() {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 0, 24.dp, 0)
        }
        val mottoEnabled = SwitchMaterial(requireContext()).apply {
            text = getString(R.string.settings_homepage_motto)
            isChecked = userPreferences.homepageMottoEnabled
        }
        val motto = EditText(requireContext()).apply {
            hint = getString(R.string.settings_homepage_motto_hint)
            setText(userPreferences.homepageMotto)
            setSingleLine(true)
        }
        val bookmarksEnabled = SwitchMaterial(requireContext()).apply {
            text = getString(R.string.settings_homepage_bookmarks)
            isChecked = userPreferences.homepageBookmarksEnabled
        }
        container.addView(mottoEnabled)
        container.addView(motto)
        container.addView(bookmarksEnabled)
        val mottoSize = addHomepageSlider(
            container,
            R.string.settings_homepage_motto_size,
            10,
            32,
            userPreferences.homepageMottoSize
        ) { getString(R.string.settings_homepage_size_summary, it) }
        val mottoOpacity = addHomepageSlider(
            container,
            R.string.settings_homepage_motto_opacity,
            0,
            100,
            userPreferences.homepageMottoOpacity
        ) { getString(R.string.settings_homepage_opacity_summary, it) }
        val columns = addHomepageSlider(
            container,
            R.string.settings_homepage_bookmark_columns,
            1,
            4,
            userPreferences.homepageBookmarkColumns
        ) { getString(R.string.settings_homepage_columns_summary, it) }
        val wallpaperOpacity = addHomepageSlider(
            container,
            R.string.settings_homepage_wallpaper_opacity,
            0,
            100,
            userPreferences.homepageWallpaperOpacity
        ) { getString(R.string.settings_homepage_opacity_summary, it) }
        val wallpaperX = addHomepageSlider(
            container,
            R.string.settings_homepage_wallpaper_position_x,
            0,
            100,
            userPreferences.homepageWallpaperPositionX
        ) { getString(R.string.settings_homepage_percent_summary, it) }
        val wallpaperY = addHomepageSlider(
            container,
            R.string.settings_homepage_wallpaper_position_y,
            0,
            100,
            userPreferences.homepageWallpaperPositionY
        ) { getString(R.string.settings_homepage_percent_summary, it) }

        val showLabels = SwitchMaterial(requireContext()).apply {
            text = getString(R.string.settings_homepage_show_shortcut_labels)
            isChecked = userPreferences.homepageShowShortcutLabels
        }
        val showOfflineShelf = SwitchMaterial(requireContext()).apply {
            text = getString(R.string.settings_homepage_show_offline_shelf)
            isChecked = userPreferences.homepageShowOfflineShelf
        }
        val showShieldStats = SwitchMaterial(requireContext()).apply {
            text = getString(R.string.settings_homepage_show_shield_stats)
            isChecked = userPreferences.homepageShowShieldStats
        }
        val alignmentOptions = arrayOf(
            getString(R.string.settings_homepage_align_bottom),
            getString(R.string.settings_homepage_align_center),
            getString(R.string.settings_homepage_align_top),
        )
        val alignmentSpinner = Spinner(requireContext()).apply {
            adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, alignmentOptions)
            setSelection(userPreferences.homepageAlignment.coerceIn(0, alignmentOptions.lastIndex))
        }
        val styleOptions = arrayOf(
            getString(R.string.settings_homepage_style_card),
            getString(R.string.settings_homepage_style_circle),
            getString(R.string.settings_homepage_style_squircle),
            getString(R.string.settings_homepage_style_minimal),
        )
        val styleSpinner = Spinner(requireContext()).apply {
            adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, styleOptions)
            setSelection(userPreferences.homepageShortcutStyle.coerceIn(0, styleOptions.lastIndex))
        }
        val orderInput = EditText(requireContext()).apply {
            hint = getString(R.string.settings_homepage_widget_order_hint)
            setText(userPreferences.homepageWidgetOrder)
            setSingleLine(true)
        }
        container.addView(showLabels)
        container.addView(showOfflineShelf)
        container.addView(showShieldStats)
        container.addView(TextView(requireContext()).apply {
            setText(R.string.settings_homepage_alignment_label)
            setPadding(0, 12.dp, 0, 4.dp)
        })
        container.addView(alignmentSpinner)
        container.addView(TextView(requireContext()).apply {
            setText(R.string.settings_homepage_shortcut_style_label)
            setPadding(0, 12.dp, 0, 4.dp)
        })
        container.addView(styleSpinner)
        container.addView(TextView(requireContext()).apply {
            setText(R.string.settings_homepage_widget_order_label)
            setPadding(0, 12.dp, 0, 4.dp)
        })
        container.addView(orderInput)

        motto.isEnabled = mottoEnabled.isChecked
        mottoEnabled.setOnCheckedChangeListener { _, checked -> motto.isEnabled = checked }
        val scroll = ScrollView(requireContext()).apply { addView(container) }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_homepage_layout)
            .setView(scroll)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                userPreferences.homepageMottoEnabled = mottoEnabled.isChecked
                userPreferences.homepageMotto = motto.text.toString().trim()
                userPreferences.homepageBookmarksEnabled = bookmarksEnabled.isChecked
                // SeekBar progress is offset by the slider's minimum value (ten sp).
                userPreferences.homepageMottoSize = mottoSize.progress + 10
                userPreferences.homepageMottoOpacity = mottoOpacity.progress
                // SeekBar progress is offset by the slider's minimum value (one column).
                userPreferences.homepageBookmarkColumns = columns.progress + 1
                userPreferences.homepageWallpaperOpacity = wallpaperOpacity.progress
                userPreferences.homepageWallpaperPositionX = wallpaperX.progress
                userPreferences.homepageWallpaperPositionY = wallpaperY.progress
                userPreferences.homepageShowShortcutLabels = showLabels.isChecked
                userPreferences.homepageShowOfflineShelf = showOfflineShelf.isChecked
                userPreferences.homepageShowShieldStats = showShieldStats.isChecked
                userPreferences.homepageAlignment = alignmentSpinner.selectedItemPosition
                userPreferences.homepageShortcutStyle = styleSpinner.selectedItemPosition
                orderInput.text.toString().trim().takeIf(String::isNotEmpty)?.let {
                    userPreferences.homepageWidgetOrder = it
                }
            }
            .show()
    }

    private fun addHomepageSlider(
        container: LinearLayout,
        label: Int,
        min: Int,
        max: Int,
        value: Int,
        summary: (Int) -> String
    ): SeekBar {
        val clamped = value.coerceIn(min, max)
        val labelView = TextView(requireContext()).apply {
            setPadding(0, 12.dp, 0, 0)
            text = getString(R.string.settings_value_label, getString(label), summary(clamped))
        }
        val seekBar = SeekBar(requireContext()).apply {
            this.max = max - min
            progress = clamped - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    labelView.text = getString(
                        R.string.settings_value_label,
                        getString(label),
                        summary(progress + min)
                    )
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        container.addView(labelView)
        container.addView(seekBar)
        return seekBar
    }

    private fun showHomepageCodeEditor() {
        val existing = userPreferences.homepageHtmlPath?.let(::File)?.takeIf(File::isFile)?.readText()
        val htmlInput = EditText(requireContext()).apply {
            hint = getString(R.string.settings_homepage_html_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minHeight = 220.dp
            setText(existing?.let(::extractHomepageBody).orEmpty())
            gravity = Gravity.TOP or Gravity.START
        }
        val cssInput = EditText(requireContext()).apply {
            hint = getString(R.string.settings_homepage_css_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minHeight = 220.dp
            setText(existing?.let(::extractHomepageCss).orEmpty())
            gravity = Gravity.TOP or Gravity.START
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 0, 24.dp, 0)
            addView(TextView(requireContext()).apply { text = getString(R.string.settings_homepage_html_label) })
            addView(htmlInput)
            addView(TextView(requireContext()).apply {
                text = getString(R.string.settings_homepage_css_label)
                setPadding(0, 12.dp, 0, 0)
            })
            addView(cssInput)
            addView(TextView(requireContext()).apply {
                text = getString(R.string.settings_homepage_editor_help)
                alpha = 0.75f
                setPadding(0, 12.dp, 0, 0)
            })
        }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_homepage_editor)
            .setView(ScrollView(requireContext()).apply { addView(container) })
            .setNeutralButton(R.string.settings_homepage_source_builtin) { _, _ ->
                userPreferences.homepageSource = HomepageSource.BUILT_IN.value
                userPreferences.homepage = com.arcturus.browser.constant.SCHEME_HOMEPAGE
            }
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                saveInlineHomepage(htmlInput.text.toString(), cssInput.text.toString())
            }
            .show()
    }

    private fun saveInlineHomepage(html: String, css: String) {
        persistHomepageHtml("inline-homepage.html") {
            "<html><head><style>$css</style></head><body>$html</body></html>"
        }
    }

    private fun extractHomepageBody(source: String): String =
        runCatching { org.jsoup.Jsoup.parse(source).body().html() }.getOrDefault(source)

    private fun extractHomepageCss(source: String): String =
        runCatching { org.jsoup.Jsoup.parse(source).head().getElementsByTag("style").first()?.data().orEmpty() }
            .getOrDefault("")

    private fun importStaticHomepage(uri: Uri) {
        persistHomepageHtml(
            fileName = "static-homepage.html",
            onSaved = { homepageSourceSummaryUpdater?.updateSummary(homepageSourceDisplayName()) }
        ) {
            val buffer = ByteArrayOutputStream()
            check(
                copyUriBounded(
                    uri,
                    StaticHomepageSanitizer.MAX_HTML_BYTES.toLong(),
                    { getString(R.string.settings_homepage_html_too_large) }
                ) { buffer }
            ) { "Unable to read HTML" }
            buffer.toString(Charsets.UTF_8.name())
        }
    }

    private fun persistHomepageHtml(
        fileName: String,
        onSaved: () -> Unit = {},
        loadHtml: () -> String
    ) {
        runCatching {
            val sanitized = StaticHomepageSanitizer.sanitize(loadHtml())
            val directory = File(requireContext().filesDir, "homepage").apply { mkdirs() }
            val target = File(directory, fileName)
            target.writeText(sanitized, Charsets.UTF_8)
            userPreferences.homepageHtmlPath = target.absolutePath
            userPreferences.homepageSource = HomepageSource.STATIC_HTML.value
            onSaved()
        }.onFailure {
            Toast.makeText(
                requireContext(),
                it.message ?: getString(R.string.settings_homepage_html_invalid),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun homepageSourceDisplayName(): String = when (HomepageSource.fromValue(userPreferences.homepageSource)) {
        HomepageSource.BUILT_IN -> getString(R.string.settings_homepage_source_builtin)
        HomepageSource.STATIC_HTML -> getString(R.string.settings_homepage_source_html)
        HomepageSource.DOMAIN -> getString(R.string.settings_homepage_source_domain)
    }

    private fun showAccentPalettePicker(summaryUpdater: SummaryUpdater) {
        val grid = GridLayout(requireContext()).apply {
            columnCount = 4
            rowCount = 2
            setPadding(12.dp, 8.dp, 12.dp, 8.dp)
        }
        val selectedPalette = AccentPalette.fromValue(userPreferences.accentPalette)
        AccentPalette.entries.forEach { palette ->
            val cell = FrameLayout(requireContext()).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 72.dp
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
                contentDescription = getString(
                    R.string.settings_accent_palette_name,
                    palette.displayName()
                )
                isClickable = true
                isFocusable = true
            }
            val swatch = android.view.View(requireContext()).apply {
                layoutParams = FrameLayout.LayoutParams(48.dp, 48.dp, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.previewColor)
                    setStroke(
                        if (palette == selectedPalette) 4.dp else 1.dp,
                        if (palette == selectedPalette) {
                            MaterialColors.getColor(cell, com.google.android.material.R.attr.colorOnSurface)
                        } else {
                            Color.TRANSPARENT
                        }
                    )
                }
            }
            cell.addView(swatch)
            cell.setOnClickListener {
                userPreferences.accentPalette = palette.ordinal
                userPreferences.matchSystemAccent = false
                summaryUpdater.updateSummary(palette.displayName())
                requireActivity().recreate()
            }
            grid.addView(cell)
        }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_accent_palette)
            .setView(grid)
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showTimeFormatPicker(summaryUpdater: SummaryUpdater) {
        showFormatEditor(
            title = getString(R.string.settings_homepage_format_title, getString(R.string.settings_homepage_time_format)),
            initialValue = userPreferences.homepageTimeFormat,
            summaryUpdater = summaryUpdater,
            fallback = "HH:mm",
            examples = listOf("HH:mm", "hh:mm a", "HH:mm:ss")
        ) { userPreferences.homepageTimeFormat = it }
    }

    private fun showDateFormatPicker(summaryUpdater: SummaryUpdater) {
        showFormatEditor(
            title = getString(R.string.settings_homepage_format_title, getString(R.string.settings_homepage_date_format)),
            initialValue = userPreferences.homepageDateFormat,
            summaryUpdater = summaryUpdater,
            fallback = "EEEE, d MMMM yyyy",
            examples = listOf("d MMM yyyy", "EEEE, d MMMM yyyy", "yyyy-MM-dd")
        ) { userPreferences.homepageDateFormat = it }
    }

    private fun showFormatEditor(
        title: String,
        initialValue: String,
        summaryUpdater: SummaryUpdater,
        fallback: String,
        examples: List<String>,
        onSave: (String) -> Unit
    ) {
        val input = EditText(requireContext()).apply {
            setText(initialValue)
            selectAll()
            hint = getString(R.string.settings_homepage_format_hint)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 0, 24.dp, 0)
            addView(input)
            addView(TextView(requireContext()).apply {
                text = examples.joinToString("  •  ")
                alpha = 0.7f
                setPadding(0, 8.dp, 0, 0)
            })
        }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(title)
            .setView(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val value = input.text.toString().trim().ifBlank { fallback }
                if (isValidDateFormat(value)) {
                    onSave(value)
                    summaryUpdater.updateSummary(value)
                }
            }
            .show()
    }

    private fun showDateTimeOpacityPicker(summaryUpdater: SummaryUpdater) {
        val valueText = TextView(requireContext()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            textSize = 18f
        }
        val seekBar = SeekBar(requireContext()).apply {
            max = 100
            progress = userPreferences.homepageDateTimeOpacity.coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueText.text = getString(R.string.settings_homepage_opacity_summary, progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 0, 24.dp, 0)
            addView(valueText)
            addView(seekBar)
        }
        valueText.text = getString(R.string.settings_homepage_opacity_summary, seekBar.progress)
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_homepage_opacity_title)
            .setView(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                userPreferences.homepageDateTimeOpacity = seekBar.progress
                summaryUpdater.updateSummary(
                    getString(R.string.settings_homepage_opacity_summary, seekBar.progress)
                )
            }
            .show()
    }

    private fun isValidDateFormat(pattern: String): Boolean = runCatching {
        SimpleDateFormat(pattern, Locale.getDefault())
    }.isSuccess

    private fun AccentPalette.displayName(): String = getString(
        when (this) {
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

    private fun copyHomepageWallpaper(uri: Uri) {
        val targetDirectory = File(requireContext().filesDir, HOMEPAGE_WALLPAPER_DIRECTORY).apply {
            mkdirs()
        }
        val targetFile = File(targetDirectory, HOMEPAGE_WALLPAPER_FILE)
        val copied = copyUriBounded(
            uri,
            StaticHomepageSanitizer.MAX_IMAGE_BYTES.toLong(),
            { "Homepage image exceeds ${StaticHomepageSanitizer.MAX_IMAGE_BYTES / (1024 * 1024)} MB" }
        ) { targetFile.outputStream() }
        if (!copied) return
        userPreferences.homepageWallpaperPath = targetFile.absolutePath
        userPreferences.homepageWallpaperMode = HOMEPAGE_WALLPAPER_CUSTOM
        wallpaperSummaryUpdater?.updateSummary(HOMEPAGE_WALLPAPER_CUSTOM.toWallpaperModeDisplayString())
    }

    private fun copyUriBounded(
        uri: Uri,
        maxBytes: Long,
        tooLargeMessage: () -> String,
        openOutput: () -> OutputStream
    ): Boolean {
        requireContext().contentResolver.openInputStream(uri)?.use { input ->
            openOutput().use { output ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { tooLargeMessage() }
                    output.write(buffer, 0, count)
                }
            }
            return true
        }
        return false
    }

    private fun AppTheme.toDisplayString(): String = getString(
        when (this) {
            AppTheme.LIGHT -> R.string.light_theme
            AppTheme.DARK -> R.string.dark_theme
            AppTheme.BLACK -> R.string.black_theme
            AppTheme.SYSTEM -> R.string.system_theme
        }
    )

    private fun Int.toRailSizeDisplayString(): String = getString(
        when (coerceToKnownRailSize()) {
            RAIL_SIZE_SUPER_COMPACT -> R.string.settings_rail_size_super_compact
            RAIL_SIZE_SMALL -> R.string.settings_rail_size_small
            RAIL_SIZE_LARGE -> R.string.settings_rail_size_large
            else -> R.string.settings_rail_size_medium
        }
    )

    private fun Int.coerceToKnownRailSize(): Int = when (this) {
        RAIL_SIZE_SUPER_COMPACT, RAIL_SIZE_SMALL, RAIL_SIZE_MEDIUM, RAIL_SIZE_LARGE -> this
        else -> RAIL_SIZE_MEDIUM
    }

    private fun Int.toWallpaperModeDisplayString(): String = getString(
        when (coerceToKnownWallpaperMode()) {
            HOMEPAGE_WALLPAPER_CUSTOM -> R.string.settings_homepage_wallpaper_custom
            HOMEPAGE_WALLPAPER_BLACK -> R.string.settings_homepage_wallpaper_black
            else -> R.string.settings_homepage_wallpaper_default
        }
    )

    private fun Int.coerceToKnownWallpaperMode(): Int = when (this) {
        HOMEPAGE_WALLPAPER_DEFAULT, HOMEPAGE_WALLPAPER_CUSTOM, HOMEPAGE_WALLPAPER_BLACK -> this
        else -> HOMEPAGE_WALLPAPER_DEFAULT
    }

    private class TextSeekBarListener(
        private val sampleText: TextView
    ) : SeekBar.OnSeekBarChangeListener {

        override fun onProgressChanged(view: SeekBar, size: Int, user: Boolean) {
            this.sampleText.textSize = getTextSize(size)
        }

        override fun onStartTrackingTouch(arg0: SeekBar) {}

        override fun onStopTrackingTouch(arg0: SeekBar) {}

    }

    private fun showRailPositionPicker(summaryUpdater: SummaryUpdater) {
        val positions = listOf(
            ArcturusRailPosition.RIGHT,
            ArcturusRailPosition.LEFT,
            ArcturusRailPosition.TOP,
            ArcturusRailPosition.BOTTOM
        )
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_rail_position)
            .setSingleChoiceItems(
                positions.map { it.toRailPositionDisplayString() }.toTypedArray(),
                positions.indexOf(userPreferences.arcturusRailPosition)
            ) { dialog, which ->
                val position = positions[which]
                userPreferences.arcturusRailPosition = position
                if (position == ArcturusRailPosition.LEFT || position == ArcturusRailPosition.RIGHT) {
                    userPreferences.arcturusRailOnLeft = position == ArcturusRailPosition.LEFT
                }
                summaryUpdater.updateSummary(position.toRailPositionDisplayString())
                if (position == ArcturusRailPosition.TOP || position == ArcturusRailPosition.BOTTOM) {
                    requireActivity().finish()
                }
                dialog.dismiss()
            }
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }

    private fun ArcturusRailPosition.toRailPositionDisplayString(): String = getString(
        when (this) {
            ArcturusRailPosition.LEFT -> R.string.settings_rail_position_left
            ArcturusRailPosition.TOP -> R.string.settings_rail_position_top
            ArcturusRailPosition.BOTTOM -> R.string.settings_rail_position_bottom
            ArcturusRailPosition.RIGHT -> R.string.settings_rail_position_right
        }
    )

    private fun surfaceGeometrySummary(): String {
        val style = when (userPreferences.chromeSurfaceStyle) {
            ChromeSurfaceStyle.SOLID -> getString(R.string.surface_style_solid)
            ChromeSurfaceStyle.FROSTED -> getString(R.string.surface_style_frosted)
            ChromeSurfaceStyle.AMOLED_HAIRLINE -> getString(R.string.surface_style_amoled)
        }
        val density = when (userPreferences.uiDensity) {
            UiDensity.COMPACT -> getString(R.string.density_compact)
            UiDensity.STANDARD -> getString(R.string.density_standard)
            UiDensity.COMFORTABLE -> getString(R.string.density_comfortable)
        }
        return getString(
            R.string.surface_geometry_summary_format,
            userPreferences.chromeCornerRadiusDp,
            style,
            density,
        )
    }

    private fun tabDrawerLayoutSummary(): String {
        val modeLabel = when (userPreferences.tabDrawerLayoutMode) {
            TabDrawerLayoutMode.COMPACT_LIST -> getString(R.string.tab_drawer_mode_compact)
            TabDrawerLayoutMode.PREVIEW_GRID -> getString(R.string.tab_drawer_mode_grid)
            TabDrawerLayoutMode.RICH_CARDS -> getString(R.string.tab_drawer_mode_cards)
        }
        return if (userPreferences.reverseTabDrawerOrder) {
            getString(R.string.tab_drawer_layout_summary_reversed, modeLabel)
        } else {
            modeLabel
        }
    }

    private var pendingRailBgUpdater: SummaryUpdater? = null
    private var pendingSettingsBgUpdater: SummaryUpdater? = null

    private val railBgPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        val appContext = requireContext().applicationContext
        lifecycleScope.launch {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.saveFromUri(
                    context = appContext,
                    uri = uri,
                    fileName = com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.RAIL_FILE_NAME,
                    maxDimensionPx = 1080,
                )
            }
            if (saved != null && isAdded) {
                userPreferences.railBackgroundImagePath = saved
                pendingRailBgUpdater?.updateSummary(
                    backgroundImageSummary(saved, userPreferences.railBackgroundImageOpacity),
                )
            }
        }
    }

    private val settingsBgPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        val appContext = requireContext().applicationContext
        lifecycleScope.launch {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.saveFromUri(
                    context = appContext,
                    uri = uri,
                    fileName = com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.SETTINGS_FILE_NAME,
                    maxDimensionPx = 1440,
                )
            }
            if (saved != null && isAdded) {
                userPreferences.settingsBackgroundImagePath = saved
                pendingSettingsBgUpdater?.updateSummary(
                    backgroundImageSummary(saved, userPreferences.settingsBackgroundImageOpacity),
                )
                (activity as? com.arcturus.browser.settings.activity.SettingsActivity)?.applySettingsBackground()
            }
        }
    }

    private fun backgroundImageSummary(path: String?, opacity: Int): String =
        if (path.isNullOrBlank()) {
            getString(R.string.background_image_none)
        } else {
            getString(R.string.background_image_custom_format, opacity.coerceIn(0, 100))
        }

    private fun showBackgroundImageDialog(isRail: Boolean, summaryUpdater: SummaryUpdater) {
        val currentPath = if (isRail) {
            userPreferences.railBackgroundImagePath
        } else {
            userPreferences.settingsBackgroundImagePath
        }
        val currentOpacity = if (isRail) {
            userPreferences.railBackgroundImageOpacity
        } else {
            userPreferences.settingsBackgroundImageOpacity
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 8.dp, 24.dp, 8.dp)
        }
        val statusText = TextView(requireContext()).apply {
            text = backgroundImageSummary(currentPath, currentOpacity)
            setPadding(0, 0, 0, 8.dp)
        }
        container.addView(statusText)
        val opacitySeek = addHomepageSlider(
            container,
            R.string.surface_opacity_label,
            0,
            100,
            currentOpacity,
        ) { getString(R.string.settings_homepage_opacity_summary, it) }

        if (!isRail) {
            val prevListener = opacitySeek
            prevListener.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        userPreferences.settingsBackgroundImageOpacity = progress.coerceIn(0, 100)
                        (activity as? com.arcturus.browser.settings.activity.SettingsActivity)?.applySettingsBackground()
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }

        val chooseBtn = android.widget.Button(requireContext()).apply {
            setText(R.string.background_image_choose)
            setOnClickListener {
                if (isRail) {
                    pendingRailBgUpdater = summaryUpdater
                    railBgPicker.launch("image/*")
                } else {
                    pendingSettingsBgUpdater = summaryUpdater
                    settingsBgPicker.launch("image/*")
                }
            }
        }
        container.addView(chooseBtn)

        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(if (isRail) R.string.settings_rail_background_image else R.string.settings_settings_background_image)
            .setView(ScrollView(requireContext()).apply { addView(container) })
            .setNeutralButton(R.string.background_image_reset) { _, _ ->
                if (isRail) {
                    com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.clear(userPreferences.railBackgroundImagePath)
                    userPreferences.railBackgroundImagePath = null
                    summaryUpdater.updateSummary(backgroundImageSummary(null, userPreferences.railBackgroundImageOpacity))
                } else {
                    com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.clear(userPreferences.settingsBackgroundImagePath)
                    userPreferences.settingsBackgroundImagePath = null
                    summaryUpdater.updateSummary(backgroundImageSummary(null, userPreferences.settingsBackgroundImageOpacity))
                    (activity as? com.arcturus.browser.settings.activity.SettingsActivity)?.applySettingsBackground()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val newOpacity = opacitySeek.progress.coerceIn(0, 100)
                if (isRail) {
                    userPreferences.railBackgroundImageOpacity = newOpacity
                    summaryUpdater.updateSummary(backgroundImageSummary(userPreferences.railBackgroundImagePath, newOpacity))
                } else {
                    userPreferences.settingsBackgroundImageOpacity = newOpacity
                    summaryUpdater.updateSummary(backgroundImageSummary(userPreferences.settingsBackgroundImagePath, newOpacity))
                    (activity as? com.arcturus.browser.settings.activity.SettingsActivity)?.applySettingsBackground()
                }
            }
            .resizeAndShow()
    }

    private fun showSurfaceGeometryStudio(summaryUpdater: SummaryUpdater) {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 8.dp, 24.dp, 8.dp)
        }
        val cornerSeek = addHomepageSlider(
            container,
            R.string.surface_corner_radius_label,
            0,
            28,
            userPreferences.chromeCornerRadiusDp,
        ) { getString(R.string.surface_dp_format, it) }

        val opacitySeek = addHomepageSlider(
            container,
            R.string.surface_opacity_label,
            55,
            100,
            userPreferences.chromeSurfaceOpacity,
        ) { getString(R.string.settings_homepage_opacity_summary, it) }

        val styleNames = arrayOf(
            getString(R.string.surface_style_solid),
            getString(R.string.surface_style_frosted),
            getString(R.string.surface_style_amoled),
        )
        val styleSpinner = Spinner(requireContext()).apply {
            adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, styleNames)
            setSelection(userPreferences.chromeSurfaceStyle.ordinal.coerceIn(0, styleNames.lastIndex))
        }
        val densityNames = arrayOf(
            getString(R.string.density_compact),
            getString(R.string.density_standard),
            getString(R.string.density_comfortable),
        )
        val densitySpinner = Spinner(requireContext()).apply {
            adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, densityNames)
            setSelection(userPreferences.uiDensity.ordinal.coerceIn(0, densityNames.lastIndex))
        }
        container.addView(TextView(requireContext()).apply {
            setText(R.string.surface_style_label)
            setPadding(0, 12.dp, 0, 4.dp)
        })
        container.addView(styleSpinner)
        container.addView(TextView(requireContext()).apply {
            setText(R.string.ui_density_label)
            setPadding(0, 12.dp, 0, 4.dp)
        })
        container.addView(densitySpinner)

        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_surface_geometry_studio)
            .setView(ScrollView(requireContext()).apply { addView(container) })
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                userPreferences.chromeCornerRadiusDp = cornerSeek.progress.coerceIn(0, 28)
                userPreferences.chromeSurfaceOpacity = (opacitySeek.progress + 55).coerceIn(55, 100)
                userPreferences.chromeSurfaceStyle =
                    ChromeSurfaceStyle.fromOrdinal(styleSpinner.selectedItemPosition)
                userPreferences.uiDensity = UiDensity.fromOrdinal(densitySpinner.selectedItemPosition)
                summaryUpdater.updateSummary(surfaceGeometrySummary())
            }
            .resizeAndShow()
    }

    private fun showTabDrawerLayoutPicker(summaryUpdater: SummaryUpdater) {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 8.dp, 24.dp, 8.dp)
        }
        val modeNames = arrayOf(
            getString(R.string.tab_drawer_mode_compact),
            getString(R.string.tab_drawer_mode_grid),
            getString(R.string.tab_drawer_mode_cards),
        )
        val modeSpinner = Spinner(requireContext()).apply {
            adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, modeNames)
            setSelection(userPreferences.tabDrawerLayoutMode.ordinal.coerceIn(0, modeNames.lastIndex))
        }
        val reverseOrderSwitch = SwitchMaterial(requireContext()).apply {
            setText(R.string.tab_drawer_reverse_order)
            isChecked = userPreferences.reverseTabDrawerOrder
        }
        val badgesSwitch = SwitchMaterial(requireContext()).apply {
            setText(R.string.tab_drawer_show_engine_badges)
            isChecked = userPreferences.showTabEngineBadges
        }
        val listBadgeSwitch = SwitchMaterial(requireContext()).apply {
            setText(R.string.tab_drawer_show_engine_badge_list)
            isChecked = userPreferences.showTabListEngineBadge
        }
        val richCardStatusChipsSwitch = SwitchMaterial(requireContext()).apply {
            setText(R.string.tab_drawer_show_rich_card_status_chips)
            isChecked = userPreferences.showRichCardStatusChips
        }
        container.addView(modeSpinner)
        container.addView(reverseOrderSwitch)
        container.addView(badgesSwitch)
        container.addView(listBadgeSwitch)
        container.addView(richCardStatusChipsSwitch)
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_tab_drawer_layout)
            .setView(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                userPreferences.tabDrawerLayoutMode =
                    TabDrawerLayoutMode.fromOrdinal(modeSpinner.selectedItemPosition)
                userPreferences.reverseTabDrawerOrder = reverseOrderSwitch.isChecked
                userPreferences.showTabEngineBadges = badgesSwitch.isChecked
                userPreferences.showTabListEngineBadge = listBadgeSwitch.isChecked
                userPreferences.showRichCardStatusChips = richCardStatusChipsSwitch.isChecked
                summaryUpdater.updateSummary(tabDrawerLayoutSummary())
            }
            .resizeAndShow()
    }

    private fun gestureActionLabel(action: GestureAction): String = when (action) {
        GestureAction.SWITCH_TAB -> getString(R.string.gesture_action_switch_tab)
        GestureAction.READER_MODE -> getString(R.string.reader_mode_action)
        GestureAction.SITE_SHIELD -> getString(R.string.site_shield_title)
        GestureAction.SWITCH_SPACE -> getString(R.string.tab_spaces_title)
        GestureAction.OPEN_TABS -> getString(R.string.tabs)
        GestureAction.SAVE_OFFLINE -> getString(R.string.offline_save_action)
        GestureAction.CONSOLE_PLUS -> getString(R.string.console_plus_title)
        GestureAction.IMMERSIVE_FULLSCREEN -> getString(R.string.fullscreen)
        GestureAction.SCROLL_TOP -> getString(R.string.gesture_action_scroll_top)
        GestureAction.NEW_TAB -> getString(R.string.action_new_tab)
        GestureAction.NONE -> getString(R.string.gesture_action_none)
        GestureAction.COMMAND_PALETTE -> getString(R.string.command_palette_title)
        GestureAction.SPLIT_PANE -> getString(R.string.split_pane_title)
        GestureAction.MEDIA_HUB -> getString(R.string.media_hub_title)
        GestureAction.WEB_CLIPPER -> getString(R.string.web_clipper_title)
        GestureAction.FULL_PAGE_SCREENSHOT -> getString(R.string.full_page_screenshot_title)
        GestureAction.RSS_FEEDS -> getString(R.string.rss_feeds_title)
        GestureAction.PANIC_BURN -> getString(R.string.panic_burn_title)
        GestureAction.FOCUS_MODE -> getString(R.string.focus_mode_title)
    }

    private fun showGestureStudio() {
        val actions = GestureAction.entries
        val labels = actions.map(::gestureActionLabel).toTypedArray()
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp, 8.dp, 24.dp, 8.dp)
        }
        fun addSlot(titleRes: Int, current: GestureAction): Spinner {
            container.addView(TextView(requireContext()).apply {
                setText(titleRes)
                setPadding(0, 10.dp, 0, 2.dp)
            })
            return Spinner(requireContext()).apply {
                adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
                setSelection(actions.indexOf(current).coerceAtLeast(0))
            }.also(container::addView)
        }
        val swipeUpSpinner = addSlot(R.string.gesture_slot_swipe_up, userPreferences.railSwipeUpAction)
        val swipeDownSpinner = addSlot(R.string.gesture_slot_swipe_down, userPreferences.railSwipeDownAction)
        val doubleTapSpinner = addSlot(R.string.gesture_slot_double_tap, userPreferences.railDoubleTapAction)
        val homeLongSpinner = addSlot(R.string.gesture_slot_home_long, userPreferences.railHomeLongPressAction)
        val tabsLongSpinner = addSlot(R.string.gesture_slot_tabs_long, userPreferences.railTabsLongPressAction)

        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_gesture_studio)
            .setView(ScrollView(requireContext()).apply { addView(container) })
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                userPreferences.railSwipeUpAction = actions[swipeUpSpinner.selectedItemPosition]
                userPreferences.railSwipeDownAction = actions[swipeDownSpinner.selectedItemPosition]
                userPreferences.railDoubleTapAction = actions[doubleTapSpinner.selectedItemPosition]
                userPreferences.railHomeLongPressAction = actions[homeLongSpinner.selectedItemPosition]
                userPreferences.railTabsLongPressAction = actions[tabsLongSpinner.selectedItemPosition]
            }
            .resizeAndShow()
    }

    private fun showUiThemePresetsDialog() {
        val options = arrayOf(
            UiThemePreset.MINIMAL_AMOLED.name,
            UiThemePreset.ONE_HANDED_COMPACT.name,
            UiThemePreset.GLASS_STUDIO.name,
            getString(R.string.preset_export_json),
            getString(R.string.preset_import_json),
        )
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.settings_ui_theme_presets)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> applyPresetAndRecreate(UiThemePreset.MINIMAL_AMOLED)
                    1 -> applyPresetAndRecreate(UiThemePreset.ONE_HANDED_COMPACT)
                    2 -> applyPresetAndRecreate(UiThemePreset.GLASS_STUDIO)
                    3 -> {
                        val json = UiThemePreset.encodeJson(UiThemePreset.fromPreferences(userPreferences))
                        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Arcturus UI Preset", json))
                        Toast.makeText(requireContext(), R.string.preset_exported_toast, Toast.LENGTH_SHORT).show()
                    }
                    4 -> showImportPresetJsonDialog()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private fun showImportPresetJsonDialog() {
        val input = EditText(requireContext()).apply {
            hint = getString(R.string.preset_import_hint)
            minLines = 4
        }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.preset_import_json)
            .setViewWithDialogMargins(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val decoded = UiThemePreset.decodeJson(input.text.toString())
                if (decoded != null) {
                    applyPresetAndRecreate(decoded)
                } else {
                    Toast.makeText(requireContext(), R.string.preset_import_invalid, Toast.LENGTH_SHORT).show()
                }
            }
            .resizeAndShow()
    }

    private fun applyPresetAndRecreate(preset: UiThemePreset) {
        preset.applyTo(userPreferences)
        Toast.makeText(requireContext(), getString(R.string.preset_applied_toast, preset.name), Toast.LENGTH_SHORT).show()
        requireActivity().recreate()
    }

    companion object {

        private const val SETTINGS_HIDESTATUSBAR = "fullScreenOption"
        private const val SETTINGS_FULLSCREEN = "fullscreen"
        private const val SETTINGS_HIDE_RAIL_IN_FULLSCREEN = "hide_rail_in_fullscreen"
        private const val SETTINGS_RAIL_AUTO_HIDE = "rail_auto_hide_on_scroll"
        private const val SETTINGS_VIEWPORT = "wideViewPort"
        private const val SETTINGS_OVERVIEWMODE = "overViewMode"
        private const val SETTINGS_REFLOW = "text_reflow"
        private const val SETTINGS_THEME = "app_theme"
        private const val SETTINGS_TEXTSIZE = "text_size"
        private const val SETTINGS_CUSTOM_FONT = "custom_font"
        private const val MAX_CUSTOM_FONT_BYTES = 20L * 1024L * 1024L
        private const val STREAM_BUFFER_SIZE = 8 * 1024
        private const val SETTINGS_HOMEPAGE_WALLPAPER = "homepage_wallpaper"
        private const val SETTINGS_HOMEPAGE_SOURCE = "homepage_source"
        private const val SETTINGS_HOMEPAGE_LAYOUT = "homepage_layout"
        private const val SETTINGS_HOMEPAGE_EDITOR = "homepage_editor"
        private const val SETTINGS_ACCENT_PALETTE = "accent_palette"
        private const val SETTINGS_MATCH_SYSTEM_ACCENT = "match_system_accent"
        private const val SETTINGS_HOMEPAGE_DATETIME_ENABLED = "homepage_datetime_enabled"
        private const val SETTINGS_HOMEPAGE_SHIELD_STATS = "homepage_shield_stats_enabled"
        private const val SETTINGS_HOMEPAGE_TIME_FORMAT = "homepage_time_format"
        private const val SETTINGS_HOMEPAGE_DATE_FORMAT = "homepage_date_format"
        private const val SETTINGS_HOMEPAGE_DATETIME_OPACITY = "homepage_datetime_opacity"
        private const val SETTINGS_RAIL_POSITION = "rail_position"
        private const val SETTINGS_RAIL_SIZE = "rail_size"
        private const val SETTINGS_RAIL_UTILITY_ACTION = "rail_utility_action"
        private const val SETTINGS_RAIL_MENU_STUDIO = "rail_menu_studio"
        private const val SETTINGS_SURFACE_GEOMETRY = "surface_geometry_studio"
        private const val SETTINGS_RAIL_BG_IMAGE = "rail_background_image"
        private const val SETTINGS_SETTINGS_BG_IMAGE = "settings_background_image"
        private const val SETTINGS_TAB_DRAWER_LAYOUT = "tab_drawer_layout"
        private const val SETTINGS_GESTURE_STUDIO = "gesture_studio"
        private const val SETTINGS_UI_THEME_PRESETS = "ui_theme_presets"
        private const val SETTINGS_BLACK_STATUS = "black_status_bar"

        private const val HOMEPAGE_WALLPAPER_DEFAULT = 0
        private const val HOMEPAGE_WALLPAPER_CUSTOM = 1
        private const val HOMEPAGE_WALLPAPER_BLACK = 2
        private const val HOMEPAGE_WALLPAPER_DIRECTORY = "homepage-wallpaper"
        private const val HOMEPAGE_WALLPAPER_FILE = "custom-homepage-wallpaper"

        private const val RAIL_SIZE_SUPER_COMPACT = 30
        private const val RAIL_SIZE_SMALL = 60
        private const val RAIL_SIZE_MEDIUM = 72
        private const val RAIL_SIZE_LARGE = 88

        private const val XX_LARGE = 30.0f
        private const val X_LARGE = 26.0f
        private const val LARGE = 22.0f
        private const val MEDIUM = 18.0f
        private const val SMALL = 14.0f
        private const val X_SMALL = 10.0f

        private fun getTextSize(size: Int): Float = when (size) {
            0 -> X_SMALL
            1 -> SMALL
            2 -> MEDIUM
            3 -> LARGE
            4 -> X_LARGE
            5 -> XX_LARGE
            else -> MEDIUM
        }
    }
}
