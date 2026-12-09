package com.arcturus.browser.preference

import com.arcturus.browser.device.ScreenSize
import android.content.Context
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class UserPreferencesTest {

    private fun newPreferences(): UserPreferences {
        val context: Context = RuntimeEnvironment.getApplication()
        val sharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return UserPreferences(sharedPreferences, ScreenSize(context))
    }

    @Test
    fun `boolean preferences persist across instances`() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        val first = newPreferences()
        assertThat(first.postTabModeEnabled).isTrue()
        first.postTabModeEnabled = false
        first.postTabPeekEnabled = false

        val second = newPreferences()
        assertThat(second.postTabModeEnabled).isFalse()
        assertThat(second.postTabPeekEnabled).isFalse()
    }

    @Test
    fun `int preferences persist across instances`() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        newPreferences().textSize = 5

        assertThat(newPreferences().textSize).isEqualTo(5)
    }

    private companion object {
        const val PREFS_NAME = "user_preferences_test"
    }
}
