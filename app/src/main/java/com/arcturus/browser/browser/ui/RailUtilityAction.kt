package com.arcturus.browser.browser.ui

import com.arcturus.browser.R
import com.arcturus.browser.preference.IntEnum

/** The action exposed by the configurable Arcturus rail utility button. */
enum class RailUtilityAction(
    override val value: Int,
    val iconRes: Int,
    val labelRes: Int
) : IntEnum {
    QR(0, R.drawable.ic_action_qr_code, R.string.action_scan_qr),
    VAULT(1, R.drawable.ic_action_vault, R.string.action_vault),
    SCREENSHOT(2, R.drawable.ic_action_screenshot, R.string.action_screenshot),
    SWITCH_RAIL_SIDE(3, R.drawable.ic_action_swap_rail, R.string.action_switch_rail_side)
}
