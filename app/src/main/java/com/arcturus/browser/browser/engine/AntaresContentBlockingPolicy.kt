package com.arcturus.browser.browser.engine

import android.app.Application
import com.arcturus.browser.adblock.custom.CustomFilterRepository
import com.arcturus.browser.concurrency.CoroutineDispatchers
import com.arcturus.browser.database.adblock.HostsRepository
import com.arcturus.browser.preference.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Builds the compact network policy for the in-process Antares renderer. */
@Singleton
class AntaresContentBlockingPolicy @Inject constructor(
    private val application: Application,
    private val hostsRepository: HostsRepository,
    private val customFilterRepository: CustomFilterRepository,
    private val userPreferences: UserPreferences,
    private val appCoroutineScope: CoroutineScope,
    private val coroutineDispatchers: CoroutineDispatchers,
) {
    /**
     * In-memory policy text. Tab construction calls [readText] on the main
     * thread once per Antares tab; it must never touch the database or disk
     * there. A bulk hosts rewrite ([HostsDatabase.addHosts]) occupies the
     * single database dispatcher for seconds, and the old synchronous
     * `runBlocking { allHosts() }` parked main behind it past the 5s input
     * timeout (a full phone freeze on core switch). The cache may lag the
     * database until the next background refresh; filtering briefly uses the
     * previous snapshot instead of hanging the UI.
     */
    @Volatile private var cachedText: String? = null
    @Volatile private var cachedMemorySignature: MemorySignature? = null
    private var refreshJob: Job? = null

    private data class MemorySignature(
        val hostsVersion: Long,
        val ublockEnabled: Boolean,
        val customVersion: Long,
    )

    init {
        refreshAsync()
    }

    /** Returns the current policy snapshot for the in-process renderer. */
    fun readText(): String {
        // Main-thread safe by construction: memory reads only. A stale snapshot
        // is served while a background rebuild catches up; an empty policy on
        // very first launch simply means "block nothing yet" for milliseconds.
        if (cachedText == null || cachedMemorySignature != memorySignature()) {
            refreshAsync()
        }
        return cachedText.orEmpty()
    }

    /**
     * Rebuilds the snapshot off the main thread. Coalesced: concurrent callers
     * share one in-flight rebuild.
     */
    @Synchronized
    fun refreshAsync() {
        if (refreshJob?.isActive == true) return
        refreshJob = appCoroutineScope.launch(coroutineDispatchers.io) {
            rebuildSnapshot()
        }
    }

    /** Database + asset read work. Must only run on [coroutineDispatchers.io]. */
    private suspend fun rebuildSnapshot() {
        val signature = memorySignature()
        val hosts = hostsRepository.allHosts()
        val customFilters = customFilterRepository.all()
        cachedText = buildString {
            if (hosts.isEmpty()) {
                append(readAsset(HOSTS_ASSET))
            } else {
                hosts.forEach { host ->
                    if (!isNeverBlockHost(host.name)) {
                        append("||").append(host.name).appendLine("^")
                    }
                }
            }
            if (signature.ublockEnabled) {
                appendLine()
                append(readAsset(UBLOCK_ASSET))
            }
            customFilters.forEach { filter ->
                if (filter.enabled) {
                    appendLine().append(filter.line)
                }
            }
        }
        cachedMemorySignature = signature
    }

    private fun readAsset(name: String): String =
        application.assets.open(name).bufferedReader().use { it.readText() }

    private fun memorySignature() = MemorySignature(
        hostsVersion = hostsRepository.hostsVersion(),
        ublockEnabled = userPreferences.uBlockOriginEnabled,
        customVersion = customFilterRepository.version,
    )

    private companion object {
        const val HOSTS_ASSET = "hosts.txt"
        const val UBLOCK_ASSET = "ublock_origin_filters.txt"

        /**
         * Auth/captcha hosts that must never be content-blocked. Blocking
         * `gstatic.com/recaptcha` broke reddit challenge JS with
         * `SecurityError: The operation is insecure` in eval logs.
         */
        private val NEVER_BLOCK_SUFFIXES = listOf(
            "gstatic.com",
            "recaptcha.net",
            "google.com/recaptcha",
        )

        private fun isNeverBlockHost(name: String): Boolean {
            val normalized = name.trim().lowercase()
            val host = normalized.substringBefore('/')
            val path = normalized.substringAfter('/', "")
            return NEVER_BLOCK_SUFFIXES.any { entry ->
                val suffix = entry.substringBefore('/')
                val requiredPath = entry.substringAfter('/', "")
                val hostMatches = host == suffix || host.endsWith(".$suffix")
                val pathMatches = requiredPath.isEmpty() ||
                    path == requiredPath ||
                    path.startsWith("$requiredPath/")
                hostMatches && pathMatches
            }
        }
    }
}
