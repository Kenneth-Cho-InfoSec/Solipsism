package com.arcturus.browser.settings.fragment

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.browser.view.RenderingMode
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.withSingleChoiceItems
import com.arcturus.browser.preference.UserPreferences
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import javax.inject.Inject
import kotlin.reflect.KMutableProperty0

class AccessibilitySettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences

    override fun providePreferencesXmlResource() = R.xml.preference_accessibility

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        clickablePreference(
            preference = SETTINGS_TEXT_SIZE,
            onClick = ::showTextSizePicker
        )

        clickableDynamicPreference(
            preference = SETTINGS_RENDERING_MODE,
            summary = userPreferences.renderingMode.toDisplayString(),
            onClick = ::showRenderingDialogPicker
        )

        fun bindToggle(key: String, prop: KMutableProperty0<Boolean>) = togglePreference(
            preference = key,
            isChecked = prop.get(),
            onCheckChange = { prop.set(it) }
        )

        bindToggle(SETTINGS_REFLOW, userPreferences::textReflowEnabled)
        bindToggle(SETTINGS_VIEWPORT, userPreferences::useWideViewPortEnabled)
        bindToggle(SETTINGS_ALLOW_ZOOM_RESTRICTED, userPreferences::allowZoomOnRestrictedPages)
        bindToggle(SETTINGS_OVERVIEW_MODE, userPreferences::overviewModeEnabled)
        bindToggle(SETTINGS_REDUCED_MOTION, userPreferences::reducedMotionEnabled)
        bindToggle(SETTINGS_LARGE_TARGETS, userPreferences::largeAccessibilityTargetsEnabled)
        bindToggle(SETTINGS_ANNOUNCEMENTS, userPreferences::accessibilityAnnouncementsEnabled)
    }

    private fun showTextSizePicker() {
        val maxValue = 5
        val customView = layoutInflater.inflate(R.layout.dialog_seek_bar, null) as LinearLayout
        val text = TextView(activity).apply {
            setText(R.string.untitled)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            gravity = Gravity.CENTER_HORIZONTAL
        }
        customView.addView(text)
        val seekBar = customView.findViewById<SeekBar>(R.id.text_size_seekbar).apply {
            setOnSeekBarChangeListener(TextSeekBarListener(text))
            max = maxValue
            progress = maxValue - userPreferences.textSize
        }
        MaterialAlertDialogBuilder(requireActivity()).apply {
            setView(customView)
            setTitle(R.string.title_text_size)
            setPositiveButton(android.R.string.ok) { _, _ ->
                userPreferences.textSize = maxValue - seekBar.progress
            }
        }.resizeAndShow()
    }

    private fun showRenderingDialogPicker(summaryUpdater: SummaryUpdater) {
        MaterialAlertDialogBuilder(requireActivity()).apply {
            setTitle(R.string.rendering_mode)
            val values = RenderingMode.entries.map { Pair(it, it.toDisplayString()) }
            withSingleChoiceItems(values, userPreferences.renderingMode) {
                userPreferences.renderingMode = it
                summaryUpdater.updateSummary(it.toDisplayString())
            }
            setPositiveButton(R.string.action_ok, null)
        }.resizeAndShow()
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

    private class TextSeekBarListener(
        private val sampleText: TextView
    ) : SeekBar.OnSeekBarChangeListener {

        override fun onProgressChanged(view: SeekBar, size: Int, user: Boolean) {
            sampleText.textSize = if (size in 0..5) 10f + size * 4f else 18f
        }

        override fun onStartTrackingTouch(view: SeekBar) = Unit

        override fun onStopTrackingTouch(view: SeekBar) = Unit
    }

    companion object {
        private const val SETTINGS_TEXT_SIZE = "accessibility_text_size"
        private const val SETTINGS_RENDERING_MODE = "accessibility_rendering_mode"
        private const val SETTINGS_REFLOW = "accessibility_text_reflow"
        private const val SETTINGS_VIEWPORT = "accessibility_wide_viewport"
        private const val SETTINGS_ALLOW_ZOOM_RESTRICTED = "accessibility_allow_zoom_restricted"
        private const val SETTINGS_OVERVIEW_MODE = "accessibility_overview_mode"
        private const val SETTINGS_REDUCED_MOTION = "accessibility_reduced_motion"
        private const val SETTINGS_LARGE_TARGETS = "accessibility_large_targets"
        private const val SETTINGS_ANNOUNCEMENTS = "accessibility_announcements"
    }
}
