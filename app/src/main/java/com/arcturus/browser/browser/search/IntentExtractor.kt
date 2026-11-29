package com.arcturus.browser.browser.search

import com.arcturus.browser.browser.BrowserContract
import com.arcturus.browser.search.SearchEngineProvider
import com.arcturus.browser.utils.NavigationSecurity
import com.arcturus.browser.utils.QUERY_PLACE_HOLDER
import com.arcturus.browser.utils.smartUrlFilter
import android.app.SearchManager
import android.content.Intent
import javax.inject.Inject

/**
 * Extracts data from an [Intent] and into a [BrowserContract.Action].
 */
class IntentExtractor @Inject constructor(private val searchEngineProvider: SearchEngineProvider) {

    /**
     * Extract the action from the [intent] or return null if no data was extracted.
     */
    fun extractUrlFromIntent(intent: Intent?): BrowserContract.Action? {
        return when (intent?.action) {
            INTENT_PANIC_TRIGGER -> BrowserContract.Action.Panic
            Intent.ACTION_WEB_SEARCH ->
                extractSearchFromIntent(intent)?.let(BrowserContract.Action::LoadUrl)

            Intent.ACTION_VIEW -> intent.dataString
                ?.let(NavigationSecurity::sanitizeUserInput)
                ?.takeIf(NavigationSecurity::isAllowedFromExternalIntent)
                ?.let(BrowserContract.Action::LoadUrl)
            else -> null
        }
    }

    private fun extractSearchFromIntent(intent: Intent): String? {
        val query = intent.getStringExtra(SearchManager.QUERY)
        val searchUrl = "${searchEngineProvider.provideSearchEngine().queryUrl}$QUERY_PLACE_HOLDER"

        return if (query?.isNotBlank() == true) {
            smartUrlFilter(query, true, searchUrl)
        } else {
            null
        }
    }

    companion object {
        private const val INTENT_PANIC_TRIGGER = "info.guardianproject.panic.action.TRIGGER"
    }
}
