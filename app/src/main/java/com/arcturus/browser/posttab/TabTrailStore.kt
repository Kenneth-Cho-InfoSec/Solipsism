package com.arcturus.browser.posttab

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import com.arcturus.browser.browser.tab.TabModel
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks parent-child tab lineage and collapsed trail roots, delegating graph layout and
 * cycle-safe branch collection to Cremona.
 */
@Singleton
class TabTrailStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val parents = ConcurrentHashMap<Int, Int>()
    private val collapsedRoots = ConcurrentHashMap.newKeySet<Int>()

    init {
        loadFromPrefs()
    }

    fun linkChild(parentTabId: Int, childTabId: Int) {
        if (parentTabId == childTabId || parentTabId < 0) return
        parents[childTabId] = parentTabId
        persist()
    }

    fun removeTab(tabId: Int) {
        val removedParent = parents.remove(tabId) ?: -1
        parents.entries.forEach { entry ->
            if (entry.value == tabId) {
                if (removedParent >= 0) entry.setValue(removedParent) else parents.remove(entry.key)
            }
        }
        collapsedRoots.remove(tabId)
        persist()
    }

    fun clearAll() {
        parents.clear()
        collapsedRoots.clear()
        persist()
    }

    fun toggleCollapse(rootTabId: Int): Boolean {
        val nowCollapsed = if (collapsedRoots.contains(rootTabId)) {
            collapsedRoots.remove(rootTabId)
            false
        } else {
            collapsedRoots.add(rootTabId)
            true
        }
        persist()
        return nowCollapsed
    }

    fun isCollapsed(tabId: Int): Boolean = tabId in collapsedRoots

    fun layoutForTabs(tabs: List<TabModel>): List<TrailLayoutRow> {
        val nodes = tabs.map { tab ->
            Triple(tab.id, parents[tab.id] ?: -1, tab.id in collapsedRoots)
        }
        return CremonaPostTabEngine.layoutTrailGraph(nodes)
    }

    fun collectBranch(tabs: List<TabModel>, rootTabId: Int): List<Int> {
        val nodes = tabs.map { tab ->
            Triple(tab.id, parents[tab.id] ?: -1, tab.id in collapsedRoots)
        }
        return CremonaPostTabEngine.collectTrailBranch(nodes, rootTabId)
    }

    private fun loadFromPrefs() {
        runCatching {
            val raw = preferences.getString(KEY_TRAIL_PARENTS, null) ?: return
            val obj = JSONObject(raw)
            obj.keys().forEach { k ->
                val child = k.toIntOrNull() ?: return@forEach
                val parent = obj.optInt(k, -1)
                if (parent >= 0) parents[child] = parent
            }
            val arr = JSONArray(preferences.getString(KEY_TRAIL_COLLAPSED, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                collapsedRoots.add(arr.optInt(i))
            }
        }
    }

    private fun persist() {
        val obj = JSONObject()
        parents.forEach { (child, parent) -> obj.put(child.toString(), parent) }
        val arr = JSONArray()
        collapsedRoots.forEach { arr.put(it) }
        preferences.edit {
            putString(KEY_TRAIL_PARENTS, obj.toString())
            putString(KEY_TRAIL_COLLAPSED, arr.toString())
        }
    }

    companion object {
        private const val KEY_TRAIL_PARENTS = "postTabTrailParents"
        private const val KEY_TRAIL_COLLAPSED = "postTabTrailCollapsed"
    }
}
