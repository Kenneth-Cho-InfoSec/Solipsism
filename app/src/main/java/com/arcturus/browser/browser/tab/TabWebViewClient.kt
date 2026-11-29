package com.arcturus.browser.browser.tab

import com.arcturus.browser.R
import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.adblock.allowlist.AllowListModel
import com.arcturus.browser.adblock.custom.CosmeticFilterRuntime
import com.arcturus.browser.adblock.custom.CustomFilterRepository
import com.arcturus.browser.databinding.DialogAuthRequestBinding
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.js.TextReflow
import com.arcturus.browser.browser.console.NetworkLog
import com.arcturus.browser.browser.console.NetworkThrottleMode
import com.arcturus.browser.log.Logger
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.security.PrivacyStatsStore
import com.arcturus.browser.audio.AudioEffectsRuntime
import com.arcturus.browser.ssl.SslState
import com.arcturus.browser.userscript.UserScriptRuntime
import android.app.Application
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.LayoutInflater
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.RenderProcessGoneDetail
import androidx.appcompat.app.AlertDialog
import androidx.webkit.WebViewAssetLoader.InternalStoragePathHandler
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import io.reactivex.rxjava3.subjects.PublishSubject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import kotlin.math.abs

/**
 * A [WebViewClient] that supports the tab adaptation.
 */
