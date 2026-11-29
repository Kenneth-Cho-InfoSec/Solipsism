package com.arcturus.browser.browser.data

import com.arcturus.browser.Capabilities
import com.arcturus.browser.isSupported
import com.arcturus.browser.preference.UserPreferences
import android.webkit.CookieManager
import javax.inject.Inject

/**
 * The cookie administrator used to set cookie preferences for the incognito instance.
 */
class IncognitoCookieAdministrator @Inject constructor(
    private val userPreferences: UserPreferences
) : CookieAdministrator {
    override fun adjustCookieSettings() {
        CookieManager.getInstance().setAcceptCookie(
            if (Capabilities.FULL_INCOGNITO.isSupported) userPreferences.cookiesEnabled
            else userPreferences.incognitoCookiesEnabled
        )
    }
}
