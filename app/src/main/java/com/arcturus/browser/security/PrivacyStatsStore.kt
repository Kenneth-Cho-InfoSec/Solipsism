package com.arcturus.browser.security

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class PrivacyStats(
    val trackersBlocked: Long,
    val paramsStripped: Long,
    val threatsBlocked: Long,
    val downloadsScanned: Long,
) {
    val hasActivity: Boolean
        get() = trackersBlocked > 0 || paramsStripped > 0 || threatsBlocked > 0 || downloadsScanned > 0
}

/**
 * Persistent privacy counters surfaced on the native homepage dashboard.
 */
@Singleton
class PrivacyStatsStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val trackersBlocked = AtomicLong(preferences.getLong(KEY_TRACKERS, 0L))
    private val paramsStripped = AtomicLong(preferences.getLong(KEY_PARAMS, 0L))
    private val threatsBlocked = AtomicLong(preferences.getLong(KEY_THREATS, 0L))
    private val downloadsScanned = AtomicLong(preferences.getLong(KEY_SCANS, 0L))

    fun recordTrackerBlocked() {
        val next = trackersBlocked.incrementAndGet()
        preferences.edit { putLong(KEY_TRACKERS, next) }
    }

    fun recordParamsStripped(count: Int) {
        if (count <= 0) return
        val next = paramsStripped.addAndGet(count.toLong())
        preferences.edit { putLong(KEY_PARAMS, next) }
    }

    fun recordThreatBlocked() {
        val next = threatsBlocked.incrementAndGet()
        preferences.edit { putLong(KEY_THREATS, next) }
    }

    fun recordDownloadScanned() {
        val next = downloadsScanned.incrementAndGet()
        preferences.edit { putLong(KEY_SCANS, next) }
    }

    fun snapshot(): PrivacyStats = PrivacyStats(
        trackersBlocked = trackersBlocked.get(),
        paramsStripped = paramsStripped.get(),
        threatsBlocked = threatsBlocked.get(),
        downloadsScanned = downloadsScanned.get(),
    )

    private companion object {
        const val KEY_TRACKERS = "privacyStatTrackersBlocked"
        const val KEY_PARAMS = "privacyStatParamsStripped"
        const val KEY_THREATS = "privacyStatThreatsBlocked"
        const val KEY_SCANS = "privacyStatDownloadsScanned"
    }
}
