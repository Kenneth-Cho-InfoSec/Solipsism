package com.arcturus.browser.browser.tab

import android.os.Bundle
import java.util.UUID
import javax.inject.Inject

data class ClosedTabEntry(
    val id: String,
    val title: String,
    val url: String,
    val closedAtMs: Long,
    val bundle: Bundle,
)

/**
 * Stores recently closed tabs for instant undo reopen (`Ctrl+Shift+T`) and history inspection.
 */
class RecentTabModel @Inject constructor() {

    private val entries: ArrayDeque<ClosedTabEntry> = ArrayDeque()

    fun lastClosed(): Bundle? = entries.removeLastOrNull()?.bundle

    fun addClosedTab(savedBundle: Bundle) {
        recordClosedTab(title = "", url = "", savedBundle = savedBundle)
    }

    fun recordClosedTab(
        title: String,
        url: String,
        savedBundle: Bundle,
    ) {
        entries.addLast(
            ClosedTabEntry(
                id = UUID.randomUUID().toString(),
                title = title.ifBlank { url },
                url = url,
                closedAtMs = System.currentTimeMillis(),
                bundle = savedBundle,
            ),
        )
        while (entries.size > MAX_CLOSED_TABS) {
            entries.removeFirst()
        }
    }

    fun history(): List<ClosedTabEntry> = entries.toList().asReversed()

    fun popEntry(id: String): ClosedTabEntry? {
        val target = entries.firstOrNull { it.id == id } ?: return null
        entries.remove(target)
        return target
    }

    fun clear() {
        entries.clear()
    }

    private companion object {
        private const val MAX_CLOSED_TABS = 25
    }
}
