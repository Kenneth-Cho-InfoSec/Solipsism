/*
 * Copyright 2014 A.C.R. Development
 */
package com.arcturus.browser.settings.fragment

import com.arcturus.browser.R
import com.arcturus.browser.bookmark.LegacyBookmarkImporter
import com.arcturus.browser.bookmark.NetscapeBookmarkFormatImporter
import com.arcturus.browser.bookmark.DecoyBookmarkFactory
import com.arcturus.browser.browser.di.DatabaseScheduler
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.database.bookmark.BookmarkExporter
import com.arcturus.browser.database.bookmark.BookmarkRepository
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.bookmark.BookmarkSortOrder
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.extensions.fileInputStream
import com.arcturus.browser.extensions.fileName
import com.arcturus.browser.extensions.fileOutputStream
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.log.Logger
import com.arcturus.browser.utils.Utils
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.settings.preference.LongPressPreference
import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.kotlin.subscribeBy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import javax.inject.Inject

class BookmarkSettingsFragment : AbstractSettingsFragment() {

    @Inject internal lateinit var bookmarkRepository: BookmarkRepository
    @Inject internal lateinit var application: Application
    @Inject internal lateinit var netscapeBookmarkFormatImporter: NetscapeBookmarkFormatImporter
    @Inject internal lateinit var legacyBookmarkImporter: LegacyBookmarkImporter
    @Inject @DatabaseScheduler internal lateinit var databaseScheduler: Scheduler
    @Inject @MainScheduler internal lateinit var mainScheduler: Scheduler
    @Inject internal lateinit var logger: Logger
    @Inject internal lateinit var userPreferences: UserPreferences

