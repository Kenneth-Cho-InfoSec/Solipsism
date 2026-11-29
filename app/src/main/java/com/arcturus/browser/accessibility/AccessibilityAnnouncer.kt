package com.arcturus.browser.accessibility

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.arcturus.browser.R

/** Delivers important state changes to TalkBack and other accessibility services. */
object AccessibilityAnnouncer {
    fun announce(root: View, message: CharSequence, enabled: Boolean = true) {
        if (!enabled || message.isEmpty()) return
        if (root is ViewGroup) {
            val announcer = root.findViewById<TextView>(R.id.accessibility_live_region_announcer)
                ?: TextView(root.context).apply {
                    id = R.id.accessibility_live_region_announcer
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    alpha = 0f
                    root.addView(this, ViewGroup.LayoutParams(1, 1))
                }
            if (announcer.text == message) {
                announcer.text = ""
            }
            announcer.text = message
        } else {
            root.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            ViewCompat.setStateDescription(root, message)
        }
    }
}
