/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.settings.activity

import com.arcturus.browser.R
import com.arcturus.browser.browser.ui.ChromeBackgroundImageStore
import com.arcturus.browser.settings.fragment.AbstractSettingsFragment
import com.arcturus.browser.settings.fragment.RootSettingsFragment
import android.os.Bundle
import android.view.MenuItem
import android.widget.EditText
import android.widget.ImageView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : ThemableSettingsActivity(),
    PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private var settingsSearchQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.settings_root)
        applySettingsBackground()
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        findViewById<EditText>(R.id.settings_search).doOnTextChanged { s, _, _, _ ->
            settingsSearchQuery = s?.toString().orEmpty()
            applySettingsSearch()
        }
        supportFragmentManager.addOnBackStackChangedListener(::applySettingsSearch)

        // Let FragmentManager restore the current nested settings page after a configuration
        // or theme recreation. Replacing it unconditionally would always send the user back to
        // the root settings screen.
        if (savedInstanceState == null) {
            val startFragment = intent.getStringExtra(EXTRA_INITIAL_FRAGMENT)?.let { name ->
                runCatching {
                    supportFragmentManager.fragmentFactory.instantiate(classLoader, name)
                }.getOrNull()
            } ?: RootSettingsFragment()
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.root, startFragment)
                .commit()
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (supportFragmentManager.popBackStackImmediate()) return
                    if (intent.getBooleanExtra(EXTRA_RETURN_TO_CALLER, false)) finish()
                    else returnToBrowser()
                }
            }
        )
    }

    override fun onPreferenceStartFragment(
        caller: PreferenceFragmentCompat,
        pref: Preference
    ): Boolean {
        // Instantiate the new Fragment
        val args = pref.extras
        val fragment = supportFragmentManager.fragmentFactory.instantiate(
            classLoader,
            pref.fragment!!
        )
        fragment.arguments = args
        // Replace the existing Fragment with the new Fragment
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(
                R.anim.slide_in_from_right,
                R.anim.fade_out_scale,
                R.anim.fade_in_scale,
                R.anim.slide_out_to_right
            )
            .replace(R.id.root, fragment)
            .addToBackStack(null)
            .commit()
        supportFragmentManager.executePendingTransactions()
        applySettingsSearch()
        return true
    }

    override fun onResume() {
        super.onResume()
        applySettingsBackground()
    }

    fun hasSettingsBackgroundImage(): Boolean =
        !userPreferences.settingsBackgroundImagePath.isNullOrBlank()

    fun applySettingsBackground() {
        val imageView = findViewById<ImageView>(R.id.settings_background_image) ?: return
        val path = userPreferences.settingsBackgroundImagePath
        if (path.isNullOrBlank()) {
            imageView.setImageDrawable(null)
            imageView.isVisible = false
            (supportFragmentManager.findFragmentById(R.id.root) as? AbstractSettingsFragment)?.refreshCardOpacity()
            return
        }
        val opacity = userPreferences.settingsBackgroundImageOpacity.coerceIn(0, 100) / 100f
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { ChromeBackgroundImageStore.decodeCached(path) }
            if (isFinishing || isDestroyed) return@launch
            if (bitmap != null) {
                imageView.setImageBitmap(bitmap)
                imageView.alpha = opacity
                imageView.isVisible = true
            } else {
                imageView.setImageDrawable(null)
                imageView.isVisible = false
            }
            (supportFragmentManager.findFragmentById(R.id.root) as? AbstractSettingsFragment)?.refreshCardOpacity()
        }
    }

    private fun applySettingsSearch() {
        (supportFragmentManager.findFragmentById(R.id.root) as? AbstractSettingsFragment)
            ?.applySettingsSearch(settingsSearchQuery)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun returnToBrowser() {
        val incognito = intent.getBooleanExtra(
            SettingsNavigation.EXTRA_INCOGNITO,
            false
        )
        startActivity(SettingsNavigation.createBrowserIntent(this, incognito))
        finish()
    }

    companion object {
        /** Fully-qualified fragment class name to show instead of the root settings page. */
        const val EXTRA_INITIAL_FRAGMENT = "settings_initial_fragment"

        /** When true, back navigation finishes instead of returning to the browser. */
        const val EXTRA_RETURN_TO_CALLER = "settings_return_to_caller"
    }
}
