package com.arcturus.browser.browser.search

import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView

/**
 * Listens for actions on the search bar.
 *
 * @param onConfirm Invoked when the user has confirmed what they are searching for.
 * @param inputMethodManager Used to manage keyboard visibility.
 */
class SearchListener(
    private val onConfirm: () -> Unit,
    private val inputMethodManager: InputMethodManager
) : View.OnKeyListener, TextView.OnEditorActionListener {

    override fun onKey(view: View, keyCode: Int, keyEvent: KeyEvent): Boolean {
        if (keyEvent.action != KeyEvent.ACTION_UP || keyCode != KeyEvent.KEYCODE_ENTER) {
            return false
        }
        return confirmSearch(view)
    }

    override fun onEditorAction(view: TextView, actionId: Int, event: KeyEvent?): Boolean {
        val isConfirmAction = when (actionId) {
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_SEARCH -> true
            else -> event?.action == KeyEvent.KEYCODE_ENTER
        }
        return if (isConfirmAction) confirmSearch(view) else false
    }

    private fun confirmSearch(view: View): Boolean {
        onConfirm()
        view.clearFocus()
        inputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)
        return true
    }
}
