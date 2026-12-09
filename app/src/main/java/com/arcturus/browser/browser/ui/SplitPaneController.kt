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
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.arcturus.browser.utils.NavigationSecurity
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.arcturus.browser.R
import com.arcturus.browser.adblock.AdBlocker
import com.arcturus.browser.security.PrivacyUrlGuard
import com.arcturus.browser.utils.ThemeUtils
import java.io.ByteArrayInputStream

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
    private var minimized: Boolean = false
    private var minimizedSlot: Int = 0
    private var minimizedStackSize: Int = 1
    private var savedContentParams: FrameLayout.LayoutParams? = null
    private var layoutListener: View.OnLayoutChangeListener? = null
    @Volatile private var currentSecondaryUrl: String = ""

    val isOpen: Boolean
        get() = secondaryContainer != null

    fun currentUrl(): String = secondaryWebView?.url.orEmpty()

    fun open(url: String) {
        val cleaned = PrivacyUrlGuard.stripTrackingParams(url).url.takeIf { it.isNotBlank() } ?: url
        if (isOpen) {
            if (NavigationSecurity.isAllowedTopLevelNavigation(cleaned)) secondaryWebView?.loadUrl(cleaned)
            return
        }
        val orig = contentFrame.layoutParams as FrameLayout.LayoutParams
        minimized = false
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
        minimized = false
        dividerView?.visibility = View.VISIBLE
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
            text = NavigationSecurity.hostLabel(initialUrl)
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
        val minimizeBtn = headerButton(R.drawable.ic_peek_minimize, R.string.peek_minimize) {
            toggleMinimized()
        }
        val promoteBtn = headerButton(R.drawable.ic_peek_maximize, R.string.peek_maximize) {
            val secUrl = secondaryWebView?.url ?: initialUrl
            close()
            onPromoteToMainTab(secUrl)
        }
        val closeBtn = headerButton(R.drawable.ic_peek_close, R.string.peek_close) {
            close()
        }

        header.addView(titleView)
        header.addView(backBtn)
        header.addView(swapBtn)
        header.addView(minimizeBtn)
        header.addView(promoteBtn)
        header.addView(closeBtn)

        val webView = SecondaryWebViewFactory.create(
            context = context,
            adBlocker = adBlocker,
            initialUrl = initialUrl,
            currentUrl = { currentSecondaryUrl },
            onUrlChanged = { currentSecondaryUrl = it },
            onTitle = { view, url ->
                secondaryTitleView?.text = view.title?.takeIf(String::isNotBlank)
                    ?: NavigationSecurity.hostLabel(url.orEmpty())
            },
        )
        secondaryWebView = webView

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeUtils.getColor(context, R.attr.colorSurface))
            addView(header)
            addView(webView)
        }
    }

    /** Windows-style minimize: leave only the title bar on bottom; rest stays on main page. */
    fun minimize() {
        if (minimized) return
        minimized = true
        secondaryWebView?.visibility = View.GONE
        dividerView?.visibility = View.GONE
        applyGeometry()
    }

    /** Place this minimized title bar in a bottom-up stack slot, max [MAX_MINIMIZED_TABS]. */
    fun setMinimizedSlot(slot: Int, stackSize: Int = minimizedStackSize) {
        minimizedSlot = slot.coerceIn(0, MAX_MINIMIZED_TABS - 1)
        minimizedStackSize = stackSize.coerceIn(1, MAX_MINIMIZED_TABS)
        if (minimized) applyGeometry()
    }

    fun restore() {
        if (!minimized) return
        minimized = false
        secondaryWebView?.visibility = View.VISIBLE
        dividerView?.visibility = View.VISIBLE
        applyGeometry()
    }

    fun toggleMinimized() {
        if (minimized) restore() else minimize()
    }

    private fun applyGeometry() {
        val orig = savedContentParams ?: return
        val w = uiLayout.width
        val h = uiLayout.height
        if (w <= 0 || h <= 0) return

        val density = context.resources.displayMetrics.density
        if (minimized) {
            val headerHeightPx = (40 * density).toInt()
            // Restore main pane to full; leave only split title bar on bottom.
            contentFrame.layoutParams = FrameLayout.LayoutParams(
                savedContentParams?.width ?: ViewGroup.LayoutParams.MATCH_PARENT,
                savedContentParams?.height ?: ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply {
                leftMargin = savedContentParams?.leftMargin ?: 0
                topMargin = savedContentParams?.topMargin ?: 0
                rightMargin = savedContentParams?.rightMargin ?: 0
                bottomMargin = (savedContentParams?.bottomMargin ?: 0) + minimizedStackSize * headerHeightPx
                gravity = savedContentParams?.gravity ?: Gravity.TOP or Gravity.START
            }
            dividerView?.visibility = View.GONE
            dividerView?.layoutParams = FrameLayout.LayoutParams(0, 0)
            secondaryContainer?.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                headerHeightPx,
                Gravity.BOTTOM,
            ).apply {
                leftMargin = savedContentParams?.leftMargin ?: 0
                rightMargin = savedContentParams?.rightMargin ?: 0
                bottomMargin = (savedContentParams?.bottomMargin ?: 0) + minimizedSlot * headerHeightPx
                topMargin = 0
            }
            contentFrame.requestLayout()
            secondaryContainer?.apply {
                translationY = 0f
                translationZ = 8f * density
                requestLayout()
                invalidate()
            }
            return
        }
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

    companion object {
        const val MAX_MINIMIZED_TABS = 5
    }

}
