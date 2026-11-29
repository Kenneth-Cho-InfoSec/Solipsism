package com.arcturus.browser.settings.activity

import com.arcturus.browser.AppTheme
import com.arcturus.browser.AccentPalette
import com.arcturus.browser.R
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.i18n.TranslationOverrides
import com.arcturus.browser.utils.ThemeUtils
import com.arcturus.browser.utils.CustomFontManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.drawable.toDrawable
import javax.inject.Inject

abstract class ThemableSettingsActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TranslationOverrides.wrap(newBase))
    }

    private var themeId: AppTheme = AppTheme.LIGHT
    private var appliedSystemAccent: Int? = null

    @Inject internal lateinit var userPreferences: UserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        injector.inject(this)
        themeId = userPreferences.useTheme
        val effectiveTheme = themeId.effective(this)

        // set the theme
        val themeRes = when (effectiveTheme) {
            AppTheme.LIGHT -> R.style.Theme_SettingsTheme
            AppTheme.DARK -> R.style.Theme_SettingsTheme_Dark
            AppTheme.BLACK -> R.style.Theme_SettingsTheme_Black
            AppTheme.SYSTEM -> error("System theme must be resolved before applying it")
        }
        setTheme(themeRes)
        val bgColor = if (effectiveTheme == AppTheme.LIGHT) {
            ThemeUtils.getPrimaryColor(this)
        } else {
            ThemeUtils.getPrimaryColorDark(this)
        }
        window.setBackgroundDrawable(bgColor.toDrawable())
        theme.applyStyle(
            AccentPalette.overlayFor(
                effectiveTheme,
                userPreferences.accentPalette,
                userPreferences.matchSystemAccent
            ),
            true
        )
        appliedSystemAccent = AccentPalette.systemAccentFingerprint(this)
        super.onCreate(savedInstanceState)

        resetPreferences()
        CustomFontManager.applyToViewTree(window.decorView, userPreferences.customFontPath)
    }

    private fun resetPreferences() {
        val barColor = if (userPreferences.useBlackStatusBar) {
            Color.BLACK
        } else {
            ThemeUtils.getStatusBarColor(this)
        }
        val isDark = userPreferences.useBlackStatusBar ||
            userPreferences.useTheme.effective(this) != AppTheme.LIGHT
        enableEdgeToEdge(
            statusBarStyle = if (isDark) {
                SystemBarStyle.dark(barColor)
            } else {
                SystemBarStyle.light(barColor, barColor)
            }
        )
    }

    override fun onResume() {
        super.onResume()
        val systemAccent = AccentPalette.systemAccentFingerprint(this)
        if (userPreferences.matchSystemAccent && systemAccent != appliedSystemAccent) {
            recreate()
            return
        }
        resetPreferences()
        CustomFontManager.applyToViewTree(window.decorView, userPreferences.customFontPath)
        if (userPreferences.useTheme != themeId) {
            recreate()
        }
    }

}
