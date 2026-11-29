package com.arcturus.browser.audio

import android.content.Context
import android.view.View
import android.webkit.WebView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.arcturus.browser.R
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.preference.UserPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * Per-tab Media & Audio Hub dialog: mute/unmute, play/pause, playback speed,
 * Audio EQ preset, and per-origin background audio permission.
 */
object MediaHubDialog {

    fun show(
        context: Context,
        currentUrl: String,
        isMuted: Boolean,
        playbackRate: Float,
        userPreferences: UserPreferences,
        siteShieldStore: SiteShieldStore,
        activeWebView: () -> WebView?,
        onToggleMute: (Boolean) -> Unit,
        onPlaybackRateChanged: (Float) -> Unit,
    ) {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val muteSwitch = SwitchMaterial(context).apply {
            text = context.getString(R.string.media_hub_mute_tab)
            isChecked = isMuted
            setOnCheckedChangeListener { _, checked -> onToggleMute(checked) }
        }

        val playPauseBtn = Button(context).apply {
            text = context.getString(R.string.media_hub_play_pause)
            setOnClickListener {
                activeWebView()?.evaluateJavascript(MediaHubScripts.togglePlayPauseJs(), null)
            }
        }

        val speedLabel = TextView(context).apply {
            text = context.getString(R.string.media_hub_playback_speed)
        }
        val rates = MediaHubScripts.SUPPORTED_PLAYBACK_RATES
        val speedLabels = rates.map { "${it}x" }
        val speedSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, speedLabels)
            val initialIdx = rates.indexOfFirst { kotlin.math.abs(it - playbackRate) < 0.05f }
                .takeIf { it >= 0 } ?: 2
            setSelection(initialIdx, false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    onPlaybackRateChanged(rates[position])
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

        val eqSwitch = SwitchMaterial(context).apply {
            text = context.getString(R.string.settings_audio)
            isChecked = userPreferences.audioEffectsEnabled
            setOnCheckedChangeListener { _, checked ->
                userPreferences.audioEffectsEnabled = checked
                activeWebView()?.let { AudioEffectsRuntime.injectAfterPageFinished(it, userPreferences) }
            }
        }

        val eqLabel = TextView(context).apply {
            text = context.getString(R.string.settings_audio)
        }
        val presets = AudioPreset.entries
        val eqSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                presets.map { it.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase) },
            )
            setSelection(presets.indexOf(userPreferences.audioPreset).coerceAtLeast(0), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    userPreferences.audioPreset = presets[position]
                    activeWebView()?.let { AudioEffectsRuntime.injectAfterPageFinished(it, userPreferences) }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

        val bgAudioSwitch = SwitchMaterial(context).apply {
            text = context.getString(R.string.media_hub_background_audio)
            isEnabled = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")
            isChecked = siteShieldStore.profileFor(currentUrl).allowBackgroundAudio == true
            setOnCheckedChangeListener { _, checked ->
                siteShieldStore.setAllowBackgroundAudio(currentUrl, if (checked) true else null)
            }
        }

        listOf(
            muteSwitch,
            playPauseBtn,
            speedLabel,
            speedSpinner,
            eqSwitch,
            eqLabel,
            eqSpinner,
            bgAudioSwitch,
        ).forEach(container::addView)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.media_hub_title)
            .setViewWithDialogMargins(container)
            .setPositiveButton(R.string.action_ok, null)
            .resizeAndShow()
    }
}
