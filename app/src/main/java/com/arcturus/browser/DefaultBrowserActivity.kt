package com.arcturus.browser

import com.arcturus.browser.browser.BrowserActivity

/**
 * The default browsing experience.
 */
class DefaultBrowserActivity : BrowserActivity() {
    override fun isIncognito(): Boolean = false

    override fun homeIcon(): Int = R.drawable.ic_action_home
}
