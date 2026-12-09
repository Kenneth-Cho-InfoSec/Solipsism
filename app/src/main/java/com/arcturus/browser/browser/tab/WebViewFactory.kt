package com.arcturus.browser.browser.tab

import com.arcturus.browser.Capabilities
import com.arcturus.browser.browser.di.IncognitoMode
import com.arcturus.browser.browser.view.CompositeTouchListener
import com.arcturus.browser.browser.view.PeekTapTracker
import com.arcturus.browser.isSupported
import com.arcturus.browser.log.Logger
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.preference.userAgent
import com.arcturus.browser.userscript.UserScriptRuntime
import android.app.Activity
import android.graphics.Color
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import javax.inject.Inject

/**
 * Constructs [WebView] instances configured for the browser based on user's preferences and create
 * the headers we will send with requests.
 */
class WebViewFactory @Inject constructor(
    private val activity: Activity,
    private val logger: Logger,
    private val userPreferences: UserPreferences,
    private val userScriptRuntime: UserScriptRuntime,
    @IncognitoMode private val incognitoMode: Boolean
) {

    /**
     * Create the request headers that notify websites of various privacy and data preferences.
     */
    fun createRequestHeaders(): Map<String, String> = buildMap {
        if (userPreferences.doNotTrackEnabled) {
            put(HEADER_DNT, "1")
        }
        if (userPreferences.saveDataEnabled) {
            put(HEADER_SAVEDATA, "on")
        }
        if (userPreferences.removeIdentifyingHeadersEnabled) {
            put(HEADER_REQUESTED_WITH, "")
            put(HEADER_WAP_PROFILE, "")
        }
    }

    /**
     * Construct a [WebView] based on the user's preferences.
     */
    fun createWebView(): Lazy<WebView> = lazy {
        WebView(activity).apply {
            tag = CompositeTouchListener().also { listener ->
                setOnTouchListener(listener)
                listener.delegates[PeekTapTracker.DELEGATE_KEY] = PeekTapTracker()
            }
            isFocusableInTouchMode = true
            isFocusable = true
            setBackgroundColor(Color.WHITE)
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES

            isScrollbarFadingEnabled = true
            isSaveEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setNetworkAvailable(true)

            settings.apply {
                mediaPlaybackRequiresUserGesture = true

                if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                    WebSettingsCompat.setSafeBrowsingEnabled(this, true)
                }

                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                if (!incognitoMode || Capabilities.FULL_INCOGNITO.isSupported) {
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                } else {
                    domStorageEnabled = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }

                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                allowContentAccess = false
                // Browser pages do not need local file access. Keeping this disabled prevents a
                // compromised page from using file URLs as an additional local-data attack path.
                allowFileAccess = false
            }

            updateForPreferences()
            userScriptRuntime.attach(this)
        }
    }

    private fun WebView.updateForPreferences() {
        val modifiesHeaders = userPreferences.doNotTrackEnabled
            || userPreferences.saveDataEnabled
            || userPreferences.removeIdentifyingHeadersEnabled

        settings.defaultTextEncodingName = userPreferences.textEncoding

        settings.setGeolocationEnabled(!incognitoMode && userPreferences.locationEnabled)

        settings.userAgentString = userPreferences.userAgent(activity.application)

        settings.javaScriptEnabled = userPreferences.javaScriptEnabled
        // Scripts may only open windows without a user gesture when automatic pop-ups
        // are allowed. Sites such as eBay call window.open() from filter handlers and
        // otherwise leave a trail of blank tabs behind (#58).
        settings.javaScriptCanOpenWindowsAutomatically =
            userPreferences.javaScriptEnabled &&
                userPreferences.popupsEnabled &&
                !userPreferences.blockAutomaticPopups

        settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
        if (userPreferences.textReflowEnabled) {
            try {
                settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            } catch (e: Exception) {
                // This shouldn't be necessary, but there are a number
                // of KitKat devices that crash trying to set this
                logger.log(TAG, "Problem setting LayoutAlgorithm to TEXT_AUTOSIZING")
            }
        }

        settings.blockNetworkImage = userPreferences.blockImagesEnabled
        // Modifying headers causes SEGFAULTS, so disallow multi window if headers are enabled.
        settings.setSupportMultipleWindows(userPreferences.popupsEnabled && !modifiesHeaders)

        settings.useWideViewPort = userPreferences.useWideViewPortEnabled
        settings.loadWithOverviewMode = userPreferences.overviewModeEnabled
        settings.textZoom = when (userPreferences.textSize.coerceIn(0, 5)) {
            0 -> 200
            1 -> 150
            2 -> 125
            3 -> 100
            4 -> 75
            else -> 50
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(
            this,
            !incognitoMode && !userPreferences.blockThirdPartyCookiesEnabled
        )
    }

    companion object {
        private const val TAG = "WebViewFactory"

        const val HEADER_REQUESTED_WITH = "X-Requested-With"
        const val HEADER_WAP_PROFILE = "X-Wap-Profile"
        private const val HEADER_DNT = "DNT"
        private const val HEADER_SAVEDATA = "Save-Data"
    }

}
