package com.arcturus.browser.adblock.allowlist

import com.arcturus.browser.database.allowlist.AdBlockAllowListRepository
import com.arcturus.browser.database.allowlist.AllowListEntry
import com.arcturus.browser.browser.di.DatabaseScheduler
import com.arcturus.browser.log.Logger
import androidx.core.net.toUri
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.disposables.CompositeDisposable
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * An in memory representation of the ad blocking whitelist. Can be queried synchronously.
 */
@Singleton
class SessionAllowListModel @Inject constructor(
    private val adBlockAllowListModel: AdBlockAllowListRepository,
    @DatabaseScheduler private val ioScheduler: Scheduler,
    private val logger: Logger
) : AllowListModel {

    private val whitelistSet = ConcurrentHashMap.newKeySet<String>()
    private val disposables = CompositeDisposable()

    init {
        adBlockAllowListModel
            .allAllowListItems()
            .map { list -> list.map { normalizeHost(it.domain) } }
            .subscribeOn(ioScheduler)
            .subscribe { hosts ->
                whitelistSet.clear()
                whitelistSet.addAll(hosts)
            }
            .also(disposables::add)
    }

    override fun isUrlAllowedAds(url: String): Boolean {
        val host = url.toUri().host?.let(::normalizeHost) ?: return false
        return whitelistSet.any { allowed ->
            host == allowed || host.endsWith(".$allowed")
        }
    }

    override fun addUrlToAllowList(url: String) {
        url.toUri().host?.let(::normalizeHost)?.let { host ->
            adBlockAllowListModel
                .allowListItemForUrl(host)
                .isEmpty
                .flatMapCompletable {
                    if (it) {
                        adBlockAllowListModel.addAllowListItem(
                            AllowListEntry(host, System.currentTimeMillis())
                        )
                    } else {
                        Completable.complete()
                    }
                }
                .subscribeOn(ioScheduler)
                .subscribe { logger.log(TAG, "whitelist item added to database") }
                .also(disposables::add)

            whitelistSet.add(host)
        }
    }

    override fun removeUrlFromAllowList(url: String) {
        url.toUri().host?.let(::normalizeHost)?.let { host ->
            adBlockAllowListModel
                .allowListItemForUrl(host)
                .flatMapCompletable(adBlockAllowListModel::removeAllowListItem)
                .subscribeOn(ioScheduler)
                .subscribe { logger.log(TAG, "whitelist item removed from database") }
                .also(disposables::add)

            whitelistSet.remove(host)
        }
    }

    private fun normalizeHost(raw: String): String =
        raw.trim().lowercase().removePrefix("www.")

    companion object {
        private const val TAG = "SessionAllowListModel"
    }
}
