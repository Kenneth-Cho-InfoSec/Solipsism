package com.arcturus.browser.browser.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import com.arcturus.browser.preference.IntEnum

/** Surface finishes supported across the rail, address pill, menus, and drawers. */
enum class ChromeSurfaceStyle(override val value: Int) : IntEnum {
    SOLID(0),
    FROSTED(1),
    AMOLED_HAIRLINE(2);

    companion object {
        fun fromOrdinal(value: Int): ChromeSurfaceStyle = entries.getOrNull(value) ?: SOLID
    }
}

/** UI spacing scale for rail icons, tab rows, and floating chrome. */
enum class UiDensity(
    override val value: Int,
    val railPaddingDeltaDp: Int,
    val tabRowHeightDp: Int,
) : IntEnum {
    COMPACT(value = 0, railPaddingDeltaDp = -2, tabRowHeightDp = 48),
    STANDARD(value = 1, railPaddingDeltaDp = 0, tabRowHeightDp = 60),
    COMFORTABLE(value = 2, railPaddingDeltaDp = 2, tabRowHeightDp = 72);

    companion object {
        fun fromOrdinal(value: Int): UiDensity = entries.getOrNull(value) ?: STANDARD
    }
}

/** Visual presentation of tabs inside the Arcturus tab drawer. */
enum class TabDrawerLayoutMode(override val value: Int) : IntEnum {
    COMPACT_LIST(0),
    PREVIEW_GRID(1),
    RICH_CARDS(2);

    companion object {
        fun fromOrdinal(value: Int): TabDrawerLayoutMode = entries.getOrNull(value) ?: COMPACT_LIST
    }
}

/** Actions bindable to URL rail gestures and rail long-presses. */
enum class GestureAction(override val value: Int) : IntEnum {
    SWITCH_TAB(0),
    READER_MODE(1),
    SITE_SHIELD(2),
    SWITCH_SPACE(3),
    OPEN_TABS(4),
    SAVE_OFFLINE(5),
    CONSOLE_PLUS(6),
    IMMERSIVE_FULLSCREEN(7),
    SCROLL_TOP(8),
    NEW_TAB(9),
    NONE(10),
    COMMAND_PALETTE(11),
    SPLIT_PANE(12),
    MEDIA_HUB(13),
    WEB_CLIPPER(14),
    FULL_PAGE_SCREENSHOT(15),
    RSS_FEEDS(16),
    PANIC_BURN(17),
    FOCUS_MODE(18);

    companion object {
        fun fromOrdinal(value: Int, fallback: GestureAction): GestureAction =
            entries.getOrNull(value) ?: fallback
    }
}

/** Visual style presets for native homepage bookmark shortcuts. */
object HomepageShortcutStyle {
    const val CARD = 0
    const val CIRCLE = 1
    const val SQUIRCLE = 2
    const val MINIMAL_TEXT = 3
}

/** Vertical alignment options for the native homepage widget stack. */
object HomepageAlignment {
    const val BOTTOM = 0
    const val CENTER = 1
    const val TOP = 2
}

/** Builds a rounded chrome surface drawable styled by user geometry, surface mode, and optional Space accent. */
fun createStyledChromeBackground(
    @ColorInt baseFillColor: Int,
    @ColorInt baseStrokeColor: Int,
    cornerRadiusPx: Float,
    surfaceStyle: ChromeSurfaceStyle,
    opacityPercent: Int,
    @ColorInt accentColor: Int? = null,
    strokeWidthPx: Int = 2,
): GradientDrawable {
    val clampedOpacity = opacityPercent.coerceIn(55, 100)
    val effectiveFill = when (surfaceStyle) {
        ChromeSurfaceStyle.SOLID -> baseFillColor
        ChromeSurfaceStyle.FROSTED -> ColorUtils.setAlphaComponent(
            baseFillColor,
            ((clampedOpacity / 100f) * 255f).toInt().coerceIn(135, 255),
        )
        ChromeSurfaceStyle.AMOLED_HAIRLINE -> {
            if (ColorUtils.calculateLuminance(baseFillColor) < 0.5) Color.BLACK else Color.WHITE
        }
    }
    val effectiveStroke = when {
        accentColor != null -> ColorUtils.setAlphaComponent(accentColor, 200)
        surfaceStyle == ChromeSurfaceStyle.AMOLED_HAIRLINE -> ColorUtils.setAlphaComponent(baseStrokeColor, 220)
        else -> ColorUtils.setAlphaComponent(baseStrokeColor, 140)
    }
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx.coerceAtLeast(0f)
        setColor(effectiveFill)
        if (surfaceStyle == ChromeSurfaceStyle.AMOLED_HAIRLINE || accentColor != null) {
            setStroke(strokeWidthPx.coerceAtLeast(1), effectiveStroke)
        }
    }
}
