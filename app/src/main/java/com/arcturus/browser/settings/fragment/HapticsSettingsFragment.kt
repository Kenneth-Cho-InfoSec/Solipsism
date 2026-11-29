package com.arcturus.browser.settings.fragment

import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.preference.UserPreferences
import org.json.JSONObject
import javax.inject.Inject
import kotlin.reflect.KMutableProperty0

/** Independent controls for tactile feedback produced by the browser. */
class HapticsSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var userPreferences: UserPreferences

    private val vibrator: Vibrator? by lazy {
        requireContext().getSystemService(Vibrator::class.java)
    }

    private val importPresetLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(::readPreset) }

    private val exportPresetLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(::writePreset) }

    override fun providePreferencesXmlResource() = R.xml.preference_haptics

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        togglePreference(
            preference = GLOBAL_KEY,
            isChecked = userPreferences.hapticsEnabled,
            summary = getString(R.string.settings_haptics_summary)
        ) { enabled ->
            userPreferences.hapticsEnabled = enabled
            updateFeatureRows(enabled)
        }
        clickableDynamicPreference(
            preference = SCREENSHOT_KEY,
            summary = screenshotSummary(),
            onClick = ::showScreenshotSettings
        )
        clickableDynamicPreference(
            preference = RAIL_KEY,
            summary = railSummary(),
            onClick = ::showRailSettings
        )
        clickablePreference(PRESETS_KEY, onClick = ::showPresets)
        togglePreference(
            preference = INTERACTIONS_KEY,
            isChecked = userPreferences.interactionHapticsEnabled,
            onCheckChange = {
                userPreferences.interactionHapticsEnabled = it
                updateFeatureRows(userPreferences.hapticsEnabled)
            }
        )
        interactionSettings.forEach { setting ->
            clickableDynamicPreference(
                preference = setting.key,
                summary = interactionSummary(setting),
                onClick = { showInteractionSettings(setting, it) }
            )
        }
        updateFeatureRows(userPreferences.hapticsEnabled)
    }

    private fun updateFeatureRows(enabled: Boolean) {
        findPreference<androidx.preference.Preference>(SCREENSHOT_KEY)?.isEnabled = enabled
        findPreference<androidx.preference.Preference>(RAIL_KEY)?.isEnabled = enabled
        findPreference<androidx.preference.Preference>(INTERACTIONS_KEY)?.isEnabled = enabled
        interactionSettings.forEach {
            findPreference<androidx.preference.Preference>(it.key)?.isEnabled =
                enabled && userPreferences.interactionHapticsEnabled
        }
    }

    private val interactionSettings: List<HapticSetting> by lazy {
        listOf(
            HapticSetting(TABS_KEY, R.string.settings_haptics_tabs, userPreferences::tabsHapticsEnabled,
                userPreferences::tabsHapticsDurationMs, userPreferences::tabsHapticsIntensity),
            HapticSetting(BOOKMARKS_KEY, R.string.settings_haptics_bookmarks, userPreferences::bookmarksHapticsEnabled,
                userPreferences::bookmarksHapticsDurationMs, userPreferences::bookmarksHapticsIntensity),
            HapticSetting(QR_KEY, R.string.settings_haptics_qr, userPreferences::qrHapticsEnabled,
                userPreferences::qrHapticsDurationMs, userPreferences::qrHapticsIntensity),
            HapticSetting(DOWNLOADS_KEY, R.string.settings_haptics_downloads, userPreferences::downloadHapticsEnabled,
                userPreferences::downloadHapticsDurationMs, userPreferences::downloadHapticsIntensity),
            HapticSetting(ADBLOCK_KEY, R.string.settings_haptics_adblock, userPreferences::adblockHapticsEnabled,
                userPreferences::adblockHapticsDurationMs, userPreferences::adblockHapticsIntensity),
            HapticSetting(PERMISSIONS_KEY, R.string.settings_haptics_permissions, userPreferences::permissionsHapticsEnabled,
                userPreferences::permissionsHapticsDurationMs, userPreferences::permissionsHapticsIntensity),
            HapticSetting(REFRESH_KEY, R.string.settings_haptics_refresh, userPreferences::refreshHapticsEnabled,
                userPreferences::refreshHapticsDurationMs, userPreferences::refreshHapticsIntensity)
        )
    }

    private fun interactionSummary(setting: HapticSetting): String = if (setting.enabled.get()) {
        getString(R.string.settings_haptics_duration_intensity, setting.duration.get(), setting.intensity.get())
    } else getString(R.string.settings_haptics_off)

    private fun showInteractionSettings(setting: HapticSetting, summaryUpdater: SummaryUpdater) =
        showHapticDialog(
            setting = setting,
            testLabel = R.string.settings_haptics_test_interaction,
            intensityLabelRes = R.string.settings_haptics_rail_intensity,
            minDuration = MIN_ACTION_DURATION_MS,
            maxDuration = MAX_ACTION_DURATION_MS,
            durationStep = ACTION_DURATION_STEP_MS,
            parentEnabled = userPreferences.interactionHapticsEnabled,
            summary = { interactionSummary(setting) },
            summaryUpdater = summaryUpdater
        )

    private fun showScreenshotSettings(summaryUpdater: SummaryUpdater) {
        val setting = HapticSetting(
            SCREENSHOT_KEY, R.string.settings_haptics_screenshot,
            userPreferences::screenshotHapticsEnabled,
            userPreferences::screenshotHapticDurationMs,
            userPreferences::screenshotHapticIntensity
        )
        showHapticDialog(
            setting = setting,
            testLabel = R.string.settings_haptics_test_screenshot,
            intensityLabelRes = R.string.settings_haptics_intensity,
            minDuration = MIN_DURATION_MS,
            maxDuration = MAX_DURATION_MS,
            durationStep = DURATION_STEP_MS,
            parentEnabled = true,
            summary = ::screenshotSummary,
            summaryUpdater = summaryUpdater
        )
    }

    private fun showHapticDialog(
        setting: HapticSetting,
        testLabel: Int,
        intensityLabelRes: Int,
        minDuration: Int,
        maxDuration: Int,
        durationStep: Int,
        parentEnabled: Boolean,
        summary: () -> String,
        summaryUpdater: SummaryUpdater
    ) {
        val content = createDialogContent()
        val description = addDescription(content)
        val enabled = createSwitch(setting.title).apply { isChecked = setting.enabled.get() }
        content.addView(enabled)
        val durationLabel = addLabel(content)
        val durationSlider = createSlider(minDuration, maxDuration, durationStep, setting.duration.get())
        content.addView(durationSlider)
        val intensityLabel = addLabel(content)
        val intensitySlider = createSlider(MIN_PERCENT, MAX_PERCENT, PERCENT_STEP, setting.intensity.get())
        content.addView(intensitySlider)
        content.addView(createButton(testLabel) {
            vibrateTest(
                parentEnabled && setting.enabled.get(),
                setting.duration.get().coerceIn(minDuration, maxDuration).toLong(),
                setting.intensity.get()
            )
        })

        fun update() {
            description.isEnabled = userPreferences.hapticsEnabled && parentEnabled
            durationLabel.text = getString(R.string.settings_haptics_duration, setting.duration.get())
            intensityLabel.text = getString(intensityLabelRes, setting.intensity.get())
            val active = enabled.isChecked && parentEnabled
            durationLabel.isEnabled = active
            durationSlider.isEnabled = active
            intensityLabel.isEnabled = active
            intensitySlider.isEnabled = active
        }
        enabled.setOnCheckedChangeListener { _, checked ->
            setting.enabled.set(checked)
            summaryUpdater.updateSummary(summary())
            update()
        }
        durationSlider.onUserChange(setting.duration, ::update)
        intensitySlider.onUserChange(setting.intensity, ::update)
        update()
        showDialog(setting.title, content)
    }

    private fun showRailSettings(summaryUpdater: SummaryUpdater) {
        val content = createDialogContent()
        val description = addDescription(content)
        val enabled = createSwitch(R.string.settings_haptics_rail).apply {
            isChecked = userPreferences.railHapticsEnabled
        }
        content.addView(enabled)

        val intensityLabel = addLabel(content)
        val intensitySlider = createSlider(
            MIN_PERCENT,
            MAX_PERCENT,
            PERCENT_STEP,
            userPreferences.railHapticsIntensity
        )
        content.addView(intensitySlider)

        val completion = createSwitch(R.string.settings_haptics_completion).apply {
            isChecked = userPreferences.railCompletionHapticsEnabled
        }
        content.addView(completion)

        val completionIntensityLabel = addLabel(content)
        val completionIntensitySlider = createSlider(
            MIN_PERCENT,
            MAX_PERCENT,
            PERCENT_STEP,
            userPreferences.railCompletionHapticsIntensity
        )
        content.addView(completionIntensitySlider)
        val curve = createButton(R.string.settings_haptics_curve) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_haptics_curve)
                .setSingleChoiceItems(
                    arrayOf(
                        getString(R.string.settings_haptics_curve_linear),
                        getString(R.string.settings_haptics_curve_nonlinear)
                    ), userPreferences.railHapticCurve
                ) { dialog, which ->
                    userPreferences.railHapticCurve = which
                    dialog.dismiss()
                }.show()
        }
        content.addView(curve)
        content.addView(createButton(R.string.settings_haptics_test_rail) {
            vibrateTest(userPreferences.railHapticsEnabled, 350L, userPreferences.railHapticsIntensity)
        })

        fun update() {
            description.isEnabled = userPreferences.hapticsEnabled
            intensityLabel.text = getString(
                R.string.settings_haptics_rail_intensity,
                userPreferences.railHapticsIntensity
            )
            completionIntensityLabel.text = getString(
                R.string.settings_haptics_completion_intensity,
                userPreferences.railCompletionHapticsIntensity
            )
            intensityLabel.isEnabled = enabled.isChecked
            intensitySlider.isEnabled = enabled.isChecked
            completion.isEnabled = enabled.isChecked
            completionIntensityLabel.isEnabled = enabled.isChecked && completion.isChecked
            completionIntensitySlider.isEnabled = enabled.isChecked && completion.isChecked
        }
        enabled.setOnCheckedChangeListener { _, checked ->
            userPreferences.railHapticsEnabled = checked
            summaryUpdater.updateSummary(railSummary())
            update()
        }
        completion.setOnCheckedChangeListener { _, checked ->
            userPreferences.railCompletionHapticsEnabled = checked
            update()
        }
        intensitySlider.onUserChange(userPreferences::railHapticsIntensity, ::update)
        completionIntensitySlider.onUserChange(userPreferences::railCompletionHapticsIntensity, ::update)
        update()
        showDialog(R.string.settings_haptics_rail, content)
    }

    private fun vibrateTest(enabled: Boolean, durationMs: Long, intensity: Int) {
        if (userPreferences.hapticsEnabled && enabled) {
            vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, intensityAmplitude(intensity)))
        }
    }

    private fun Slider.onUserChange(property: KMutableProperty0<Int>, update: () -> Unit) {
        addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                property.set(value.toInt())
                update()
            }
        }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    private fun createDialogContent(): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        val padding = 24.dp()
        setPadding(padding, 8.dp(), padding, 0)
    }

    private fun addDescription(content: LinearLayout): TextView = TextView(requireContext()).apply {
        setText(R.string.settings_haptics_summary)
        setPadding(0, 0, 0, 12.dp())
        content.addView(this)
    }

    private fun addLabel(content: LinearLayout): TextView = TextView(requireContext()).apply {
        setPadding(0, 8.dp(), 0, 0)
        content.addView(this)
    }

    private fun showDialog(title: Int, content: LinearLayout) {
        val scroll = ScrollView(requireContext()).apply { addView(content) }
        MaterialAlertDialogBuilder(requireActivity())
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .resizeAndShow()
    }

    private fun createSwitch(label: Int): MaterialSwitch = MaterialSwitch(requireContext()).apply {
        setText(label)
        thumbTintList = AppCompatResources.getColorStateList(
            requireContext(), R.color.settings_switch_thumb_tint
        )
        trackTintList = AppCompatResources.getColorStateList(
            requireContext(), R.color.settings_switch_track_tint
        )
    }

    private fun createSlider(min: Int, max: Int, step: Int, initial: Int): Slider =
        Slider(requireContext()).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = step.toFloat()
            value = initial.coerceIn(min, max).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun createButton(label: Int, onClick: () -> Unit): MaterialButton =
        MaterialButton(requireContext()).apply {
            setText(label)
            backgroundTintList = ColorStateList.valueOf(
                MaterialColors.getColor(this, R.attr.colorAccent)
            )
            setTextColor(MaterialColors.getColor(this, R.attr.colorOnPrimary))
            setOnClickListener { onClick() }
        }

    private fun intensityAmplitude(percent: Int): Int =
        (180 * percent.coerceIn(1, 100) / 100).coerceIn(1, 255)

    private fun screenshotSummary(): String = if (userPreferences.screenshotHapticsEnabled) {
        getString(R.string.settings_haptics_duration, userPreferences.screenshotHapticDurationMs)
    } else getString(R.string.settings_haptics_off)

    private fun railSummary(): String = if (userPreferences.railHapticsEnabled) {
        getString(R.string.settings_haptics_rail_intensity, userPreferences.railHapticsIntensity)
    } else getString(R.string.settings_haptics_off)

    private fun showPresets() {
        val presets = listOf(
            Preset(R.string.settings_haptics_preset_default, 18, 70, 28, 100, 46, 100, 46, 100),
            Preset(R.string.settings_haptics_preset_pixel, 12, 62, 22, 88, 34, 90, 34, 90),
            Preset(R.string.settings_haptics_preset_samsung, 24, 78, 36, 100, 58, 100, 58, 100),
            Preset(R.string.settings_haptics_preset_accessibility, 42, 100, 55, 100, 80, 100, 80, 100)
        )
        val labels = presets.map { getString(it.name) }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_haptics_presets)
            .setItems(labels) { dialog, which ->
                applyPreset(presets[which])
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.settings_haptics_import_preset) { _, _ ->
                importPresetLauncher.launch(arrayOf("application/json", "text/json", "text/plain"))
            }
            .setPositiveButton(R.string.settings_haptics_export_preset) { _, _ ->
                exportPresetLauncher.launch("arcturus-haptics-preset.json")
            }
            .show()
    }

    private fun applyPreset(preset: Preset) {
        val settings = interactionSettings
        settings[0].duration.set(preset.tabsDuration); settings[0].intensity.set(preset.tabsIntensity)
        settings[1].duration.set(preset.bookmarksDuration); settings[1].intensity.set(preset.bookmarksIntensity)
        settings[2].duration.set(preset.qrDuration); settings[2].intensity.set(preset.qrIntensity)
        settings[3].duration.set(preset.downloadDuration); settings[3].intensity.set(preset.downloadIntensity)
        settings.drop(4).forEach { it.duration.set(preset.downloadDuration); it.intensity.set(preset.downloadIntensity) }
        updateInteractionSummaries()
    }

    private fun updateInteractionSummaries() {
        interactionSettings.forEach { setting ->
            findPreference<androidx.preference.Preference>(setting.key)?.summary = interactionSummary(setting)
        }
    }

    private fun writePreset(uri: Uri) {
        runCatching {
            requireContext().contentResolver.openOutputStream(uri)?.use { output ->
                output.write(presetJson().toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open file")
        }
    }

    private fun readPreset(uri: Uri) {
        val result = runCatching {
            val text = requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Unable to open file")
            val root = JSONObject(text)
            val interactions = root.getJSONObject("interactions")
            val updates = interactionSettings.map { setting ->
                val item = interactions.getJSONObject(setting.key.removePrefix("haptics_"))
                val duration = item.getInt("durationMs")
                val intensity = item.getInt("intensity")
                require(duration in MIN_ACTION_DURATION_MS..MAX_ACTION_DURATION_MS)
                require(intensity in MIN_PERCENT..MAX_PERCENT)
                Triple(setting, duration, intensity)
            }
            updates.forEach { (setting, duration, intensity) ->
                setting.duration.set(duration)
                setting.intensity.set(intensity)
            }
            updateInteractionSummaries()
        }
        if (result.isFailure) {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.settings_haptics_preset_file_error)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun presetJson(): JSONObject {
        val interactions = JSONObject()
        interactionSettings.forEach { setting ->
            interactions.put(setting.key.removePrefix("haptics_"), JSONObject()
                .put("durationMs", setting.duration.get())
                .put("intensity", setting.intensity.get()))
        }
        return JSONObject().put("format", "arcturus-haptics-preset-v1").put("interactions", interactions)
    }

    companion object {
        private const val GLOBAL_KEY = "haptics_global"
        private const val SCREENSHOT_KEY = "haptics_screenshot"
        private const val RAIL_KEY = "haptics_rail"
        private const val PRESETS_KEY = "haptics_presets"
        private const val INTERACTIONS_KEY = "haptics_interactions"
        private const val TABS_KEY = "haptics_tabs"
        private const val BOOKMARKS_KEY = "haptics_bookmarks"
        private const val QR_KEY = "haptics_qr"
        private const val DOWNLOADS_KEY = "haptics_downloads"
        private const val ADBLOCK_KEY = "haptics_adblock"
        private const val PERMISSIONS_KEY = "haptics_permissions"
        private const val REFRESH_KEY = "haptics_refresh"
        private const val MIN_DURATION_MS = 50
        private const val MAX_DURATION_MS = 1000
        private const val DURATION_STEP_MS = 10
        private const val MIN_ACTION_DURATION_MS = 10
        private const val MAX_ACTION_DURATION_MS = 500
        private const val ACTION_DURATION_STEP_MS = 1
        private const val MIN_PERCENT = 0
        private const val MAX_PERCENT = 100
        private const val PERCENT_STEP = 5
    }

    private data class HapticSetting(
        val key: String,
        val title: Int,
        val enabled: KMutableProperty0<Boolean>,
        val duration: KMutableProperty0<Int>,
        val intensity: KMutableProperty0<Int>
    )

    private data class Preset(
        val name: Int,
        val tabsDuration: Int, val tabsIntensity: Int,
        val bookmarksDuration: Int, val bookmarksIntensity: Int,
        val qrDuration: Int, val qrIntensity: Int,
        val downloadDuration: Int, val downloadIntensity: Int = 100
    )
}
