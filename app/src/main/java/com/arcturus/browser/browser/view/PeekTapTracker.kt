package com.arcturus.browser.browser.view

import android.view.MotionEvent
import android.view.View

/**
 * Tracks how many fingers are down during a link tap so Post-Tab Peek can tell
 * a one-finger tap from a two-finger tap.
 *
 * Added as a [CompositeTouchListener] delegate; it never consumes touch events.
 */
class PeekTapTracker : View.OnTouchListener {
    @Volatile private var maxPointerCount: Int = 1
    @Volatile private var tapStartX: Float = 0f
    @Volatile private var tapStartY: Float = 0f

    /** Fingers used on the most recently completed tap. */
    @Volatile var lastTapPointerCount: Int = 1
        private set

    /** Highest finger count seen so far in the in-progress gesture. */
    val currentPointerCount: Int get() = maxPointerCount

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                maxPointerCount = event.pointerCount.coerceAtLeast(1)
                tapStartX = event.rawX
                tapStartY = event.rawY
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointerCount = maxPointerCount.coerceAtLeast(event.pointerCount)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Keep remembering the higher finger count seen during the gesture.
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lastTapPointerCount = maxPointerCount.coerceAtLeast(1)
                maxPointerCount = 1
            }
        }
        return false
    }

    companion object {
        const val DELEGATE_KEY = "peekTapTracker"
    }
}
