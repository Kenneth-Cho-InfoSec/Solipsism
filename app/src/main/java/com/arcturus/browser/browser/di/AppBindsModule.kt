package com.arcturus.browser.browser.di

import com.arcturus.browser.adblock.allowlist.AllowListModel
import com.arcturus.browser.adblock.allowlist.SessionAllowListModel
import com.arcturus.browser.adblock.source.AssetsHostsDataSource
import com.arcturus.browser.adblock.source.HostsDataSource
import com.arcturus.browser.adblock.source.HostsDataSourceProvider
import com.arcturus.browser.adblock.source.PreferencesHostsDataSourceProvider
import com.arcturus.browser.database.adblock.HostsDatabase
import com.arcturus.browser.database.adblock.HostsRepository
import com.arcturus.browser.database.allowlist.AdBlockAllowListDatabase
import com.arcturus.browser.database.allowlist.AdBlockAllowListRepository
import com.arcturus.browser.database.bookmark.BookmarkDatabase
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.database.downloads.DownloadsDatabase
import com.arcturus.browser.database.downloads.DownloadsRepository
import com.arcturus.browser.database.history.HistoryDatabase
import com.arcturus.browser.database.history.HistoryRepository
import com.arcturus.browser.database.vault.VaultDatabase
import com.arcturus.browser.database.vault.VaultRepository
import com.arcturus.browser.ssl.SessionSslWarningPreferences
import com.arcturus.browser.ssl.SslWarningPreferences
import dagger.Binds
import dagger.Module

/**
 * Dependency injection module used to bind implementations to interfaces.
 */
@Module
interface AppBindsModule {

    @Binds
    fun bindsBookmarkModel(bookmarkDatabase: BookmarkDatabase): BookmarkRepository

    @Binds
    fun bindsDownloadsModel(downloadsDatabase: DownloadsDatabase): DownloadsRepository

    @Binds
    fun bindsHistoryModel(historyDatabase: HistoryDatabase): HistoryRepository

    @Binds
    fun bindsVaultRepository(vaultDatabase: VaultDatabase): VaultRepository

    @Binds
    fun bindsAdBlockAllowListModel(adBlockAllowListDatabase: AdBlockAllowListDatabase): AdBlockAllowListRepository

    @Binds
    fun bindsAllowListModel(sessionAllowListModel: SessionAllowListModel): AllowListModel

    @Binds
    fun bindsSslWarningPreferences(sessionSslWarningPreferences: SessionSslWarningPreferences): SslWarningPreferences

    @Binds
    fun bindsHostsDataSource(assetsHostsDataSource: AssetsHostsDataSource): HostsDataSource

    @Binds
    fun bindsHostsRepository(hostsDatabase: HostsDatabase): HostsRepository

    @Binds
    fun bindsHostsDataSourceProvider(preferencesHostsDataSourceProvider: PreferencesHostsDataSourceProvider): HostsDataSourceProvider
}
