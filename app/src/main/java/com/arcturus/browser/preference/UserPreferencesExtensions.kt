package com.arcturus.browser.preference

import com.arcturus.browser.constant.chromeCompatibilityUserAgent
import com.arcturus.browser.constant.DESKTOP_USER_AGENT
import com.arcturus.browser.constant.MOBILE_USER_AGENT
import com.arcturus.browser.constant.FOLDING_USER_AGENT
import android.app.Application
import android.webkit.WebSettings

/**
 * Return the user agent chosen by the user or the custom user agent entered by the user.
 */
fun UserPreferences.userAgent(application: Application): String =
    resolveUserAgent { compat ->
        val defaultUa = WebSettings.getDefaultUserAgent(application)
        if (compat) chromeCompatibilityUserAgent(defaultUa) else defaultUa
    }

fun UserPreferences.userAgent(defaultUserAgent: String): String =
    resolveUserAgent { compat ->
        if (compat) chromeCompatibilityUserAgent(defaultUserAgent) else defaultUserAgent
    }

/**
 * Returns the user-agent override sent to Antares. An empty value means that Servo should retain
 * its own Android identity rather than inheriting the installed WebView provider's identity.
 */
fun UserPreferences.antaresUserAgent(providerUserAgent: String): String =
    resolveUserAgent { compat ->
        if (compat) chromeCompatibilityUserAgent(providerUserAgent) else ""
    }

private inline fun UserPreferences.resolveUserAgent(choiceOne: (Boolean) -> String): String =
    when (val choice = userAgentChoice) {
        1 -> choiceOne(chrompatibilityModeEnabled)
        2 -> DESKTOP_USER_AGENT
        3 -> MOBILE_USER_AGENT
        4 -> userAgentString.takeIf(String::isNotEmpty) ?: " "
        5 -> FOLDING_USER_AGENT
        else -> throw UnsupportedOperationException("Unknown userAgentChoice: $choice")
    }
