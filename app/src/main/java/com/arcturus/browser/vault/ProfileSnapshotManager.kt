package com.arcturus.browser.vault

import com.arcturus.browser.adblock.custom.CustomFilterRepository
import com.arcturus.browser.audio.AudioPreset
import com.arcturus.browser.browser.tab.TabSpacesStore
import com.arcturus.browser.browser.ui.UiThemePreset
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.userscript.UserScriptManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Exports and restores encrypted local `.arcturus` profile snapshots across bookmarks,
 * Tab Spaces, Site Shields, custom filters, UserScripts, audio EQ, and UI theme presets.
 */
@Singleton
class ProfileSnapshotManager @Inject constructor(
    private val userPreferences: UserPreferences,
    private val bookmarkRepository: BookmarkRepository,
    private val tabSpacesStore: TabSpacesStore,
    private val siteShieldStore: SiteShieldStore,
    private val customFilterRepository: CustomFilterRepository,
    private val userScriptManager: UserScriptManager,
) {
    fun exportEncrypted(passphrase: CharArray): ByteArray {
        val bookmarks = bookmarkRepository.getAllBookmarksSorted().blockingGet().map { entry ->
            BookmarkSnapshot(
                url = entry.url,
                title = entry.title,
                folder = entry.folder.title,
            )
        }
        val scripts = userScriptManager.all().map { script ->
            UserScriptSnapshot(source = script.source, enabled = script.enabled)
        }
        val themePresetJson = UiThemePreset.encodeJson(UiThemePreset.fromPreferences(userPreferences))
        val snapshot = ProfileSnapshot(
            exportedAtEpochMs = System.currentTimeMillis(),
            bookmarks = bookmarks,
            spacesJson = tabSpacesStore.exportRawJson(),
            siteShieldsJson = siteShieldStore.exportRawJson(),
            customFilters = customFilterRepository.manualRules().map { it.line },
            userScripts = scripts,
            audioPreset = userPreferences.audioPreset.name,
            audioEffectsEnabled = userPreferences.audioEffectsEnabled,
            audioCustomEqEnabled = userPreferences.audioCustomEqEnabled,
            audioEqBands = listOf(
                userPreferences.audioEq60,
                userPreferences.audioEq250,
                userPreferences.audioEq1000,
                userPreferences.audioEq4000,
                userPreferences.audioEq12000,
            ),
            themePresetJson = themePresetJson,
        )
        return ProfileSnapshotCodec.encrypt(snapshot, passphrase)
    }

    fun inspectEncrypted(bytes: ByteArray, passphrase: CharArray): ProfileSnapshot =
        ProfileSnapshotCodec.decrypt(bytes, passphrase)

    fun restore(
        snapshot: ProfileSnapshot,
        sections: ProfileSnapshotSections,
        merge: Boolean,
    ) {
        if (sections.bookmarks) {
            if (!merge) {
                bookmarkRepository.deleteAllBookmarks().blockingAwait()
            }
            val entries = snapshot.bookmarks.mapIndexed { index, b ->
                Bookmark.Entry(
                    url = b.url,
                    title = b.title.ifBlank { b.url },
                    position = index,
                    folder = if (b.folder.isBlank()) Bookmark.Folder.Root else Bookmark.Folder.Entry(url = "", title = b.folder),
                )
            }
            if (entries.isNotEmpty()) {
                bookmarkRepository.addBookmarkList(entries).blockingAwait()
            }
        }
        if (sections.spaces) {
            tabSpacesStore.importRawJson(snapshot.spacesJson, merge = merge)
        }
        if (sections.siteShields) {
            siteShieldStore.importRawJson(snapshot.siteShieldsJson, merge = merge)
        }
        if (sections.customFilters) {
            if (merge) {
                customFilterRepository.addAll(snapshot.customFilters)
            } else {
                customFilterRepository.replaceManual(snapshot.customFilters)
            }
        }
        if (sections.userScripts) {
            if (!merge) {
                userScriptManager.all().forEach { userScriptManager.delete(it.id) }
            }
            val existingNames = userScriptManager.all().mapTo(mutableSetOf()) { it.metadata.name }
            snapshot.userScripts.forEach { script ->
                runCatching {
                    val installed = userScriptManager.install(script.source, enabled = script.enabled)
                    if (merge && installed.metadata.name in existingNames) {
                        userScriptManager.delete(installed.id)
                    } else {
                        existingNames += installed.metadata.name
                    }
                }
            }
        }
        if (sections.audio) {
            runCatching { AudioPreset.valueOf(snapshot.audioPreset) }.getOrNull()?.let {
                userPreferences.audioPreset = it
            }
            userPreferences.audioEffectsEnabled = snapshot.audioEffectsEnabled
            userPreferences.audioCustomEqEnabled = snapshot.audioCustomEqEnabled
            if (snapshot.audioEqBands.size >= 5) {
                userPreferences.audioEq60 = snapshot.audioEqBands[0]
                userPreferences.audioEq250 = snapshot.audioEqBands[1]
                userPreferences.audioEq1000 = snapshot.audioEqBands[2]
                userPreferences.audioEq4000 = snapshot.audioEqBands[3]
                userPreferences.audioEq12000 = snapshot.audioEqBands[4]
            }
        }
        if (sections.theme && snapshot.themePresetJson.isNotBlank()) {
            UiThemePreset.decodeJson(snapshot.themePresetJson)?.applyTo(userPreferences)
        }
    }
}
