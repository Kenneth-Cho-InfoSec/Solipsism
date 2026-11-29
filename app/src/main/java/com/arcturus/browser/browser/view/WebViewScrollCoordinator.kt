package com.arcturus.browser.browser.view

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.BrowserRoot
import com.arcturus.browser.browser.di.ToolbarRoot
import com.arcturus.browser.databinding.BrowserBottomTabsBinding
import com.arcturus.browser.interpolator.BezierDecelerateInterpolator
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.utils.Utils
import android.app.Activity
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.Transformation
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.doOnLayout
import javax.inject.Inject

/**
 * Coordinates scrolling behavior between a [WebView] and a toolbar/search box.
 */
class WebViewScrollCoordinator @Inject constructor(
    activity: Activity,
    private val bottomTabsLayout: BrowserBottomTabsBinding?,
    @BrowserRoot private val browserLayoutContainer: ViewGroup?,
    private val browserFrame: FrameLayout,
    @ToolbarRoot private val toolbarRoot: ViewGroup,
    private val toolbar: View,
    private val userPreferences: UserPreferences,
    private val inputMethodManager: InputMethodManager,
    private val railAutoHideController: RailAutoHideController
) {

    private val gestureListener: CustomGestureListener = CustomGestureListener(
        ViewConfiguration.get(activity).scaledMaximumFlingVelocity.toFloat()
    )

    private val touchListener = TouchListener(GestureDetector(activity, gestureListener))

    private var currentToggleListener: ToggleListener? = null

    /**
     * Configure the [webView] to match its scrolling behavior with showing an hiding the toolbar.
     */
    fun configure(webView: WebView) {
        webView.setCompositeOnFocusChangeListener("keyboard") { v, hasFocus ->
            if (hasFocus) {
                inputMethodManager.hideSoftInputFromWindow(v.windowToken, 0)
            }
        }
        webView.setOnScrollChangeListener { _, scrollX, scrollY, oldScrollX, oldScrollY ->
            val dy = scrollY - oldScrollY
            if (dy != 0) {
                railAutoHideController.onWebViewScroll(dy, scrollY)
            }
        }

        if (browserLayoutContainer != null) {
            val tabs = bottomTabsLayout ?: return

            if (tabs.root.parent == null) {
                (toolbar.parent as ViewGroup?)?.removeView(toolbar)
                tabs.bottomTabContainer.addView(toolbar)
                browserLayoutContainer.addView(
                    tabs.root,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        gravity = Gravity.BOTTOM
                    }
                )
                tabs.root.doOnLayout {
                    tabs.root.translationY = tabs.bottomTabList.height.toFloat()
                    toolbarRoot.findViewById<View?>(R.id.bottom_tabs_anchor)?.let { anchor ->
                        anchor.layoutParams = anchor.layoutParams.apply {
                            height = toolbar.height
                        }
                    }
                }
            }
            return
        }

        if (toolbar.tag == FIXED_CHROME_TAG) {
            toolbar.translationY = 0f
            webView.translationY = 0f
            currentToggleListener = null
            return
        }

        if (userPreferences.fullScreenEnabled) {
            if (toolbar.parent != browserFrame) {
                (toolbar.parent as ViewGroup?)?.removeView(toolbar)

                browserFrame.addView(toolbar)
            }

            currentToggleListener?.showToolbar() ?: run {
                toolbar.translationY = 0f
            }

            toolbar.doOnLayout {
                webView.translationY = toolbar.height.toFloat()
                coordinate(toolbar, webView)
            }
        } else {
            if (toolbar.parent != toolbarRoot) {
                (toolbar.parent as ViewGroup?)?.removeView(toolbar)

                toolbarRoot.addView(toolbar, 0)
            }

            toolbar.translationY = 0f
            webView.translationY = 0f
        }
    }

    /**
     * Show the toolbar if it is hidden via scrolling. Has no effect if the toolbar is already
     * visible.
     */
    fun showToolbar() {
        currentToggleListener?.showToolbar()
    }

    private fun coordinate(toolbar: View, webView: WebView) {
        webView.setCompositeTouchListener("scroll", touchListener)

        fun startToolbarAnimation(height: Int, hiding: Boolean) {
            val animation = object : Animation() {
                override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
                    val trans = interpolatedTime * height
                    toolbar.translationY = if (hiding) -trans else trans - height
                    webView.translationY = if (hiding) height - trans else trans
                }
            }.apply {
                duration = if (userPreferences.reducedMotionEnabled) 0 else 250
                interpolator = BezierDecelerateInterpolator()
            }
            toolbar.startAnimation(animation)
        }

        val toggleListener = object : ToggleListener {
            override fun hideToolbar() {
                val height = toolbar.height
                if (toolbar.translationY > -0.01f) {
                    startToolbarAnimation(height, hiding = true)
                }
            }

            override fun showToolbar() {
                var height = toolbar.height
                if (height == 0) {
                    toolbar.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                    height = toolbar.measuredHeight
                }

                if (toolbar.translationY < -(height - 0.01f)) {
                    startToolbarAnimation(height, hiding = false)
                }
            }
        }

        touchListener.toggleListener = toggleListener
        gestureListener.toggleListener = toggleListener
        currentToggleListener = toggleListener
    }

    private interface ToggleListener {
        fun hideToolbar()

        fun showToolbar()
    }

    private class TouchListener(
        private val gestureDetector: GestureDetector
    ) : View.OnTouchListener {

        private var location: Float = 0f

        var toggleListener: ToggleListener? = null

        override fun onTouch(view: View?, arg1: MotionEvent): Boolean {
            if (view == null) return false

            if (!view.hasFocus()) {
                view.requestFocus()
            }
            val action = arg1.action
            val y = arg1.y
            if (action == MotionEvent.ACTION_DOWN) {
                location = y
            } else if (action == MotionEvent.ACTION_UP) {
                val distance = y - location
                if (distance > SCROLL_UP_THRESHOLD && view.scrollY < SCROLL_UP_THRESHOLD) {
                    toggleListener?.showToolbar()
                } else if (distance < -SCROLL_UP_THRESHOLD) {
                    toggleListener?.hideToolbar()
                }
                if (kotlin.math.abs(distance) <= SCROLL_UP_THRESHOLD && view.isClickable) {
                    view.performClick()
                }
                location = 0f
            }
            gestureDetector.onTouchEvent(arg1)

            return false
        }
    }

    /**
     * The SimpleOnGestureListener used by the [TouchListener]
     * in order to delegate show/hide events to the action bar when
     * the user flings the page. Also handles long press events so
     * that we can capture them accurately.
     */
    private class CustomGestureListener(
        private val maxFling: Float
    ) : GestureDetector.SimpleOnGestureListener() {

        var toggleListener: ToggleListener? = null

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            val power = (velocityY * 100 / maxFling).toInt()
            if (power < -10) {
                toggleListener?.hideToolbar()
            } else if (power > 15) {
                toggleListener?.showToolbar()
            }
            return super.onFling(e1, e2, velocityX, velocityY)
        }
    }

    companion object {
        private val SCROLL_UP_THRESHOLD = Utils.dpToPx(10f)
        private const val FIXED_CHROME_TAG = "arcturus_fixed_chrome"
    }
}
