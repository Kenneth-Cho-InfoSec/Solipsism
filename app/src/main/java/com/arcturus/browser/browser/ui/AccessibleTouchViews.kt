package com.arcturus.browser.browser.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatTextView

/**
 * [FrameLayout] subclass for the rail tab/home button that delegates touch-triggered
 * accessibility clicks via [performClick].
 */
class RailButtonFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    private var quickClickOnTouchDown = false

    fun enableTouchDownClick() {
        quickClickOnTouchDown = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!quickClickOnTouchDown) return super.onTouchEvent(event)
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressed = true
                performClick()
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                true
            }
            else -> true
        }
    }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * [AppCompatTextView] subclass for the vertical URL rail that delegates touch-triggered
 * accessibility clicks via [performClick].
 */
class UrlRailTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {
    private var touchDelegate: ((View, MotionEvent) -> Boolean)? = null

    fun setAccessibleTouchDelegate(delegate: (View, MotionEvent) -> Boolean) {
        touchDelegate = delegate
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val delegate = touchDelegate ?: return super.onTouchEvent(event)
        val consumed = delegate.invoke(this, event)
        if (!consumed && event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
            return true
        }
        return consumed
    }

    override fun performClick(): Boolean = super.performClick()
}
