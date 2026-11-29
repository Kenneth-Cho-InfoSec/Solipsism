package com.arcturus.browser.browser.ui

import com.arcturus.browser.preference.IntEnum

/**
 * Supported tab display configurations.
 */
enum class TabConfiguration(override val value: Int) : IntEnum {
    DESKTOP(0),
    DRAWER_SIDE(1),
    DRAWER_BOTTOM(2),
    ARCTURUS(3)
}
