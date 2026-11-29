package com.arcturus.browser.browser.ui

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.arcturus.browser.R
import com.arcturus.browser.browser.search.CommandPaletteEngine
import com.arcturus.browser.browser.search.PaletteItem
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.utils.ThemeUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Interactive fuzzy-search Command Palette dialog (`>` in URL bar or Ctrl+K).
 */
object CommandPaletteDialog {

    fun show(
        context: Context,
        initialQuery: String,
        itemsProvider: () -> List<PaletteItem>,
        onSelect: (PaletteItem) -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val input = EditText(context).apply {
            hint = context.getString(R.string.command_palette_hint)
            setSingleLine(true)
            setText(initialQuery)
            setSelection(text.length)
        }
        var dialogRef: android.app.Dialog? = null
        val adapter = PaletteAdapter { item ->
            dialogRef?.dismiss()
            onSelect(item)
        }
        val list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (340 * density).toInt(),
            ).apply {
                topMargin = (8 * density).toInt()
            }
        }
        container.addView(input)
        container.addView(list)

        fun refresh(query: String) {
            adapter.submitList(CommandPaletteEngine.filterAndRank(query, itemsProvider()))
        }
        refresh(initialQuery)
        input.doAfterTextChanged { refresh(it?.toString().orEmpty()) }

        dialogRef = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.command_palette_title)
            .setViewWithDialogMargins(container)
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private class PaletteAdapter(
        private val onClick: (PaletteItem) -> Unit,
    ) : ListAdapter<PaletteItem, PaletteAdapter.VH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val d = ctx.resources.displayMetrics.density
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt())
                val outValue = TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                setBackgroundResource(outValue.resourceId)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            val badge = TextView(ctx).apply {
                textSize = 11f
                setPadding((6 * d).toInt(), (2 * d).toInt(), (6 * d).toInt(), (2 * d).toInt())
                setBackgroundResource(R.drawable.icon_button_background)
                setTextColor(ThemeUtils.getColor(ctx, R.attr.colorOnSurfaceVariant))
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (10 * d).toInt()
                }
            }
            val title = TextView(ctx).apply {
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ThemeUtils.getColor(ctx, R.attr.colorOnSurface))
            }
            val subtitle = TextView(ctx).apply {
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ThemeUtils.getColor(ctx, R.attr.colorOnSurfaceVariant))
            }
            textCol.addView(title)
            textCol.addView(subtitle)
            row.addView(badge)
            row.addView(textCol)
            return VH(row, badge, title, subtitle).apply {
                row.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) onClick(getItem(pos))
                }
            }
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = getItem(position)
            holder.badge.text = item.category.tag
            holder.title.text = item.title
            holder.subtitle.text = item.subtitle
            holder.subtitle.visibility = if (item.subtitle.isBlank()) ViewGroup.GONE else ViewGroup.VISIBLE
        }

        class VH(
            root: LinearLayout,
            val badge: TextView,
            val title: TextView,
            val subtitle: TextView,
        ) : RecyclerView.ViewHolder(root)

        private companion object {
            val DIFF = object : DiffUtil.ItemCallback<PaletteItem>() {
                override fun areItemsTheSame(oldItem: PaletteItem, newItem: PaletteItem): Boolean =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: PaletteItem, newItem: PaletteItem): Boolean =
                    oldItem == newItem
            }
        }
    }
}
