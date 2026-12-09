package com.arcturus.browser.posttab

import androidx.annotation.StringRes
import com.arcturus.browser.R

/** What a link tap should do when Post-Tab Peek is active. */
enum class PeekTapAction {
    /** Open the 80%-height Peek Sheet. */
    PEEK,

    /** Skip Peek and open the linked page directly in a full tab. */
    MAXIMIZE,

    /** Leave the link to normal WebView handling (no Peek, no forced full tab). */
    DEFAULT,
}

/**
 * User-selectable mapping from one-finger vs two-finger link taps to [PeekTapAction].
 *
 * Default [ONE_PEEK_TWO_MAXIMIZE]: one finger opens Peek, two fingers open the
 * maximized website bypassing Peek. Other combinations are provided for users
 * who prefer two-finger Peek, one-finger maximize, always-Peek, always-maximize,
 * or leaving two-finger taps to normal link handling.
 */
enum class PeekTapGestureMode(
    val id: String,
    @StringRes val labelRes: Int,
    private val oneFinger: PeekTapAction,
    private val twoFinger: PeekTapAction,
) {
    ONE_PEEK_TWO_MAXIMIZE(
        "one_peek_two_maximize",
        R.string.peek_tap_one_peek_two_maximize,
        PeekTapAction.PEEK,
        PeekTapAction.MAXIMIZE,
    ),
    ONE_MAXIMIZE_TWO_PEEK(
        "one_maximize_two_peek",
        R.string.peek_tap_one_maximize_two_peek,
        PeekTapAction.MAXIMIZE,
        PeekTapAction.PEEK,
    ),
    ONE_PEEK_TWO_PEEK(
        "one_peek_two_peek",
        R.string.peek_tap_one_peek_two_peek,
        PeekTapAction.PEEK,
        PeekTapAction.PEEK,
    ),
    ONE_MAXIMIZE_TWO_MAXIMIZE(
        "one_maximize_two_maximize",
        R.string.peek_tap_one_maximize_two_maximize,
        PeekTapAction.MAXIMIZE,
        PeekTapAction.MAXIMIZE,
    ),
    ONE_PEEK_TWO_DEFAULT(
        "one_peek_two_default",
        R.string.peek_tap_one_peek_two_default,
        PeekTapAction.PEEK,
        PeekTapAction.DEFAULT,
    ),
    ONE_MAXIMIZE_TWO_DEFAULT(
        "one_maximize_two_default",
        R.string.peek_tap_one_maximize_two_default,
        PeekTapAction.MAXIMIZE,
        PeekTapAction.DEFAULT,
    );

    /** Resolve a link tap with [pointerCount] simultaneous fingers. */
    fun resolve(pointerCount: Int): PeekTapAction =
        if (pointerCount >= TWO_FINGER) twoFinger else oneFinger

    companion object {
        const val TWO_FINGER = 2
        val default: PeekTapGestureMode = ONE_PEEK_TWO_MAXIMIZE

        fun parse(raw: String?): PeekTapGestureMode =
            entries.firstOrNull { it.id == raw?.trim() } ?: default
    }
}
