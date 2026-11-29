package com.arcturus.browser.browser.ui

import com.arcturus.browser.AccentPalette
import com.arcturus.browser.AppTheme
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UiThemePresetCodecTest {

    @Test
    fun `encodes and decodes full UI theme preset JSON accurately`() {
        val original = UiThemePreset.GLASS_STUDIO
        val json = UiThemePreset.encodeJson(original)
        val decoded = UiThemePreset.decodeJson(json)

        assertThat(decoded).isEqualTo(original)
        assertThat(UiThemePreset.decodeJson("not valid json")).isNull()
        assertThat(UiThemePreset.MINIMAL_AMOLED.surfaceStyle).isEqualTo(ChromeSurfaceStyle.AMOLED_HAIRLINE)
        assertThat(UiThemePreset.ONE_HANDED_COMPACT.accentPalette).isEqualTo(AccentPalette.TEAL)
        assertThat(UiThemePreset.GLASS_STUDIO.theme).isEqualTo(AppTheme.LIGHT)
    }
}
