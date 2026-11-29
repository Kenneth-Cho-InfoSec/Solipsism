package com.arcturus.browser.browser.console

import com.arcturus.browser.browser.engine.BrowserCore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns one [ConsoleStore] per tab id. Tabs are cheap to open and leak-prone
 * to track, so the map is bounded: beyond [MAX_TABS] the least-recently-touched
 * store is evicted. Call [release] when a tab is destroyed.
 */
@Singleton
class ConsoleStoreRepository @Inject constructor() {

    private val lock = Any()
    private val stores = object : LinkedHashMap<Int, Entry>(MAX_TABS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Entry>?): Boolean =
            size > MAX_TABS
    }

    private data class Entry(val engine: BrowserCore, val store: ConsoleStore)

    fun storeFor(tabId: Int, engine: BrowserCore): ConsoleStore {
        synchronized(lock) {
            val existing = stores[tabId]
            if (existing != null && existing.engine == engine) {
                return existing.store
            }
            val created = ConsoleStore()
            stores[tabId] = Entry(engine, created)
            return created
        }
    }

    fun release(tabId: Int) {
        synchronized(lock) {
            stores.remove(tabId)
        }
    }

    companion object {
        const val MAX_TABS = 50
    }
}
