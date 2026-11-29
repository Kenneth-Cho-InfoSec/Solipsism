package com.arcturus.browser.browser.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.arcturus.browser.R
import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.security.PrivacyUrlGuard
import com.arcturus.browser.utils.ThemeUtils
import java.io.ByteArrayInputStream
import java.net.URI

/**
 * Coordinates a secondary split-pane WebView alongside `content_frame` without reparenting
 * `content_frame`, preserving `TabPager` and Antares surface lifecycles.
 */
class SplitPaneController(
    private val context: Context,
    private val uiLayout: ViewGroup,
    private val contentFrame: FrameLayout,
    private val adBlocker: AdBlocker,
    private val onSwapWithMain: (secondaryUrl: String) -> String?,
    private val onPromoteToMainTab: (url: String) -> Unit,
) {
    private var dividerView: View? = null
    private var secondaryContainer: LinearLayout? = null
    private var secondaryWebView: WebView? = null
    private var secondaryTitleView: TextView? = null
    private var splitRatio: Float = 0.5f
    private var savedContentParams: FrameLayout.LayoutParams? = null
    private var layoutListener: View.OnLayoutChangeListener? = null
    @Volatile private var currentSecondaryUrl: String = ""

    val isOpen: Boolean
        get() = secondaryContainer != null

    fun currentUrl(): String = secondaryWebView?.url.orEmpty()

    fun open(url: String) {
        val cleaned = PrivacyUrlGuard.stripTrackingParams(url).url.takeIf { it.isNotBlank() } ?: url
        if (isOpen) {
            secondaryWebView?.loadUrl(cleaned)
            return
        }
        val orig = contentFrame.layoutParams as FrameLayout.LayoutParams
        savedContentParams = FrameLayout.LayoutParams(orig.width, orig.height).apply {
            leftMargin = orig.leftMargin
            topMargin = orig.topMargin
            rightMargin = orig.rightMargin
            bottomMargin = orig.bottomMargin
            gravity = orig.gravity
        }

        val divider = createDividerView()
        val pane = createSecondaryPane(cleaned)
        dividerView = divider
        secondaryContainer = pane

        val insertIndex = (uiLayout.indexOfChild(contentFrame) + 1).coerceIn(0, uiLayout.childCount)
        uiLayout.addView(divider, insertIndex)
        uiLayout.addView(pane, insertIndex + 1)

        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyGeometry()
        }
        layoutListener = listener
        uiLayout.addOnLayoutChangeListener(listener)
        applyGeometry()
    }

    fun close() {
        layoutListener?.let(uiLayout::removeOnLayoutChangeListener)
        layoutListener = null
        dividerView?.let(uiLayout::removeView)
        dividerView = null
        secondaryContainer?.let(uiLayout::removeView)
        secondaryContainer = null
        secondaryWebView?.apply {
            stopLoading()
            destroy()
        }
        secondaryWebView = null
        secondaryTitleView = null
        savedContentParams?.let { contentFrame.layoutParams = it }
        savedContentParams = null
    }

    fun canGoBack(): Boolean = secondaryWebView?.canGoBack() == true

    fun goBack() {
        secondaryWebView?.goBack()
    }

    fun onPause() {
        secondaryWebView?.onPause()
    }

    fun onResume() {
        secondaryWebView?.onResume()
    }

    fun destroy() {
        close()
    }

    private fun createDividerView(): View {
        val density = context.resources.displayMetrics.density
        val divider = FrameLayout(context).apply {
            setBackgroundColor(ThemeUtils.getColor(context, R.attr.colorOutlineVariant))
            val handle = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4 * density
                    setColor(ThemeUtils.getColor(context, R.attr.colorOnSurfaceVariant))
                }
                layoutParams = FrameLayout.LayoutParams(
                    (36 * density).toInt(),
                    (4 * density).toInt(),
                    Gravity.CENTER,
                )
            }
            addView(handle)
        }
        divider.setOnTouchListener { v, event ->
            val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val orig = savedContentParams ?: return@setOnTouchListener false
            val usableW = (uiLayout.width - orig.leftMargin - orig.rightMargin).coerceAtLeast(1)
            val usableH = (uiLayout.height - orig.topMargin - orig.bottomMargin).coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val raw = if (isLandscape) {
                        (event.rawX - orig.leftMargin) / usableW.toFloat()
                    } else {
                        (event.rawY - orig.topMargin) / usableH.toFloat()
                    }
                    splitRatio = SplitPaneGeometry.clampSplitRatio(raw)
                    applyGeometry()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.performClick()
                    true
                }
                else -> true
            }
        }
        return divider
    }

    private fun createSecondaryPane(initialUrl: String): LinearLayout {
        val density = context.resources.displayMetrics.density
        val iconTint = ThemeUtils.getColor(context, R.attr.iconColor)
        val headerBg = ThemeUtils.getColor(context, R.attr.colorSurfaceContainer)

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(headerBg)
            setPadding((8 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (40 * density).toInt(),
            )
        }

        val titleView = TextView(context).apply {
            text = hostOrUrl(initialUrl)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ThemeUtils.getColor(context, R.attr.colorOnSurface))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        secondaryTitleView = titleView

        fun headerButton(iconRes: Int, contentDescRes: Int, onClick: () -> Unit): ImageButton =
            ImageButton(context).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint)
                setBackgroundResource(R.drawable.arcturus_blend_button_background)
                contentDescription = context.getString(contentDescRes)
                val size = (34 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size)
                setOnClickListener { onClick() }
            }

        val backBtn = headerButton(R.drawable.ic_action_back, R.string.action_back) {
            if (secondaryWebView?.canGoBack() == true) secondaryWebView?.goBack()
        }
        val swapBtn = headerButton(R.drawable.ic_action_refresh, R.string.split_pane_swap) {
            val secUrl = secondaryWebView?.url ?: initialUrl
            val mainUrl = onSwapWithMain(secUrl)
            if (!mainUrl.isNullOrBlank()) secondaryWebView?.loadUrl(mainUrl)
        }
        val promoteBtn = headerButton(R.drawable.ic_action_tabs, R.string.split_pane_open_tab) {
            val secUrl = secondaryWebView?.url ?: initialUrl
            close()
            onPromoteToMainTab(secUrl)
        }
        val closeBtn = headerButton(R.drawable.ic_action_delete, R.string.split_pane_close) {
            close()
        }

        header.addView(titleView)
        header.addView(backBtn)
        header.addView(swapBtn)
        header.addView(promoteBtn)
        header.addView(closeBtn)

        val webView = WebView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.allowFileAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    val reqUrl = request.url.toString()
                    val pageUrl = currentSecondaryUrl
                    return if (adBlocker.isAd(reqUrl, pageUrl)) {
                        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    } else {
                        null
                    }
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!url.isNullOrBlank()) currentSecondaryUrl = url
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (!url.isNullOrBlank()) currentSecondaryUrl = url
                    secondaryTitleView?.text = view.title?.takeIf(String::isNotBlank)
                        ?: hostOrUrl(url.orEmpty())
                }
            }
            currentSecondaryUrl = initialUrl
            loadUrl(initialUrl)
        }
        secondaryWebView = webView

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeUtils.getColor(context, R.attr.colorSurface))
            addView(header)
            addView(webView)
        }
    }

    private fun applyGeometry() {
        val orig = savedContentParams ?: return
        val w = uiLayout.width
        val h = uiLayout.height
        if (w <= 0 || h <= 0) return

        val density = context.resources.displayMetrics.density
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val layout = SplitPaneGeometry.compute(
            containerWidth = w,
            containerHeight = h,
            isLandscape = isLandscape,
            splitRatio = splitRatio,
            dividerThicknessPx = (14 * density).toInt(),
            insetLeft = orig.leftMargin,
            insetTop = orig.topMargin,
            insetRight = orig.rightMargin,
            insetBottom = orig.bottomMargin,
        )
        contentFrame.layoutParams = FrameLayout.LayoutParams(layout.primary.width, layout.primary.height).apply {
            leftMargin = layout.primary.left
            topMargin = layout.primary.top
        }
        dividerView?.layoutParams = FrameLayout.LayoutParams(layout.divider.width, layout.divider.height).apply {
            leftMargin = layout.divider.left
            topMargin = layout.divider.top
        }
        secondaryContainer?.layoutParams = FrameLayout.LayoutParams(layout.secondary.width, layout.secondary.height).apply {
            leftMargin = layout.secondary.left
            topMargin = layout.secondary.top
        }
    }

    private fun hostOrUrl(url: String): String =
        runCatching { URI(url).host }.getOrNull()?.takeIf(String::isNotBlank) ?: url
}
