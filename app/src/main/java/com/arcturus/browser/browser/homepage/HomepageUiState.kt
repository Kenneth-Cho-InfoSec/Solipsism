package com.arcturus.browser.browser.homepage

import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.posttab.Watchpin
import com.arcturus.browser.reader.OfflineArticle
import com.arcturus.browser.security.PrivacyStats

data class HomepageUiState(
    val bookmarks: List<Bookmark.Entry>,
    val bookmarksVisible: Boolean,
    val bookmarkColumns: Int,
    val wallpaper: Wallpaper,
    val wallpaperOpacity: Float,
    val wallpaperPositionX: Float,
    val wallpaperPositionY: Float,
    val dateTimeVisible: Boolean,
    val timePattern: String,
    val datePattern: String,
    val dateTimeOpacity: Float,
    val mottoVisible: Boolean,
    val motto: String,
    val mottoSizeSp: Float,
    val mottoOpacity: Float,
    val privacyStats: PrivacyStats? = null,
    val alignment: Int = 0,
    val shortcutStyle: Int = 0,
    val showShortcutLabels: Boolean = true,
    val showOfflineShelf: Boolean = true,
    val widgetOrder: List<String> = listOf("datetime", "title", "motto", "privacy", "offline", "watchpins"),
    val offlineArticles: List<OfflineArticle> = emptyList(),
    val showWatchpins: Boolean = false,
    val watchpins: List<Watchpin> = emptyList(),
) {
    sealed interface Wallpaper {
        data class Bundled(val assetName: String) : Wallpaper
        data class Custom(val path: String) : Wallpaper
        data object Black : Wallpaper
    }
}
