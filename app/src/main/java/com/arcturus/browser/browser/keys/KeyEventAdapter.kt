package com.arcturus.browser.browser.keys

import android.view.KeyEvent
import javax.inject.Inject

/**
 * Adapts [KeyEvents][KeyEvent] to [KeyCombos][KeyCombo].
 */
class KeyEventAdapter @Inject constructor() {

    /**
     * Adapt the [event] or return null if the key combo is unsupported.
     */
    fun adaptKeyEvent(event: KeyEvent): KeyCombo? = when {
        event.isCtrlPressed -> when (event.keyCode) {
            // Search in page
            KeyEvent.KEYCODE_F -> KeyCombo.CTRL_F

            // Command palette
            KeyEvent.KEYCODE_K -> KeyCombo.CTRL_K

            // New tab / Reopen closed tab
            KeyEvent.KEYCODE_T -> if (event.isShiftPressed) KeyCombo.CTRL_SHIFT_T else KeyCombo.CTRL_T

            // Close current tab
            KeyEvent.KEYCODE_W -> KeyCombo.CTRL_W

            // Close browser
            KeyEvent.KEYCODE_Q -> KeyCombo.CTRL_Q

            // Refresh
            KeyEvent.KEYCODE_R -> KeyCombo.CTRL_R

            KeyEvent.KEYCODE_TAB -> if (event.isShiftPressed) {
                // Go back one tab
                KeyCombo.CTRL_SHIFT_TAB
            } else {
                // Go forward one tab
                KeyCombo.CTRL_TAB
            }

            else -> null
        }

        // Highlight search field
        event.keyCode == KeyEvent.KEYCODE_SEARCH -> KeyCombo.SEARCH

        // Alt + tab number
        event.isAltPressed -> when (event.keyCode) {
            // Choose tab by number
            KeyEvent.KEYCODE_0 -> KeyCombo.ALT_0
            KeyEvent.KEYCODE_1 -> KeyCombo.ALT_1
            KeyEvent.KEYCODE_2 -> KeyCombo.ALT_2
            KeyEvent.KEYCODE_3 -> KeyCombo.ALT_3
            KeyEvent.KEYCODE_4 -> KeyCombo.ALT_4
            KeyEvent.KEYCODE_5 -> KeyCombo.ALT_5
            KeyEvent.KEYCODE_6 -> KeyCombo.ALT_6
            KeyEvent.KEYCODE_7 -> KeyCombo.ALT_8
            KeyEvent.KEYCODE_8 -> KeyCombo.ALT_8
            KeyEvent.KEYCODE_9 -> KeyCombo.ALT_9
            else -> null
        }

        else -> null
    }

}
