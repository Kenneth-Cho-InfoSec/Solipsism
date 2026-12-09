package com.arcturus.browser.browser.ui

import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.utils.NavigationSecurity
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

/**
 * The one recipe for secondary WebViews (Peek sheet, split pane): hardened settings,
 * ad-block client, and a NavigationSecurity-gated initial load. Main tabs go through
 * WebViewFactory instead; do not copy this for them.
 */
object SecondaryWebViewFactory {

    fun create(
        context: Context,
        adBlocker: AdBlocker,
        initialUrl: String,
        currentUrl: () -> String,
        onUrlChanged: (String) -> Unit,
        onTitle: (WebView, String?) -> Unit,
    ): WebView = WebView(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val reqUrl = request.url.toString()
                return if (adBlocker.isAd(reqUrl, currentUrl())) {
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                } else {
                    null
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) onUrlChanged(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!url.isNullOrBlank()) onUrlChanged(url)
                onTitle(view, url)
            }
        }
        if (NavigationSecurity.isAllowedTopLevelNavigation(initialUrl)) {
            onUrlChanged(initialUrl)
            loadUrl(initialUrl)
        }
    }
}