class TabWebViewClient @AssistedInject constructor(
    private val application: Application,
    private val adBlocker: AdBlocker,
    private val customFilterRepository: CustomFilterRepository,
    private val cosmeticFilterRuntime: CosmeticFilterRuntime,
    private val allowListModel: AllowListModel,
    private val urlHandler: UrlHandler,
    @Assisted private val headers: Map<String, String>,
    private val userPreferences: UserPreferences,
    private val textReflow: TextReflow,
    private val userScriptRuntime: UserScriptRuntime,
    private val sitePermissionRuntime: SitePermissionRuntime,
    private val siteShieldStore: SiteShieldStore,
    private val privacyStatsStore: PrivacyStatsStore,
    private val logger: Logger,
    @Assisted("cache") private val cacheStoragePathHandler: InternalStoragePathHandler,
    @Assisted("files") private val filesStoragePathHandler: InternalStoragePathHandler,
) : WebViewClient() {

    private val cache by lazy {
        File(application.cacheDir, "favicon-cache")
    }

    private val files by lazy {
        File(application.filesDir, "generated-html")
    }

    /**
     * Emits changes to the current URL.
     */
    val urlObservable: PublishSubject<String> = PublishSubject.create()

    /**
     * Emits changes to the current SSL state.
     */
    val sslStateObservable: PublishSubject<SslState> = PublishSubject.create()

    /**
     * Emits changes to the can go back state of the browser.
     */
    val goBackObservable: PublishSubject<Boolean> = PublishSubject.create()

    /**
     * Emits changes to the can go forward state of the browser.
     */
    val goForwardObservable: PublishSubject<Boolean> = PublishSubject.create()

    /**
     * Emit when the tab has finished rendering its content.
     */
    val finishedObservable = PublishSubject.create<Unit>()

    private var consecutiveRendererDeaths = 0

    /**
     * The current SSL state of the page.
     */
    var sslState: SslState = SslState.None
        private set

    private var currentUrl: String = ""
    private var isReflowRunning: Boolean = false
    private var zoomScale: Float = 0.0F
    private var urlWithSslError: String? = null

    private fun shouldBlockRequest(pageUrl: String, requestUrl: String): Boolean {
        val shouldBlockAd = userPreferences.adBlockEnabled &&
            !allowListModel.isUrlAllowedAds(pageUrl) &&
            (adBlocker.isAd(requestUrl, pageUrl) ||
                customFilterRepository.shouldBlockNetwork(requestUrl))
        val shouldBlockGif = userPreferences.blockGifImagesEnabled && requestUrl.isGifResource()
        return shouldBlockAd || shouldBlockGif
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        currentUrl = url
        val shield = siteShieldStore.profileFor(url)
        view.settings.javaScriptEnabled = shield.blockJavaScript?.not() ?: userPreferences.javaScriptEnabled
        runCatching {
            val block3p = shield.blockThirdPartyCookies ?: userPreferences.blockThirdPartyCookiesEnabled
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, !block3p)
        }
        urlObservable.onNext(url)
        if (urlWithSslError != url) {
            urlWithSslError = null
            sslState = if (URLUtil.isHttpsUrl(url)) {
                SslState.Valid
            } else {
                SslState.None
            }
        }
        sslStateObservable.onNext(sslState)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        logger.log(TAG, "WebView renderer exited: didCrash=${detail.didCrash()}")
        // The WebView is left with a dead renderer and will stay frozen on a stale (or black)
        // surface unless reloaded. Recover by reloading, which spawns a fresh renderer and
        // repaints. Bound rapid retries so a poison page cannot loop crash-reload forever.
        // The existing onPageStarted/onPageFinished callbacks keep loading UI consistent.
        consecutiveRendererDeaths++
        if (consecutiveRendererDeaths <= MAX_RENDERER_RECOVERY_ATTEMPTS) {
            view.post { view.reload() }
        } else {
            logger.log(TAG, "Renderer died repeatedly; giving up automatic recovery")
        }
        return true
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        // A clean load resets the renderer-death backoff.
        consecutiveRendererDeaths = 0
        ViewportZoomOverride.applyIfEnabled(view, userPreferences.allowZoomOnRestrictedPages)
        userScriptRuntime.injectAfterPageFinished(view, url)
        cosmeticFilterRuntime.injectAfterPageFinished(view, url)
        sitePermissionRuntime.injectAfterPageFinished(view, url)
        view.evaluateJavascript(AudioEffectsRuntime.SCRIPT, null)
        AudioEffectsRuntime.injectAfterPageFinished(view, userPreferences)
        urlObservable.onNext(url)
        goBackObservable.onNext(view.canGoBack())
        goForwardObservable.onNext(view.canGoForward())
        view.postVisualStateCallback(1, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                finishedObservable.onNext(Unit)
            }
        })
        if (userPreferences.adBlockEnabled && userPreferences.uBlockOriginEnabled && url.isYouTubeUrl()) {
            view.evaluateJavascript(YOUTUBE_AD_SCRIPT, null)
        }
    }


    override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
        if (view.isShown && userPreferences.textReflowEnabled) {
            if (isReflowRunning)
                return
            val changeInPercent = abs(100 - 100 / zoomScale * newScale)
            if (changeInPercent > 2.5f) {
                isReflowRunning = view.postDelayed({
                    zoomScale = newScale
                    view.evaluateJavascript(textReflow.provideJs()) { isReflowRunning = false }
                }, 100)
            }

        }
    }

    override fun onReceivedHttpAuthRequest(
        view: WebView,
        handler: HttpAuthHandler,
        host: String,
        realm: String
    ) {
        val context = view.context
        MaterialAlertDialogBuilder(context).apply {
            val dialogView = DialogAuthRequestBinding.inflate(LayoutInflater.from(context))

            val realmLabel = dialogView.authRequestRealmTextview
            val name = dialogView.authRequestUsernameEdittext
            val password = dialogView.authRequestPasswordEdittext

            realmLabel.text = context.getString(R.string.label_realm, realm)

            setView(dialogView.root)
            setTitle(R.string.title_sign_in)
            setCancelable(true)
            setPositiveButton(R.string.title_sign_in) { _, _ ->
                val user = name.text.toString()
                val pass = password.text.toString()
                handler.proceed(user.trim(), pass.trim())
                logger.log(TAG, "Attempting HTTP Authentication")
            }
            setNegativeButton(R.string.action_cancel) { _, _ ->
                handler.cancel()
            }
        }.resizeAndShow()
    }

    override fun onFormResubmission(view: WebView, dontResend: Message, resend: Message) {
        MaterialAlertDialogBuilder(view.context).apply {
            setTitle(R.string.title_form_resubmission)
            setMessage(R.string.message_form_resubmission)
            setCancelable(true)
            setPositiveButton(R.string.action_yes) { _, _ ->
                resend.sendToTarget()
            }
            setNegativeButton(R.string.action_no) { _, _ ->
                dontResend.sendToTarget()
            }
        }.resizeAndShow()
    }

    override fun onReceivedSslError(webView: WebView, handler: SslErrorHandler, error: SslError) {
        sslState = SslState.Invalid(error)
        sslStateObservable.onNext(sslState)
        urlWithSslError = webView.url
        val reasons = error.getAllSslErrorMessageCodes()
            .joinToString(", ") { application.getString(it) }
            .ifEmpty { "primaryError=${error.primaryError}" }
        logger.log(TAG, "SSL error received: $reasons")
        // Android WebView documentation requires invalid certificates to be cancelled.
        // Never allow a page with an SSL error to continue or persist an unsafe exception.
        handler.cancel()
    }

    private fun SslError.getAllSslErrorMessageCodes(): List<Int> =
        SSL_ERROR_MESSAGES.mapNotNull { (errorCode, messageResId) ->
            messageResId.takeIf { hasError(errorCode) }
        }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        return urlHandler.shouldOverrideLoading(view, request.url.toString(), headers, request.isForMainFrame) ||
            super.shouldOverrideUrlLoading(view, request)
    }

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        val url = request.url.toString()
        val method = request.method ?: "GET"
        val reqHeaders = request.requestHeaders ?: emptyMap()
        val start = System.currentTimeMillis()
        if (NetworkLog.throttleMode == NetworkThrottleMode.OFFLINE && !url.startsWith("file://")) {
            NetworkLog.record(
                url = url,
                status = 503,
                sizeBytes = 0,
                durationMs = 0,
                method = method,
                mimeType = BLOCKED_RESPONSE_MIME_TYPE,
                blocked = true,
                requestHeaders = reqHeaders,
            )
            return WebResourceResponse(
                BLOCKED_RESPONSE_MIME_TYPE,
                BLOCKED_RESPONSE_ENCODING,
                503,
                "Offline",
                emptyMap(),
                ByteArrayInputStream(emptyResponseByteArray),
            )
        }
        if (shouldBlockRequest(currentUrl, url)) {
            privacyStatsStore.recordTrackerBlocked()
            NetworkLog.record(
                url = url,
                status = 0,
                sizeBytes = 0,
                durationMs = System.currentTimeMillis() - start,
                method = method,
                mimeType = BLOCKED_RESPONSE_MIME_TYPE,
                blocked = true,
                requestHeaders = reqHeaders,
            )
            val empty = ByteArrayInputStream(emptyResponseByteArray)
            return WebResourceResponse(BLOCKED_RESPONSE_MIME_TYPE, BLOCKED_RESPONSE_ENCODING, empty)
        }
        if (NetworkLog.throttleMode == NetworkThrottleMode.SLOW_3G && !url.startsWith("file://")) {
            runCatching { Thread.sleep(280L) }
        }
        val result = if (request.url.path?.startsWith(files.path) == true) {
            filesStoragePathHandler.handle(request.url.path!!.substring(files.path.length))
        } else if (request.url.path?.startsWith(cache.path) == true) {
            cacheStoragePathHandler.handle(request.url.path!!.substring(cache.path.length))
        } else {
            super.shouldInterceptRequest(view, request)
        }
        val duration = System.currentTimeMillis() - start
        val size = runCatching { result?.data?.available()?.toLong() ?: 0L }.getOrDefault(0L)
        NetworkLog.record(
            url = url,
            status = result?.statusCode ?: 200,
            sizeBytes = size,
            durationMs = duration,
            method = method,
            mimeType = result?.mimeType.orEmpty(),
            blocked = false,
            requestHeaders = reqHeaders,
        )
        return result
    }

    /**
     * The factory for constructing the client.
     */
    @AssistedFactory
    interface Factory {

        /**
         * Create the client.
         */
        fun create(
            headers: Map<String, String>,
            @Assisted("cache") cacheStoragePathHandler: InternalStoragePathHandler,
            @Assisted("files") filesStoragePathHandler: InternalStoragePathHandler,
        ): TabWebViewClient
    }

    companion object {
        private const val TAG = "TabWebViewClient"
        /** Max automatic reloads after rapid renderer deaths before giving up. */
        private const val MAX_RENDERER_RECOVERY_ATTEMPTS = 3

        private val emptyResponseByteArray: ByteArray = byteArrayOf()

        private const val BLOCKED_RESPONSE_MIME_TYPE = "text/plain"
        private const val BLOCKED_RESPONSE_ENCODING = "utf-8"

        private val SSL_ERROR_MESSAGES = listOf(
            SslError.SSL_DATE_INVALID to R.string.message_certificate_date_invalid,
            SslError.SSL_EXPIRED to R.string.message_certificate_expired,
            SslError.SSL_IDMISMATCH to R.string.message_certificate_domain_mismatch,
            SslError.SSL_NOTYETVALID to R.string.message_certificate_not_yet_valid,
            SslError.SSL_UNTRUSTED to R.string.message_certificate_untrusted,
            SslError.SSL_INVALID to R.string.message_certificate_invalid,
        )

        private fun String.isGifResource(): Boolean = runCatching {
            URI(this).path?.lowercase()?.endsWith(".gif") == true
        }.getOrDefault(false)

        private fun String.isYouTubeUrl(): Boolean = try {
            val host = URI(this).host?.lowercase().orEmpty()
            host == "youtube.com" ||
                host.endsWith(".youtube.com") ||
                host == "youtube-nocookie.com" ||
                host.endsWith(".youtube-nocookie.com")
        } catch (exception: Exception) {
            false
        }

        private const val YOUTUBE_AD_SCRIPT = """
            (function () {
                'use strict';
                if (window.__arcturusUboYoutube) {
                    return;
                }
                window.__arcturusUboYoutube = true;
                var removeSelectors = [
                    '.ytp-ad-module',
                    '.video-ads',
                    'ytd-ad-slot-renderer',
                    'ytd-promoted-sparkles-web-renderer',
                    'ytd-display-ad-renderer',
                    'ytd-companion-slot-renderer',
                    'ytd-action-companion-ad-renderer',
                    'ytd-in-feed-ad-layout-renderer',
                    'ytd-ad-inline-playback-renderer',
                    '#player-ads',
                    '#masthead-ad'
                ];
                var skipSelectors = [
                    '.ytp-ad-skip-button',
                    '.ytp-ad-skip-button-modern',
                    '.ytp-skip-ad-button',
                    'button[class*="skip"][class*="ad"]'
                ];
                function visible(element) {
                    return element && element.offsetParent !== null;
                }
                function removeAds() {
                    removeSelectors.forEach(function (selector) {
                        document.querySelectorAll(selector).forEach(function (element) {
                            element.remove();
                        });
                    });
                }
                function skipAds() {
                    skipSelectors.forEach(function (selector) {
                        document.querySelectorAll(selector).forEach(function (button) {
                            if (visible(button)) {
                                button.click();
                            }
                        });
                    });
                    var player = document.querySelector('.html5-video-player');
                    var video = document.querySelector('video');
                    if (player && video && player.classList.contains('ad-showing')) {
                        video.muted = true;
                        video.playbackRate = 16;
                        if (isFinite(video.duration) && video.duration > 0) {
                            video.currentTime = Math.max(video.currentTime, video.duration - 0.1);
                        }
                    }
                }
                function tick() {
                    removeAds();
                    skipAds();
                }
                tick();
                setInterval(tick, 250);
                new MutationObserver(tick).observe(document.documentElement, {
                    childList: true,
                    subtree: true
                });
            }());
        """
    }
}
