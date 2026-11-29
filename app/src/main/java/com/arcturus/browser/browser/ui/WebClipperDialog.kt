package com.arcturus.browser.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.WebView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import com.arcturus.browser.R
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.reader.PageClip
import com.arcturus.browser.reader.PageNotesStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray

/**
 * Web Clipper dialog for saving highlighted quotes, research notes, and Markdown exports.
 */
object WebClipperDialog {

    private val COLORS = listOf(
        "#FFE082" to "Amber",
        "#A5D6A7" to "Mint",
        "#81D4FA" to "Sky",
        "#F48FB1" to "Rose",
    )

    fun show(
        context: Context,
        currentUrl: String,
        currentTitle: String,
        pageNotesStore: PageNotesStore,
        activeWebView: () -> WebView?,
        onOpenUrl: (String) -> Unit,
    ) {
        val pageClips = pageNotesStore.forUrl(currentUrl)
        val allClips = pageNotesStore.all()
        val displayClips = if (pageClips.isNotEmpty()) pageClips else allClips
        val labels = if (displayClips.isEmpty()) {
            arrayOf(context.getString(R.string.web_clipper_empty))
        } else {
            displayClips.map { clip ->
                val snippet = clip.quote.ifBlank { clip.note }.take(60)
                "${clip.pageTitle}: $snippet"
            }.toTypedArray()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.web_clipper_title)
            .setItems(labels) { _, which ->
                val clip = displayClips.getOrNull(which) ?: return@setItems
                showClipDetailDialog(context, clip, pageNotesStore, onOpenUrl)
            }
            .setPositiveButton(R.string.web_clipper_add) { _, _ ->
                val wv = activeWebView()
                if (wv != null) {
                    wv.evaluateJavascript("(function(){return window.getSelection?window.getSelection().toString():'';})();") { raw ->
                        val selected = runCatching { JSONArray("[$raw]").optString(0) }.getOrDefault("").trim()
                        promptAddClip(context, currentUrl, currentTitle, selected, pageNotesStore, activeWebView)
                    }
                } else {
                    promptAddClip(context, currentUrl, currentTitle, "", pageNotesStore, activeWebView)
                }
            }
            .setNeutralButton(R.string.web_clipper_copy_markdown) { _, _ ->
                val md = pageNotesStore.exportMarkdown(displayClips)
                if (md.isBlank()) {
                    Toast.makeText(context, R.string.web_clipper_empty, Toast.LENGTH_SHORT).show()
                } else {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Web Clipper Markdown", md))
                    Toast.makeText(context, R.string.web_clipper_copied, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private fun promptAddClip(
        context: Context,
        url: String,
        title: String,
        initialQuote: String,
        pageNotesStore: PageNotesStore,
        activeWebView: () -> WebView?,
    ) {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val quoteInput = EditText(context).apply {
            hint = context.getString(R.string.web_clipper_quote_hint)
            setText(initialQuote)
        }
        val noteInput = EditText(context).apply {
            hint = context.getString(R.string.web_clipper_note_hint)
        }
        val colorSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, COLORS.map { it.second })
        }
        container.addView(quoteInput)
        container.addView(noteInput)
        container.addView(colorSpinner)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.web_clipper_add)
            .setViewWithDialogMargins(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val quote = quoteInput.text.toString().trim()
                val note = noteInput.text.toString().trim()
                if (quote.isBlank() && note.isBlank()) return@setPositiveButton
                val color = COLORS[colorSpinner.selectedItemPosition].first
                val saved = pageNotesStore.add(url, title, quote, note, color)
                activeWebView()?.evaluateJavascript(PageNotesStore.buildHighlightJs(listOf(saved)), null)
                Toast.makeText(context, R.string.web_clipper_saved, Toast.LENGTH_SHORT).show()
            }
            .resizeAndShow()
    }

    private fun showClipDetailDialog(
        context: Context,
        clip: PageClip,
        pageNotesStore: PageNotesStore,
        onOpenUrl: (String) -> Unit,
    ) {
        val msg = buildString {
            if (clip.quote.isNotBlank()) appendLine("\"${clip.quote}\"")
            if (clip.note.isNotBlank()) appendLine(clip.note)
            append(clip.url)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(clip.pageTitle)
            .setMessage(msg)
            .setPositiveButton(R.string.action_ok) { _, _ -> onOpenUrl(clip.url) }
            .setNegativeButton(R.string.action_delete) { _, _ -> pageNotesStore.delete(clip.id) }
            .setNeutralButton(R.string.action_cancel, null)
            .resizeAndShow()
    }
}
