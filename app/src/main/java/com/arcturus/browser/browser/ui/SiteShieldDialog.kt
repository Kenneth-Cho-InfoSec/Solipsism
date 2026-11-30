package com.arcturus.browser.browser.ui

import android.app.Activity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.arcturus.browser.R
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.preference.SitePermissionStore
import com.arcturus.browser.preference.SiteShieldProfile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial

/**
 * Displays per-origin Smart Core Routing (WebView vs Antares) and WebView shield overrides
 * without mutating global browser defaults.
 */
object SiteShieldDialog {

    fun show(
        activity: Activity,
        url: String,
        defaultCore: BrowserCore,
        profile: SiteShieldProfile,
        adsAllowed: Boolean,
        globalJsEnabled: Boolean,
        globalBlockThirdPartyCookies: Boolean,
        activeUserScriptCount: Int,
        hasSslInfo: Boolean,
        allowEngineSelection: Boolean = true,
        onSelectEngine: (BrowserCore?) -> Unit,
        onToggleAds: () -> Unit,
        onToggleJs: (Boolean?) -> Unit,
        onToggleThirdPartyCookies: (Boolean?) -> Unit,
        onResetSite: () -> Unit,
        onOpenCookies: () -> Unit,
        onOpenSslDetails: () -> Unit,
    ) {
        val origin = SitePermissionStore.normalizeOrigin(url) ?: url
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val gap = (10 * density).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, gap)
        }

        val effectiveCore = profile.engineOverride ?: defaultCore
        val engineLabel = TextView(activity).apply {
            text = if (allowEngineSelection) {
                activity.getString(
                    R.string.site_shield_engine_summary,
                    engineTitle(activity, effectiveCore),
                    activity.getString(
                        if (profile.engineOverride == null) R.string.site_shield_mode_default
                        else R.string.site_shield_mode_custom
                    ),
                )
            } else {
                activity.getString(R.string.site_shield_engine_forced, engineTitle(activity, defaultCore))
            }
            setPadding(0, 0, 0, gap)
        }
        root.addView(engineLabel)

        val adsSwitch = SwitchMaterial(activity).apply {
            text = activity.getString(R.string.site_shield_block_ads)
            isChecked = !adsAllowed
            setOnCheckedChangeListener { _, _ -> onToggleAds() }
        }
        root.addView(adsSwitch)

        val jsSwitch = SwitchMaterial(activity).apply {
            text = activity.getString(R.string.site_shield_javascript)
            isChecked = profile.blockJavaScript?.not() ?: globalJsEnabled
            setOnCheckedChangeListener { _, enabled ->
                onToggleJs(if (enabled == globalJsEnabled) null else !enabled)
            }
        }
        root.addView(jsSwitch)

        val cookiesSwitch = SwitchMaterial(activity).apply {
            text = activity.getString(R.string.site_shield_block_third_party_cookies)
            isChecked = profile.blockThirdPartyCookies ?: globalBlockThirdPartyCookies
            setOnCheckedChangeListener { _, blocked ->
                onToggleThirdPartyCookies(if (blocked == globalBlockThirdPartyCookies) null else blocked)
            }
        }
        root.addView(cookiesSwitch)

        if (activeUserScriptCount > 0) {
            root.addView(
                TextView(activity).apply {
                    text = activity.resources.getQuantityString(
                        R.plurals.site_shield_userscripts_active,
                        activeUserScriptCount,
                        activeUserScriptCount,
                    )
                    setPadding(0, gap, 0, 0)
                },
            )
        }

        val engineActionBtn = if (allowEngineSelection) {
            TextView(activity).apply {
                text = activity.getString(R.string.site_shield_choose_engine)
                textSize = 15f
                setPadding(0, gap * 2, 0, gap)
                isClickable = true
                isFocusable = true
            }.also(root::addView)
        } else {
            null
        }

        val cookiesBtn = TextView(activity).apply {
            text = activity.getString(R.string.cookie_manager)
            textSize = 15f
            setPadding(0, gap, 0, gap)
            isClickable = true
            isFocusable = true
        }
        root.addView(cookiesBtn)

        val sslBtn = if (hasSslInfo) {
            TextView(activity).apply {
                text = activity.getString(R.string.site_shield_ssl_details)
                textSize = 15f
                setPadding(0, gap, 0, 0)
                isClickable = true
                isFocusable = true
            }.also(root::addView)
        } else null

        val scroll = ScrollView(activity).apply { addView(root) }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(origin)
            .setView(scroll)
            .setPositiveButton(R.string.action_ok, null)
            .setNeutralButton(R.string.site_shield_reset) { _, _ -> onResetSite() }
            .resizeAndShow()

        engineActionBtn?.setOnClickListener {
            dialog.dismiss()
            val options = arrayOf(
                activity.getString(R.string.site_shield_engine_default, engineTitle(activity, defaultCore)),
                activity.getString(R.string.browser_core_webview),
                activity.getString(R.string.browser_core_antares),
            )
            val checked = when (profile.engineOverride) {
                BrowserCore.WEBVIEW -> 1
                BrowserCore.ANTARES -> 2
                null -> 0
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.site_shield_choose_engine)
                .setSingleChoiceItems(options, checked) { picker, which ->
                    val chosen = when (which) {
                        1 -> BrowserCore.WEBVIEW
                        2 -> BrowserCore.ANTARES
                        else -> null
                    }
                    picker.dismiss()
                    onSelectEngine(chosen)
                }
                .setNegativeButton(R.string.action_cancel, null)
                .resizeAndShow()
        }
        cookiesBtn.setOnClickListener {
            dialog.dismiss()
            onOpenCookies()
        }
        sslBtn?.setOnClickListener {
            dialog.dismiss()
            onOpenSslDetails()
        }
    }

    private fun engineTitle(activity: Activity, core: BrowserCore): String = activity.getString(
        if (core == BrowserCore.ANTARES) R.string.browser_core_antares
        else R.string.browser_core_webview,
    )
}
