package com.arcturus.browser.browser.tab

import android.graphics.Bitmap
import com.arcturus.browser.browser.engine.BrowserCore

/**
 * The view state for a tab.
 *
 * @param id The tab identifier.
 * @param icon The icon for the current webpage, null if there is none.
 * @param title The title of the current webpage.
 * @param isSelected True if the tab is in the foreground, false if it is in the background.
 */
data class TabViewState(
    val id: Int,
    val icon: Bitmap?,
    val title: String,
    val isSelected: Boolean,
    val preview: Pair<String?, Long>,
    val url: String = "",
    val engine: BrowserCore = BrowserCore.WEBVIEW,
    val isMuted: Boolean = false,
    val playbackRate: Float = 1.0f,
    val isHibernated: Boolean = false,
    val trailDepth: Int = 0,
    val trailRootId: Int = id,
    val trailChildCount: Int = 0,
    val isTrailCollapsed: Boolean = false,
)
