package com.arcturus.browser.posttab

import android.content.Context
import android.graphics.Color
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
 * 80%-height floating Peek Sheet for zero-tab detours, powered by Cremona gesture classification.
 */
class PeekSheetController(
    private val context: Context,
    private val uiLayout: ViewGroup,
    private val adBlocker: AdBlocker,
    private val onPromoteToTab: (url: String) -> Unit,
    private val onOpenInSplitPane: (url: String) -> Unit,
) {
    private var scrimView: View? = null
    private var sheetContainer: LinearLayout? = null
    private var peekWebView: WebView? = null
    private var titleView: TextView? = null
    @Volatile private var currentPeekUrl: String = ""

    val isOpen: Boolean
        get() = sheetContainer != null

    fun open(url: String) {
        val cleaned = PrivacyUrlGuard.stripTrackingParams(url).url.takeIf { it.isNotBlank() } ?: url
        if (isOpen) {
            currentPeekUrl = cleaned
            peekWebView?.loadUrl(cleaned)
            return
        }
        val density = context.resources.displayMetrics.density
        val scrim = View(context).apply {
            setBackgroundColor(Color.argb(120, 0, 0, 0))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setOnClickListener { close() }
        }

        val sheetHeight = (uiLayout.height.takeIf { it > 0 } ?: (720 * density).toInt()) * 4 / 5
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    24 * density, 24 * density,
                    24 * density, 24 * density,
                    0f, 0f, 0f, 0f,
                )
                setColor(ThemeUtils.getColor(context, R.attr.colorSurface))
            }
            elevation = 16 * density
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                sheetHeight,
                Gravity.BOTTOM,
            )
        }

        val header = createHeader(cleaned, density)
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
                    return if (adBlocker.isAd(reqUrl, currentPeekUrl)) {
                        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    } else {
                        null
                    }
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!url.isNullOrBlank()) currentPeekUrl = url
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (!url.isNullOrBlank()) currentPeekUrl = url
                    titleView?.text = view.title?.takeIf(String::isNotBlank)
                        ?: hostOrUrl(url.orEmpty())
                }
            }
            currentPeekUrl = cleaned
            loadUrl(cleaned)
        }
        peekWebView = webView
        sheet.addView(header)
        sheet.addView(webView)

        scrimView = scrim
        sheetContainer = sheet
        uiLayout.addView(scrim)
        uiLayout.addView(sheet)
    }

    private fun createHeader(initialUrl: String, density: Float): LinearLayout {
        val iconTint = ThemeUtils.getColor(context, R.attr.iconColor)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
        }

        val title = TextView(context).apply {
            text = hostOrUrl(initialUrl)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ThemeUtils.getColor(context, R.attr.colorOnSurface))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = title

        fun btn(iconRes: Int, descRes: Int, onClick: () -> Unit): ImageButton =
            ImageButton(context).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint)
                setBackgroundResource(R.drawable.arcturus_blend_button_background)
                contentDescription = context.getString(descRes)
                val size = (38 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size)
                setOnClickListener { onClick() }
            }

        val promoteBtn = btn(R.drawable.ic_action_tabs, R.string.peek_promote_tab) {
            val url = currentPeekUrl.ifBlank { initialUrl }
            close()
            onPromoteToTab(url)
        }
        val splitBtn = btn(R.drawable.ic_action_swap_rail, R.string.peek_open_split) {
            val url = currentPeekUrl.ifBlank { initialUrl }
            close()
            onOpenInSplitPane(url)
        }
        val closeBtn = btn(R.drawable.ic_action_delete, R.string.peek_dismiss) {
            close()
        }

        var downX = 0f
        var downY = 0f
        var downTime = 0L
        header.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downTime = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - downY).coerceAtLeast(0f)
                    sheetContainer?.translationY = dy
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = (event.rawX - downX).toDouble()
                    val dy = (event.rawY - downY).toDouble()
                    val dt = (System.currentTimeMillis() - downTime).toDouble().coerceAtLeast(1.0)
                    val h = (sheetContainer?.height ?: 800).toDouble()
                    when (CremonaPostTabEngine.classifyPeekGesture(dx, dy, dt, h)) {
                        PeekGestureVerdict.DISMISS_DOWN -> close()
                        PeekGestureVerdict.PROMOTE_UP -> {
                            val url = currentPeekUrl.ifBlank { initialUrl }
                            close()
                            onPromoteToTab(url)
                        }
                        PeekGestureVerdict.SNAP_SPLIT_SIDE -> {
                            val url = currentPeekUrl.ifBlank { initialUrl }
                            close()
                            onOpenInSplitPane(url)
                        }
                        PeekGestureVerdict.STAY -> {
                            sheetContainer?.animate()?.translationY(0f)?.setDuration(150)?.start()
                            v.performClick()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        header.addView(title)
        header.addView(promoteBtn)
        header.addView(splitBtn)
        header.addView(closeBtn)
        return header
    }

    fun canGoBack(): Boolean = peekWebView?.canGoBack() == true

    fun goBack() {
        peekWebView?.goBack()
    }

    fun close() {
        scrimView?.let(uiLayout::removeView)
        scrimView = null
        sheetContainer?.let(uiLayout::removeView)
        sheetContainer = null
        peekWebView?.apply {
            stopLoading()
            destroy()
        }
        peekWebView = null
        titleView = null
    }

    fun onPause() {
        peekWebView?.onPause()
    }

    fun onResume() {
        peekWebView?.onResume()
    }

    fun destroy() {
        close()
    }

    private fun hostOrUrl(url: String): String =
        runCatching { URI(url).host }.getOrNull()?.takeIf(String::isNotBlank) ?: url
}
