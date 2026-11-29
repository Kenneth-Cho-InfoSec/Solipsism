package com.arcturus.browser.browser.ui

import android.graphics.Color
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChromeAppearanceConfigTest {

    @Test
    fun `builds styled chrome drawables across surface styles and accent rings`() {
        val frosted = createStyledChromeBackground(
            baseFillColor = Color.WHITE,
            baseStrokeColor = Color.GRAY,
            cornerRadiusPx = 24f,
            surfaceStyle = ChromeSurfaceStyle.FROSTED,
            opacityPercent = 80,
            accentColor = 0xFF2563EB.toInt(),
        )
        assertThat(frosted.cornerRadius).isEqualTo(24f)

        val amoled = createStyledChromeBackground(
            baseFillColor = Color.DKGRAY,
            baseStrokeColor = Color.LTGRAY,
            cornerRadiusPx = 0f,
            surfaceStyle = ChromeSurfaceStyle.AMOLED_HAIRLINE,
            opacityPercent = 100,
        )
        assertThat(amoled.color?.defaultColor).isEqualTo(Color.BLACK)
        assertThat(amoled.cornerRadius).isZero()
    }
}
