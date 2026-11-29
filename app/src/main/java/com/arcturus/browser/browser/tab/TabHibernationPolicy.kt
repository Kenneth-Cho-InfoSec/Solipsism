package com.arcturus.browser.browser.tab

data class TabIdleSnapshot(
    val id: Int,
    val lastActiveMs: Long,
)

/**
 * Pure policy helper selecting inactive background tabs eligible for hibernation.
 */
object TabHibernationPolicy {

    fun selectTabsToHibernate(
        tabs: List<TabIdleSnapshot>,
        foregroundTabId: Int,
        nowMs: Long,
        minIdleMs: Long,
    ): List<Int> = tabs
        .filter { it.id != foregroundTabId && (nowMs - it.lastActiveMs) >= minIdleMs }
        .map { it.id }
}
