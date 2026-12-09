package com.arcturus.browser.posttab

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.arcturus.browser.utils.NavigationSecurity
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.arcturus.browser.R
import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.browser.ui.SecondaryWebViewFactory
import com.arcturus.browser.security.PrivacyUrlGuard
import com.arcturus.browser.utils.ThemeUtils
import java.io.ByteArrayInputStream

/**
 * 80%-height floating Peek Sheet for zero-tab detours, powered by Cremona gesture classification.
 */
class PeekSheetController(
    private val context: Context,
    private val uiLayout: ViewGroup,
    private val adBlocker: AdBlocker,
    private val onPromoteToTab: (url: String) -> Unit,
    private val onOpenInSplitPane: (url: String) -> Unit,
    private val buttonOrder: () -> List<PeekAction> = { PeekButtonOrder.default },
) {
    private var scrimView: View? = null
    private var sheetContainer: LinearLayout? = null
    private var peekWebView: WebView? = null
    private var titleView: TextView? = null
    @Volatile private var currentPeekUrl: String = ""
    private var pendingInitialUrl: String = ""
    private var promoting: Boolean = false

    val isOpen: Boolean
        get() = sheetContainer != null

    fun open(url: String) {
        val cleaned = PrivacyUrlGuard.stripTrackingParams(url).url.takeIf { it.isNotBlank() } ?: url
        if (!NavigationSecurity.isAllowedTopLevelNavigation(cleaned)) return
        pendingInitialUrl = cleaned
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
            setOnClickListener { if (!promoting) close() }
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
        val webView = SecondaryWebViewFactory.create(
            context = context,
            adBlocker = adBlocker,
            initialUrl = cleaned,
            currentUrl = { currentPeekUrl },
            onUrlChanged = { currentPeekUrl = it },
            onTitle = { view, url ->
                titleView?.text = view.title?.takeIf(String::isNotBlank)
                    ?: NavigationSecurity.hostLabel(url.orEmpty())
            },
        )
        peekWebView = webView
        sheet.addView(header)
        sheet.addView(webView)

        scrim.alpha = 0f
        sheet.translationY = sheetHeight.toFloat()
        sheet.pivotY = sheetHeight.toFloat()
        sheet.scaleY = 0.96f

        scrimView = scrim
        sheetContainer = sheet
        uiLayout.addView(scrim)
        uiLayout.addView(sheet)

        scrim.animate()
            .alpha(1f)
            .setDuration(OPEN_ANIMATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
        sheet.animate()
            .translationY(0f)
            .scaleY(1f)
            .setDuration(OPEN_ANIMATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun createHeader(initialUrl: String, density: Float): LinearLayout {
        val iconTint = ThemeUtils.getColor(context, R.attr.iconColor)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
        }

        val title = TextView(context).apply {
            text = NavigationSecurity.hostLabel(initialUrl)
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

        val buttons = mapOf(
            PeekAction.MINIMIZE to btn(PeekAction.MINIMIZE.iconRes, PeekAction.MINIMIZE.labelRes) {
                val url = currentPeekUrl.ifBlank { initialUrl }
                close()
                onOpenInSplitPane(url)
            },
            PeekAction.MAXIMIZE to btn(PeekAction.MAXIMIZE.iconRes, PeekAction.MAXIMIZE.labelRes) {
                promote()
            },
            PeekAction.CLOSE to btn(PeekAction.CLOSE.iconRes, PeekAction.CLOSE.labelRes) {
                close()
            },
        )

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
                        PeekGestureVerdict.PROMOTE_UP -> promote()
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
        PeekButtonOrder.normalize(buttonOrder()).forEach { action ->
            buttons[action]?.let(header::addView)
        }
        return header
    }

    fun canGoBack(): Boolean = peekWebView?.canGoBack() == true

    fun goBack() {
        peekWebView?.goBack()
    }

    /**
     * Maximise the sheet into a full tab. The sheet zooms up to fill the screen, then the
     * requested URL is opened in a new tab so the user stays on the page they were reading.
     */
    private fun promote() {
        if (promoting) return
        val url = currentPeekUrl.ifBlank { pendingInitialUrl }
        val sheet = sheetContainer
        if (url.isBlank()) {
            close()
            return
        }
        if (sheet == null || sheet.height <= 0 || uiLayout.height <= 0) {
            close()
            onPromoteToTab(url)
            return
        }
        promoting = true
        val targetScale = (uiLayout.height.toFloat() / sheet.height.toFloat()).coerceAtLeast(1f)
        scrimView?.animate()?.cancel()
        sheet.animate().cancel()
        scrimView?.animate()?.alpha(0f)?.setDuration(PROMOTE_ANIMATION_MS)?.start()
        sheet.pivotY = sheet.height.toFloat()
        sheet.animate()
            .translationY(0f)
            .scaleY(targetScale)
            .setDuration(PROMOTE_ANIMATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!promoting) return@withEndAction
                promoting = false
                close()
                onPromoteToTab(url)
            }
            .start()
    }

    fun close() {
        promoting = false
        sheetContainer?.animate()?.cancel()
        scrimView?.animate()?.cancel()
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


    private companion object {
        private const val OPEN_ANIMATION_MS = 200L
        private const val PROMOTE_ANIMATION_MS = 220L
    }
}
