package com.arcturus.browser.browser.ui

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
import com.arcturus.browser.security.FocusModeStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import java.net.URI

/**
 * Mindful Focus Mode & per-site time guard dialog.
 */
object FocusModeDialog {

    private val LIMITS = listOf(0, 15, 30, 60)

    fun show(
        context: Context,
        currentUrl: String,
        focusModeStore: FocusModeStore,
        activeWebView: () -> WebView?,
    ) {
        val host = runCatching { URI(currentUrl).host?.lowercase() }.getOrNull().orEmpty()
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val active = focusModeStore.isFocusActive()
        val statusText = TextView(context).apply {
            text = context.getString(
                if (active) R.string.focus_mode_active else R.string.focus_mode_inactive,
            )
        }
        val toggleSessionBtn = Button(context).apply {
            text = context.getString(
                if (active) R.string.focus_mode_stop else R.string.focus_mode_start_25,
            )
            setOnClickListener {
                if (focusModeStore.isFocusActive()) {
                    focusModeStore.stopFocusSession()
                    text = context.getString(R.string.focus_mode_start_25)
                    statusText.text = context.getString(R.string.focus_mode_inactive)
                } else {
                    focusModeStore.startFocusSession(25)
                    text = context.getString(R.string.focus_mode_stop)
                    statusText.text = context.getString(R.string.focus_mode_active)
                }
            }
        }

        val blockSwitch = SwitchMaterial(context).apply {
            text = context.getString(R.string.focus_mode_block_site)
            isEnabled = host.isNotBlank()
            isChecked = host.isNotBlank() && focusModeStore.isHostBlockedInFocus(host)
            setOnCheckedChangeListener { _, checked ->
                if (host.isNotBlank()) focusModeStore.setHostBlockedInFocus(host, checked)
            }
        }

        val graySwitch = SwitchMaterial(context).apply {
            text = context.getString(R.string.focus_mode_grayscale_site)
            isEnabled = host.isNotBlank()
            isChecked = host.isNotBlank() && focusModeStore.isGrayscale(host)
            setOnCheckedChangeListener { _, checked ->
                if (host.isNotBlank()) {
                    focusModeStore.setGrayscale(host, checked)
                    activeWebView()?.evaluateJavascript(FocusModeStore.buildGrayscaleCssJs(checked), null)
                }
            }
        }

        val limitLabel = TextView(context).apply {
            text = context.getString(R.string.focus_mode_daily_limit)
        }
        val limitLabels = LIMITS.map { mins ->
            if (mins == 0) context.getString(R.string.gesture_action_none) else "${mins}m"
        }
        val limitSpinner = Spinner(context).apply {
            isEnabled = host.isNotBlank()
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, limitLabels)
            val currentLimit = if (host.isNotBlank()) focusModeStore.dailyLimitMinutes(host) else 0
            setSelection(LIMITS.indexOf(currentLimit).coerceAtLeast(0), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (host.isNotBlank()) focusModeStore.setDailyLimitMinutes(host, LIMITS[position])
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

        listOf(statusText, toggleSessionBtn, blockSwitch, graySwitch, limitLabel, limitSpinner)
            .forEach(container::addView)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.focus_mode_title)
            .setViewWithDialogMargins(container)
            .setPositiveButton(R.string.action_ok, null)
            .resizeAndShow()
    }
}