    private var importSubscription: Disposable? = null
    private var exportDisposable: Disposable? = null
    private val importBookmarksLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importBookmarksFromUri(uri)
        } else {
            activity?.toast(R.string.action_message_canceled)
        }
    }
    private val exportBookmarksLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            exportBookmarksToUri(uri)
        } else {
            activity?.toast(R.string.action_message_canceled)
        }
    }

    override fun providePreferencesXmlResource() = R.xml.preference_bookmarks

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        injector.inject(this)

        clickablePreference(preference = SETTINGS_EXPORT, onClick = this::showBookmarkExportChooser)
        val importPreference = findPreference<LongPressPreference>(SETTINGS_IMPORT)!!
        importPreference.onPreferenceClickListener = androidx.preference.Preference.OnPreferenceClickListener {
            showFileChooser()
            true
        }
        importPreference.onLongPress = {
            showBookmarkDecoyModePrompt()
            true
        }
        clickablePreference(
            preference = SETTINGS_DELETE_BOOKMARKS,
            onClick = this::showDeleteBookmarksDialog
        )
        bindSortOrderPreference()
    }

    private fun bindSortOrderPreference() {
        val sortPreference = findPreference<androidx.preference.ListPreference>(SETTINGS_SORT_ORDER)
            ?: return
        sortPreference.value = userPreferences.bookmarkSortOrder.toPreferenceValue()
        sortPreference.summary = sortPreference.entry
        sortPreference.setOnPreferenceChangeListener { preference, newValue ->
            val order = (newValue as? String).toSortOrder()
            userPreferences.bookmarkSortOrder = order
            val listPref = preference as? androidx.preference.ListPreference
                ?: return@setOnPreferenceChangeListener true
            // Update summary to the newly selected entry; ListPreference updates value after this callback.
            val index = listPref.findIndexOfValue(newValue as? String)
            listPref.summary = if (index >= 0) {
                listPref.entries?.getOrNull(index)
            } else {
                listPref.entry
            }
            true
        }
    }

    private fun BookmarkSortOrder.toPreferenceValue(): String = when (this) {
        BookmarkSortOrder.MANUAL -> "manual"
        BookmarkSortOrder.TITLE_ASC -> "title_asc"
        BookmarkSortOrder.TITLE_DESC -> "title_desc"
        BookmarkSortOrder.URL_ASC -> "url_asc"
        BookmarkSortOrder.URL_DESC -> "url_desc"
    }

    private fun Any?.toSortOrder(): BookmarkSortOrder = when (this as? String) {
        "title_asc" -> BookmarkSortOrder.TITLE_ASC
        "title_desc" -> BookmarkSortOrder.TITLE_DESC
        "url_asc" -> BookmarkSortOrder.URL_ASC
        "url_desc" -> BookmarkSortOrder.URL_DESC
        else -> BookmarkSortOrder.MANUAL
    }

    @Deprecated("Deprecated in Java")
    override fun onDestroyView() {
        super.onDestroyView()

        exportDisposable?.dispose()
        importSubscription?.dispose()
    }

    @Deprecated("Deprecated in Java")
    override fun onDestroy() {
        super.onDestroy()

        exportDisposable?.dispose()
        importSubscription?.dispose()
    }

    private fun exportBookmarksToUri(uri: Uri) {
        bookmarkRepository.getAllBookmarksSorted()
            .subscribeOn(databaseScheduler)
            .subscribe { list ->
                if (!isAdded) {
                    return@subscribe
                }

                val fileName = activity?.fileName(uri).orEmpty()
                val outputStream =
                    activity?.fileOutputStream(uri)
                        ?: return@subscribe showBookmarkError(R.string.bookmark_export_failure)
                exportDisposable?.dispose()
                exportDisposable =
                    outputStream
                        .flatMapCompletable {
                            BookmarkExporter.exportBookmarksToOutputStream(list, it)
                        }
                        .subscribeOn(databaseScheduler)
                        .observeOn(mainScheduler)
                        .subscribeBy(
                            onComplete = {
                                activity?.apply {
                                    snackbar("${getString(R.string.bookmark_export_path)} $fileName")
                                }
                            },
                            onError = { throwable ->
                                logger.log(TAG, "onError: exporting bookmarks", throwable)
                                showBookmarkError(R.string.bookmark_export_failure)
                            }
                        )
            }.also { subscription ->
                importSubscription?.dispose()
                importSubscription = subscription
            }
    }

    private fun showBookmarkError(@StringRes messageRes: Int) {
        val activity = activity
        if (activity != null && !activity.isFinishing && isAdded) {
            Utils.createInformativeDialog(
                activity,
                R.string.title_error,
                messageRes
            )
        } else {
            application.toast(messageRes)
        }
    }

    private fun showDeleteBookmarksDialog() {
        BrowserDialog.showPositiveNegativeDialog(
            activity = requireActivity(),
            title = R.string.action_delete,
            message = R.string.action_delete_all_bookmarks,
            positiveButton = DialogItem(title = R.string.yes) {
                bookmarkRepository
                    .deleteAllBookmarks()
                    .subscribeOn(databaseScheduler)
                    .subscribe()
            },
            negativeButton = DialogItem(title = R.string.no) {},
            onCancel = {}
        )
    }

    private fun showBookmarkExportChooser() {
        exportBookmarksLauncher.launch(BOOKMARK_EXPORT_FILE)
    }

    private fun showFileChooser() {
        importBookmarksLauncher.launch(arrayOf(TEXT_MIME_TYPE))
    }

    private fun showBookmarkDecoyModePrompt() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.bookmark_decoy_mode_title)
            .setMessage(R.string.bookmark_decoy_mode_message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.bookmark_decoy_mode_start) { _, _ ->
                enableBookmarkDecoyMode()
            }
            .show()
    }

    private fun enableBookmarkDecoyMode() {
        importSubscription?.dispose()
        importSubscription = bookmarkRepository
            .replaceAllBookmarks(DecoyBookmarkFactory.create())
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onComplete = {
                    userPreferences.bookmarkDecoyModeEnabled = true
                    activity?.snackbar(R.string.bookmark_decoy_mode_enabled)
                },
                onError = {
                    logger.log(TAG, "Unable to enable bookmark decoy mode", it)
                    activity?.toast(R.string.bookmark_decoy_mode_failed)
                }
            )
    }

    private fun importBookmarksFromUri(uri: Uri) {
        val fileName = activity?.fileName(uri)

        val inputStream = activity?.fileInputStream(uri) ?: return

        importSubscription?.dispose()
        importSubscription = inputStream
            .map {
                if (fileName?.endsWith(EXTENSION_HTML) == true) {
                    netscapeBookmarkFormatImporter.importBookmarks(it)
                } else {
                    legacyBookmarkImporter.importBookmarks(it)
                }
            }
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onSuccess = { imported -> handleImportedBookmarks(imported) },
                onError = {
                    logger.log(TAG, "onError: importing bookmarks", it)
                    showBookmarkError(R.string.import_bookmark_error)
                }
            )
    }

    private fun handleImportedBookmarks(imported: List<Bookmark.Entry>) {
        if (imported.isEmpty()) {
            showBookmarkError(R.string.import_bookmark_error)
            return
        }
        when (userPreferences.bookmarkImportMode) {
            IMPORT_MODE_REPLACE -> confirmBookmarkReplacement(imported)
            IMPORT_MODE_ASK -> showImportChoice(imported)
            else -> applyImportedBookmarks(imported, replace = false)
        }
    }

    private fun showImportChoice(imported: List<Bookmark.Entry>) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.bookmark_import_behaviour)
            .setMessage(getString(R.string.bookmark_import_choice_message, imported.size))
            .setNegativeButton(R.string.bookmark_import_merge) { _, _ ->
                applyImportedBookmarks(imported, replace = false)
            }
            .setPositiveButton(R.string.bookmark_import_replace) { _, _ ->
                confirmBookmarkReplacement(imported)
            }
            .show()
    }

    private fun confirmBookmarkReplacement(imported: List<Bookmark.Entry>) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.bookmark_import_replace)
            .setMessage(R.string.bookmark_import_replace_warning)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.yes) { _, _ ->
                applyImportedBookmarks(imported, replace = true)
            }
            .show()
    }

    private fun applyImportedBookmarks(imported: List<Bookmark.Entry>, replace: Boolean) {
        importSubscription?.dispose()
        val operation = if (replace) {
            bookmarkRepository.replaceAllBookmarks(imported)
        } else {
            bookmarkRepository.addBookmarkList(imported)
        }
        importSubscription = operation
            .andThen(Single.just(imported.size))
            .subscribeOn(databaseScheduler)
            .observeOn(mainScheduler)
            .subscribeBy(
                onSuccess = { count ->
                    userPreferences.bookmarkDecoyModeEnabled = false
                    activity?.snackbar("$count ${getString(R.string.message_import)}")
                },
                onError = {
                    logger.log(TAG, "onError: saving imported bookmarks", it)
                    showBookmarkError(R.string.import_bookmark_error)
                }
            )
    }

    companion object {

        private const val TEXT_MIME_TYPE = "text/*"

        private const val TAG = "BookmarkSettingsFrag"

        private const val EXTENSION_HTML = "html"

        private const val BOOKMARK_EXPORT_FILE = "ExportedBookmarks.txt"
        private const val IMPORT_MODE_REPLACE = "replace"
        private const val IMPORT_MODE_ASK = "ask"

        private const val SETTINGS_EXPORT = "export_bookmark"
        private const val SETTINGS_IMPORT = "import_bookmark"
        private const val SETTINGS_DELETE_BOOKMARKS = "delete_bookmarks"
        private const val SETTINGS_SORT_ORDER = "bookmark_sort_order"

    }
}
