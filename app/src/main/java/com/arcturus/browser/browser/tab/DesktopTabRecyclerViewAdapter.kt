package com.arcturus.browser.browser.tab

import com.arcturus.browser.R
import com.arcturus.browser.extensions.desaturate
import com.arcturus.browser.extensions.inflater
import com.arcturus.browser.utils.ThemeUtils
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter

/**
 * The adapter that renders tabs in the desktop form.
 *
 * @param onClick Invoked when the tab is clicked.
 * @param onLongClick Invoked when the tab is long pressed.
 * @param onCloseClick Invoked when the tab's close button is clicked.
 */
class DesktopTabRecyclerViewAdapter(
    context: Context,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
    private val onCloseClick: (Int) -> Unit,
) : ListAdapter<TabViewState, TabViewHolder>(
    object : DiffUtil.ItemCallback<TabViewState>() {
        override fun areItemsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
            oldItem == newItem
    }
) {
    private val backgroundTabDrawable: Drawable =
        requireNotNull(AppCompatResources.getDrawable(context, R.drawable.tab_background))
    private val foregroundTabDrawable: Drawable =
        requireNotNull(AppCompatResources.getDrawable(context, R.drawable.tab_background_selected))

    override fun onCreateViewHolder(viewGroup: ViewGroup, i: Int): TabViewHolder {
        val view =
            viewGroup.context.inflater.inflate(R.layout.tab_list_item_horizontal, viewGroup, false)
        return TabViewHolder(
            view,
            onClick = onClick,
            onLongClick = onLongClick,
            onCloseClick = onCloseClick
        )
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        holder.exitButton.tag = position

        val tab = getItem(position)

        holder.txtTitle.text = tab.title
        updateViewHolderAppearance(holder, tab.isSelected)
        updateViewHolderFavicon(holder, tab.icon, tab.isSelected)
        updateViewHolderBackground(holder, tab.isSelected)
    }

    private fun updateViewHolderFavicon(
        viewHolder: TabViewHolder,
        favicon: Bitmap?,
        isForeground: Boolean
    ) {
        favicon?.let {
            if (isForeground) {
                viewHolder.favicon.setImageBitmap(it)
            } else {
                viewHolder.favicon.setImageBitmap(it.desaturate())
            }
        } ?: viewHolder.favicon.setImageResource(R.drawable.ic_webpage)
    }

    private fun updateViewHolderBackground(viewHolder: TabViewHolder, isForeground: Boolean) {
        viewHolder.layout.background = if (isForeground) {
            foregroundTabDrawable
        } else {
            backgroundTabDrawable
        }
    }

    private fun updateViewHolderAppearance(
        viewHolder: TabViewHolder,
        isForeground: Boolean
    ) {
        val textAppearance = if (isForeground) {
            R.style.TextAppearance_Arcturus_TabTitle_Selected
        } else {
            R.style.TextAppearance_Arcturus_TabTitle
        }
        TextViewCompat.setTextAppearance(viewHolder.txtTitle, textAppearance)
        viewHolder.txtTitle.setTextColor(
            ThemeUtils.getColor(viewHolder.itemView.context, R.attr.colorOnSurface)
        )
    }
}
