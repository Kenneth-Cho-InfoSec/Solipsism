package com.arcturus.browser.browser.ui

import com.arcturus.browser.AccentPalette
import com.arcturus.browser.AppTheme
import com.arcturus.browser.preference.UserPreferences
import org.json.JSONObject

/** Shareable bundle of visual chrome, rail, Space, tab-drawer, and homepage settings. */
data class UiThemePreset(
    val name: String,
    val theme: AppTheme,
    val accentPalette: AccentPalette,
    val matchSystemAccent: Boolean,
    val cornerRadiusDp: Int,
    val surfaceStyle: ChromeSurfaceStyle,
    val surfaceOpacity: Int,
    val uiDensity: UiDensity,
    val tabDrawerLayoutMode: TabDrawerLayoutMode,
    val showTabEngineBadges: Boolean,
    val railPosition: ArcturusRailPosition,
    val railSize: Int,
    val homepageAlignment: Int,
    val homepageShortcutStyle: Int,
    val homepageShowShortcutLabels: Boolean,
    val homepageShowOfflineShelf: Boolean,
    val homepageWidgetOrder: String,
    val railBackgroundImageOpacity: Int = 65,
    val settingsBackgroundImageOpacity: Int = 35,
) {
    fun applyTo(prefs: UserPreferences) {
        prefs.useTheme = theme
        prefs.accentPalette = accentPalette.ordinal
        prefs.matchSystemAccent = matchSystemAccent
        prefs.chromeCornerRadiusDp = cornerRadiusDp.coerceIn(0, 28)
        prefs.chromeSurfaceStyle = surfaceStyle
        prefs.chromeSurfaceOpacity = surfaceOpacity.coerceIn(55, 100)
        prefs.uiDensity = uiDensity
        prefs.tabDrawerLayoutMode = tabDrawerLayoutMode
        prefs.showTabEngineBadges = showTabEngineBadges
        prefs.arcturusRailPosition = railPosition
        prefs.arcturusRailSize = railSize.coerceIn(30, 96)
        prefs.homepageAlignment = homepageAlignment.coerceIn(0, 2)
        prefs.homepageShortcutStyle = homepageShortcutStyle.coerceIn(0, 3)
        prefs.homepageShowShortcutLabels = homepageShowShortcutLabels
        prefs.homepageShowOfflineShelf = homepageShowOfflineShelf
        prefs.homepageWidgetOrder = homepageWidgetOrder.ifBlank { DEFAULT_WIDGET_ORDER }
        prefs.railBackgroundImageOpacity = railBackgroundImageOpacity.coerceIn(0, 100)
        prefs.settingsBackgroundImageOpacity = settingsBackgroundImageOpacity.coerceIn(0, 100)
    }

    companion object {
        const val DEFAULT_WIDGET_ORDER = "datetime,title,motto,privacy,offline"

        val MINIMAL_AMOLED = UiThemePreset(
            name = "Minimal AMOLED",
            theme = AppTheme.BLACK,
            accentPalette = AccentPalette.INDIGO,
            matchSystemAccent = false,
            cornerRadiusDp = 12,
            surfaceStyle = ChromeSurfaceStyle.AMOLED_HAIRLINE,
            surfaceOpacity = 100,
            uiDensity = UiDensity.COMPACT,
            tabDrawerLayoutMode = TabDrawerLayoutMode.COMPACT_LIST,
            showTabEngineBadges = true,
            railPosition = ArcturusRailPosition.RIGHT,
            railSize = 60,
            homepageAlignment = HomepageAlignment.CENTER,
            homepageShortcutStyle = HomepageShortcutStyle.MINIMAL_TEXT,
            homepageShowShortcutLabels = true,
            homepageShowOfflineShelf = true,
            homepageWidgetOrder = DEFAULT_WIDGET_ORDER,
        )

        val ONE_HANDED_COMPACT = UiThemePreset(
            name = "One-Handed Compact",
            theme = AppTheme.DARK,
            accentPalette = AccentPalette.TEAL,
            matchSystemAccent = false,
            cornerRadiusDp = 24,
            surfaceStyle = ChromeSurfaceStyle.SOLID,
            surfaceOpacity = 96,
            uiDensity = UiDensity.COMPACT,
            tabDrawerLayoutMode = TabDrawerLayoutMode.RICH_CARDS,
            showTabEngineBadges = true,
            railPosition = ArcturusRailPosition.BOTTOM,
            railSize = 60,
            homepageAlignment = HomepageAlignment.BOTTOM,
            homepageShortcutStyle = HomepageShortcutStyle.SQUIRCLE,
            homepageShowShortcutLabels = true,
            homepageShowOfflineShelf = true,
            homepageWidgetOrder = DEFAULT_WIDGET_ORDER,
        )

        val GLASS_STUDIO = UiThemePreset(
            name = "Glass Studio",
            theme = AppTheme.LIGHT,
            accentPalette = AccentPalette.BLUE,
            matchSystemAccent = false,
            cornerRadiusDp = 26,
            surfaceStyle = ChromeSurfaceStyle.FROSTED,
            surfaceOpacity = 82,
            uiDensity = UiDensity.COMFORTABLE,
            tabDrawerLayoutMode = TabDrawerLayoutMode.PREVIEW_GRID,
            showTabEngineBadges = true,
            railPosition = ArcturusRailPosition.RIGHT,
            railSize = 72,
            homepageAlignment = HomepageAlignment.BOTTOM,
            homepageShortcutStyle = HomepageShortcutStyle.CIRCLE,
            homepageShowShortcutLabels = true,
            homepageShowOfflineShelf = true,
            homepageWidgetOrder = DEFAULT_WIDGET_ORDER,
        )

        fun fromPreferences(prefs: UserPreferences, name: String = "Arcturus Custom"): UiThemePreset =
            UiThemePreset(
                name = name,
                theme = prefs.useTheme,
                accentPalette = AccentPalette.fromValue(prefs.accentPalette),
                matchSystemAccent = prefs.matchSystemAccent,
                cornerRadiusDp = prefs.chromeCornerRadiusDp.coerceIn(0, 28),
                surfaceStyle = prefs.chromeSurfaceStyle,
                surfaceOpacity = prefs.chromeSurfaceOpacity.coerceIn(55, 100),
                uiDensity = prefs.uiDensity,
                tabDrawerLayoutMode = prefs.tabDrawerLayoutMode,
                showTabEngineBadges = prefs.showTabEngineBadges,
                railPosition = prefs.arcturusRailPosition,
                railSize = prefs.arcturusRailSize.coerceIn(30, 96),
                homepageAlignment = prefs.homepageAlignment.coerceIn(0, 2),
                homepageShortcutStyle = prefs.homepageShortcutStyle.coerceIn(0, 3),
                homepageShowShortcutLabels = prefs.homepageShowShortcutLabels,
                homepageShowOfflineShelf = prefs.homepageShowOfflineShelf,
                homepageWidgetOrder = prefs.homepageWidgetOrder,
                railBackgroundImageOpacity = prefs.railBackgroundImageOpacity.coerceIn(0, 100),
                settingsBackgroundImageOpacity = prefs.settingsBackgroundImageOpacity.coerceIn(0, 100),
            )

        fun encodeJson(preset: UiThemePreset): String = JSONObject()
            .put("name", preset.name)
            .put("theme", preset.theme.name)
            .put("accentPalette", preset.accentPalette.name)
            .put("matchSystemAccent", preset.matchSystemAccent)
            .put("cornerRadiusDp", preset.cornerRadiusDp)
            .put("surfaceStyle", preset.surfaceStyle.name)
            .put("surfaceOpacity", preset.surfaceOpacity)
            .put("uiDensity", preset.uiDensity.name)
            .put("tabDrawerLayoutMode", preset.tabDrawerLayoutMode.name)
            .put("showTabEngineBadges", preset.showTabEngineBadges)
            .put("railPosition", preset.railPosition.name)
            .put("railSize", preset.railSize)
            .put("homepageAlignment", preset.homepageAlignment)
            .put("homepageShortcutStyle", preset.homepageShortcutStyle)
            .put("homepageShowShortcutLabels", preset.homepageShowShortcutLabels)
            .put("homepageShowOfflineShelf", preset.homepageShowOfflineShelf)
            .put("homepageWidgetOrder", preset.homepageWidgetOrder)
            .toString(2)

        fun decodeJson(raw: String): UiThemePreset? = runCatching {
            val obj = JSONObject(raw.trim())
            val theme = obj.optString("theme").let { s ->
                AppTheme.entries.firstOrNull { it.name == s } ?: AppTheme.DARK
            }
            val accent = obj.optString("accentPalette").let { s ->
                AccentPalette.entries.firstOrNull { it.name == s } ?: AccentPalette.TEAL
            }
            val surface = obj.optString("surfaceStyle").let { s ->
                ChromeSurfaceStyle.entries.firstOrNull { it.name == s } ?: ChromeSurfaceStyle.SOLID
            }
            val density = obj.optString("uiDensity").let { s ->
                UiDensity.entries.firstOrNull { it.name == s } ?: UiDensity.STANDARD
            }
            val drawerMode = obj.optString("tabDrawerLayoutMode").let { s ->
                TabDrawerLayoutMode.entries.firstOrNull { it.name == s } ?: TabDrawerLayoutMode.COMPACT_LIST
            }
            val railPos = obj.optString("railPosition").let { s ->
                ArcturusRailPosition.entries.firstOrNull { it.name == s } ?: ArcturusRailPosition.RIGHT
            }
            UiThemePreset(
                name = obj.optString("name", "Imported Preset").ifBlank { "Imported Preset" },
                theme = theme,
                accentPalette = accent,
                matchSystemAccent = obj.optBoolean("matchSystemAccent", false),
                cornerRadiusDp = obj.optInt("cornerRadiusDp", 20).coerceIn(0, 28),
                surfaceStyle = surface,
                surfaceOpacity = obj.optInt("surfaceOpacity", 92).coerceIn(55, 100),
                uiDensity = density,
                tabDrawerLayoutMode = drawerMode,
                showTabEngineBadges = obj.optBoolean("showTabEngineBadges", true),
                railPosition = railPos,
                railSize = obj.optInt("railSize", 72).coerceIn(30, 96),
                homepageAlignment = obj.optInt("homepageAlignment", 0).coerceIn(0, 2),
                homepageShortcutStyle = obj.optInt("homepageShortcutStyle", 0).coerceIn(0, 3),
                homepageShowShortcutLabels = obj.optBoolean("homepageShowShortcutLabels", true),
                homepageShowOfflineShelf = obj.optBoolean("homepageShowOfflineShelf", true),
                homepageWidgetOrder = obj.optString("homepageWidgetOrder", DEFAULT_WIDGET_ORDER),
            )
        }.getOrNull()
    }
}
