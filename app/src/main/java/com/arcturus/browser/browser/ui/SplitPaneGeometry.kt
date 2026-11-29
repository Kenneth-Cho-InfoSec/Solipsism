package com.arcturus.browser.browser.ui

data class PaneBounds(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

data class SplitPaneLayout(
    val primary: PaneBounds,
    val divider: PaneBounds,
    val secondary: PaneBounds,
)

/**
 * Pure geometry calculator for split-pane dual-tab browsing in portrait (top/bottom)
 * and landscape (left/right) orientations, respecting rail insets.
 */
object SplitPaneGeometry {

    const val MIN_RATIO = 0.25f
    const val MAX_RATIO = 0.75f

    fun clampSplitRatio(ratio: Float): Float = ratio.coerceIn(MIN_RATIO, MAX_RATIO)

    fun compute(
        containerWidth: Int,
        containerHeight: Int,
        isLandscape: Boolean,
        splitRatio: Float,
        dividerThicknessPx: Int,
        insetLeft: Int = 0,
        insetTop: Int = 0,
        insetRight: Int = 0,
        insetBottom: Int = 0,
    ): SplitPaneLayout {
        val ratio = clampSplitRatio(splitRatio)
        val usableWidth = (containerWidth - insetLeft - insetRight).coerceAtLeast(1)
        val usableHeight = (containerHeight - insetTop - insetBottom).coerceAtLeast(1)
        val dividerSize = dividerThicknessPx.coerceAtLeast(1)

        return if (isLandscape) {
            val available = (usableWidth - dividerSize).coerceAtLeast(2)
            val primaryW = (available * ratio).toInt().coerceIn(1, available - 1)
            val secondaryW = (available - primaryW).coerceAtLeast(1)
            SplitPaneLayout(
                primary = PaneBounds(insetLeft, insetTop, primaryW, usableHeight),
                divider = PaneBounds(insetLeft + primaryW, insetTop, dividerSize, usableHeight),
                secondary = PaneBounds(insetLeft + primaryW + dividerSize, insetTop, secondaryW, usableHeight),
            )
        } else {
            val available = (usableHeight - dividerSize).coerceAtLeast(2)
            val primaryH = (available * ratio).toInt().coerceIn(1, available - 1)
            val secondaryH = (available - primaryH).coerceAtLeast(1)
            SplitPaneLayout(
                primary = PaneBounds(insetLeft, insetTop, usableWidth, primaryH),
                divider = PaneBounds(insetLeft, insetTop + primaryH, usableWidth, dividerSize),
                secondary = PaneBounds(insetLeft, insetTop + primaryH + dividerSize, usableWidth, secondaryH),
            )
        }
    }
}
