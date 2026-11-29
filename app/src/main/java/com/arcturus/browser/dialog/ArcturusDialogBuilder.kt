package com.arcturus.browser.dialog

import com.arcturus.browser.DefaultBrowserActivity
import com.arcturus.browser.R
import com.arcturus.browser.browser.BrowserContract
import com.arcturus.browser.databinding.DialogEditBookmarkBinding
import com.arcturus.browser.extensions.resizeAndShow
import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.widget.ArrayAdapter
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.Reusable
import javax.inject.Inject

/**
 * A builder of various dialogs.
 */
@Reusable
class ArcturusDialogBuilder @Inject constructor() {

    /**
     * Show the appropriated dialog for the long pressed link. It means that we try to understand
     * if the link is relative to a bookmark or is just a folder.
     *
     * @param activity used to show the dialog
     */
    fun showLongPressedDialogForBookmarkUrl(
        activity: Activity,
        onClick: (BrowserContract.BookmarkOptionEvent) -> Unit
    ) = BrowserDialog.show(
        activity, R.string.action_bookmarks,
        DialogItem(title = R.string.dialog_open_new_tab) {
            onClick(BrowserContract.BookmarkOptionEvent.NEW_TAB)
        },
        DialogItem(title = R.string.dialog_open_background_tab) {
            onClick(BrowserContract.BookmarkOptionEvent.BACKGROUND_TAB)
        },
        DialogItem(
            title = R.string.dialog_open_incognito_tab,
            isConditionMet = activity is DefaultBrowserActivity
        ) {
            onClick(BrowserContract.BookmarkOptionEvent.INCOGNITO_TAB)
        },
        DialogItem(title = R.string.action_share) {
            onClick(BrowserContract.BookmarkOptionEvent.SHARE)
        },
        DialogItem(title = R.string.dialog_copy_link) {
            onClick(BrowserContract.BookmarkOptionEvent.COPY_LINK)
        },
        DialogItem(title = R.string.dialog_remove_bookmark) {
            onClick(BrowserContract.BookmarkOptionEvent.REMOVE)
        },
        DialogItem(title = R.string.dialog_edit_bookmark) {
            onClick(BrowserContract.BookmarkOptionEvent.EDIT)
        })

    /**
     * Show the appropriated dialog for the long pressed link.
     *
     * @param activity used to show the dialog
     */
    fun showLongPressedDialogForDownloadUrl(
        activity: Activity,
        onClick: (BrowserContract.DownloadOptionEvent) -> Unit
    ) = BrowserDialog.show(
        activity, R.string.action_downloads,
        DialogItem(title = R.string.dialog_delete_download) {
            onClick(BrowserContract.DownloadOptionEvent.DELETE)
        },
        DialogItem(title = R.string.dialog_delete_all_downloads) {
            onClick(BrowserContract.DownloadOptionEvent.DELETE_ALL)
        }
    )

    /**
     * Show the add bookmark dialog. Shows a dialog with the title and URL pre-populated.
     *
     * @param initialIcon the icon preview to show (site favicon or default letter).
     * @param showReset whether the reset-to-site-icon button is shown.
     * @param onPickIcon launches the system image picker; the chosen bitmap is
     * delivered to the provided setter so the preview updates in place.
     */
    fun showAddBookmarkDialog(
        activity: Activity,
        currentTitle: String,
        currentUrl: String,
        folders: List<String>,
        initialIcon: Bitmap,
        showReset: Boolean,
        onPickIcon: ((Bitmap?) -> Unit) -> Unit,
        onSave: (title: String, url: String, folder: String, icon: Bitmap?, clearIcon: Boolean) -> Unit
    ) = showBookmarkDialog(
        activity = activity,
        titleRes = R.string.action_add_bookmark,
        currentTitle = currentTitle,
        currentUrl = currentUrl,
        currentFolder = "",
        folders = folders,
        initialIcon = initialIcon,
        showReset = showReset,
        includeCancelButton = true,
        onPickIcon = onPickIcon,
        onSave = onSave
    )

    fun showEditBookmarkDialog(
        activity: Activity,
        currentTitle: String,
        currentUrl: String,
        currentFolder: String,
        folders: List<String>,
        initialIcon: Bitmap,
        showReset: Boolean,
        onPickIcon: ((Bitmap?) -> Unit) -> Unit,
        onSave: (title: String, url: String, folder: String, icon: Bitmap?, clearIcon: Boolean) -> Unit
    ) = showBookmarkDialog(
        activity = activity,
        titleRes = R.string.dialog_edit_bookmark,
        currentTitle = currentTitle,
        currentUrl = currentUrl,
        currentFolder = currentFolder,
        folders = folders,
        initialIcon = initialIcon,
        showReset = showReset,
        includeCancelButton = false,
        onPickIcon = onPickIcon,
        onSave = onSave
    )

