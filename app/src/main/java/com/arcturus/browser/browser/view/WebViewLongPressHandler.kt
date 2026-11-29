package com.arcturus.browser.browser.view

import com.arcturus.browser.browser.view.targetUrl.LongPress
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import io.reactivex.rxjava3.functions.Cancellable
import javax.inject.Inject

/**
 * Handles long presses on a [WebView] and converts them into [LongPress] events.
 */
class WebViewLongPressHandler @Inject constructor(private val activity: Activity) {

    /**
     * Configure the provided [webView] for listening to long press events and invoke [onLongClick]
     * whenever a long press is detected.
     */
    fun configure(
        webView: WebView,
        onLongClick: (LongPress) -> Unit
    ): Cancellable {
        val gestureDetector = GestureDetector(
            activity,
            CustomGestureListener(
                messageHandler = Handler(Looper.getMainLooper()) { msg ->
                    val hitTestResult = webView.hitTestResult
                    val fallbackUrl = hitTestResult.extra
                    val longPress = LongPress(
                        targetUrl = msg.data.getString("url").takeUnless(String?::isNullOrBlank) ?: fallbackUrl,
                        hitUrl = msg.data.getString("src").takeUnless(String?::isNullOrBlank) ?: fallbackUrl,
                        hitCategory = hitTestResult.type.asLongPressCategory()
                    )
                    if (longPress.targetUrl != null && longPress.hitUrl != null) {
                        onLongClick(longPress)
                    }
                    true
                },
                webView = webView
            )
        )
        webView.setCompositeTouchListener(
            "long_press",
            View.OnTouchListener { v, event ->
                gestureDetector.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP && v.isClickable) {
                    v.performClick()
                }
                false
            }
        )

        return Cancellable {
            webView.setCompositeTouchListener("long_press", null)
        }
    }

    private fun Int.asLongPressCategory(): LongPress.Category = when (this) {
        WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
        WebView.HitTestResult.IMAGE_TYPE -> LongPress.Category.IMAGE

        WebView.HitTestResult.UNKNOWN_TYPE -> LongPress.Category.UNKNOWN
        else -> LongPress.Category.LINK
    }

    private class CustomGestureListener(
        private val messageHandler: Handler,
        private val webView: WebView
    ) : GestureDetector.SimpleOnGestureListener() {

        /**
         * Without this, onLongPress is not called when user is zooming using two fingers, but is
         * when using only one.
         *
         * The required behaviour is to avoid triggering this when the user is zooming, it shouldn't
         * matter how many fingers the user is using.
         */
        private var canTriggerLongPress = true

        override fun onLongPress(e: MotionEvent) {
            if (canTriggerLongPress) {
                val msg = messageHandler.obtainMessage()
                msg.target = messageHandler
                webView.requestFocusNodeHref(msg)
            }
        }

        /**
         * Is called when the user is swiping after the doubl tap, which in our case means that they
         * are zooming.
         */
        override fun onDoubleTapEvent(e: MotionEvent): Boolean {
            canTriggerLongPress = false
            return false
        }

        /**
         * Is called when something is starting being pressed, always before onLongPress.
         */
        override fun onShowPress(e: MotionEvent) {
            canTriggerLongPress = true
        }
    }
}
