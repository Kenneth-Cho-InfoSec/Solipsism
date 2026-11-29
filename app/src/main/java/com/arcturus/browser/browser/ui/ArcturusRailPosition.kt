package com.arcturus.browser.browser.ui

import com.arcturus.browser.preference.IntEnum

/** Placement of the Arcturus rail. */
enum class ArcturusRailPosition(override val value: Int) : IntEnum {
    RIGHT(0),
    LEFT(1),
    TOP(2),
    BOTTOM(3);

    /** Internal layout selector. Top and bottom use the horizontal implementation. */
    val isExperimental: Boolean
        get() = this == TOP || this == BOTTOM
}