    private fun showBookmarkDialog(
        activity: Activity,
        @StringRes titleRes: Int,
        currentTitle: String,
        currentUrl: String,
        currentFolder: String,
        folders: List<String>,
        initialIcon: Bitmap,
        showReset: Boolean,
        includeCancelButton: Boolean,
        onPickIcon: ((Bitmap?) -> Unit) -> Unit,
        onSave: (title: String, url: String, folder: String, icon: Bitmap?, clearIcon: Boolean) -> Unit
    ) {
        val editBookmarkDialog = MaterialAlertDialogBuilder(activity)
        editBookmarkDialog.setTitle(titleRes)
        val dialogLayout = View.inflate(activity, R.layout.dialog_edit_bookmark, null)
        val binding = DialogEditBookmarkBinding.bind(dialogLayout)
        binding.bookmarkTitle.setText(currentTitle)
        binding.bookmarkUrl.setText(currentUrl)
        binding.bookmarkFolder.setText(currentFolder)

        var pickedIcon: Bitmap? = null
        var resetIcon = false
        binding.bookmarkIconPreview.setImageBitmap(initialIcon)
        binding.bookmarkIconReset.isVisible = showReset
        binding.bookmarkIconChange.setOnClickListener {
            onPickIcon { bitmap ->
                if (bitmap != null) {
                    pickedIcon = bitmap
                    resetIcon = false
                    binding.bookmarkIconPreview.alpha = 1f
                    binding.bookmarkIconPreview.setImageBitmap(bitmap)
                }
            }
        }
        binding.bookmarkIconReset.setOnClickListener {
            pickedIcon = null
            resetIcon = true
            binding.bookmarkIconPreview.alpha = 0.4f
        }

        val suggestionsAdapter = ArrayAdapter(
            activity,
            android.R.layout.simple_dropdown_item_1line, folders
        )
        binding.bookmarkFolder.setAdapter(suggestionsAdapter)
        editBookmarkDialog.setView(dialogLayout)
        editBookmarkDialog.setPositiveButton(R.string.action_ok) { _, _ ->
            onSave(
                binding.bookmarkTitle.text.toString(),
                binding.bookmarkUrl.text.toString(),
                binding.bookmarkFolder.text.toString(),
                pickedIcon,
                resetIcon
            )
        }
        if (includeCancelButton) {
            editBookmarkDialog.setNegativeButton(R.string.action_cancel) { _, _ -> }
        }
        editBookmarkDialog.resizeAndShow()
    }

    fun showBookmarkFolderLongPressedDialog(
        activity: Activity,
        onClick: (BrowserContract.FolderOptionEvent) -> Unit
    ) = BrowserDialog.show(
        activity, R.string.action_folder,
        DialogItem(title = R.string.dialog_rename_folder) {
            onClick(BrowserContract.FolderOptionEvent.RENAME)
        },
        DialogItem(title = R.string.dialog_remove_folder) {
            onClick(BrowserContract.FolderOptionEvent.REMOVE)
        })

    fun showRenameFolderDialog(
        activity: Activity,
        oldTitle: String,
        onSave: (oldTitle: String, newTitle: String) -> Unit
    ) = BrowserDialog.showEditText(
        activity,
        R.string.title_rename_folder,
        R.string.hint_title,
        oldTitle,
        R.string.action_ok
    ) { text ->
        if (text.isNotBlank()) {
            onSave(oldTitle, text)
        }
    }

    fun showLongPressedHistoryLinkDialog(
        activity: Activity,
        onClick: (BrowserContract.HistoryOptionEvent) -> Unit
    ) = BrowserDialog.show(
        activity, R.string.action_history,
        DialogItem(title = R.string.dialog_open_new_tab) {
            onClick(BrowserContract.HistoryOptionEvent.NEW_TAB)
        },
        DialogItem(title = R.string.dialog_open_background_tab) {
            onClick(BrowserContract.HistoryOptionEvent.BACKGROUND_TAB)
        },
        DialogItem(
            title = R.string.dialog_open_incognito_tab,
            isConditionMet = activity is DefaultBrowserActivity
        ) {
            onClick(BrowserContract.HistoryOptionEvent.INCOGNITO_TAB)
        },
        DialogItem(title = R.string.action_share) {
            onClick(BrowserContract.HistoryOptionEvent.SHARE)
        },
        DialogItem(title = R.string.dialog_copy_link) {
            onClick(BrowserContract.HistoryOptionEvent.COPY_LINK)
        },
        DialogItem(title = R.string.dialog_remove_from_history) {
            onClick(BrowserContract.HistoryOptionEvent.REMOVE)
        })
}
