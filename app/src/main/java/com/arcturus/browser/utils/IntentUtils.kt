package com.arcturus.browser.utils

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.webkit.WebView
import com.arcturus.browser.DefaultBrowserActivity
import com.arcturus.browser.R
import java.net.URISyntaxException

/**
 * Open an http(s) URL in Arcturus's own browser window instead of the system
 * default browser. All in-app links must go through this so tapping them never
 * escapes to an external browser.
 */
fun Context.openUrlInOwnBrowser(url: String) {
    if (!NavigationSecurity.isSafeHttpDestination(url)) return
    startActivity(
        Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            setClass(this@openUrlInOwnBrowser, DefaultBrowserActivity::class.java)
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }
    )
}

class IntentUtils(private val activity: Activity) {

    /**
     * Handle `intent://` URLs carrying http(s) destinations.
     *
     * Web destinations always stay inside Arcturus's WebView: the underlying
     * https URL is loaded directly instead of being handed to the system
     * resolver (which would open the default browser). Returns true when the
     * navigation was consumed here.
     */
    fun startActivityForUrl(tab: WebView?, url: String): Boolean {
        if (tab == null || !url.startsWith("intent://")) return false
        val parsedIntent = try {
            Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
        } catch (_: URISyntaxException) {
            return false
        } catch (_: RuntimeException) {
            return false
        }

        val target = parsedIntent.data?.toString()?.trim().orEmpty()
        if (!isSafeHttpUrl(target)) return false

        tab.loadUrl(target)
        return true
    }

    private fun isSafeHttpUrl(url: String): Boolean = NavigationSecurity.isSafeHttpDestination(url)

    /**
     * Shares a URL to the system.
     */
    fun shareUrl(url: String?, title: String?) {
        if (url == null || url.isSpecialUrl()) return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            title?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            putExtra(Intent.EXTRA_TEXT, url)
        }
        activity.startActivity(
            Intent.createChooser(shareIntent, activity.getString(R.string.dialog_title_share))
        )
    }
}
