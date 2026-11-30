package com.arcturus.browser.browser.tab

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import coil3.load
import com.arcturus.browser.R
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.tab.view.BackgroundDrawable
import com.arcturus.browser.browser.ui.TabDrawerLayoutMode
import com.arcturus.browser.browser.ui.UiDensity
import com.arcturus.browser.extensions.desaturate
import com.arcturus.browser.extensions.inflater
import com.arcturus.browser.utils.ThemeUtils
import java.io.File
import java.net.URI

/**
 * The adapter that renders tabs in compact list, preview grid, or rich card mode inside the drawer.
 */
class DrawerTabRecyclerViewAdapter(
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
    private val onCloseClick: (Int) -> Unit,
) : ListAdapter<TabViewState, TabViewHolder>(
    object : DiffUtil.ItemCallback<TabViewState>() {
        override fun areItemsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
            oldItem == newItem
    },
) {
    var layoutMode: TabDrawerLayoutMode = TabDrawerLayoutMode.COMPACT_LIST
    var density: UiDensity = UiDensity.STANDARD
    var showEngineBadges: Boolean = true
    var trailsEnabled: Boolean = true

    override fun getItemViewType(position: Int): Int = layoutMode.ordinal

    override fun onCreateViewHolder(viewGroup: ViewGroup, viewType: Int): TabViewHolder {
        val layoutRes = when (TabDrawerLayoutMode.fromOrdinal(viewType)) {
            TabDrawerLayoutMode.COMPACT_LIST -> R.layout.tab_list_item
            TabDrawerLayoutMode.PREVIEW_GRID -> R.layout.tab_grid_item
            TabDrawerLayoutMode.RICH_CARDS -> R.layout.tab_rich_card_item
        }
        val view = viewGroup.context.inflater.inflate(layoutRes, viewGroup, false)
        view.background = BackgroundDrawable(view.context)
        return TabViewHolder(
            view,
            onClick = onClick,
            onLongClick = onLongClick,
            onCloseClick = onCloseClick,
        )
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        val tab = getItem(position)
        val prefix = buildString {
            if (trailsEnabled && layoutMode != TabDrawerLayoutMode.PREVIEW_GRID && tab.trailChildCount > 0) {
                append(if (tab.isTrailCollapsed) "▸ +${tab.trailChildCount} " else "▾ ")
            }
            if (tab.isHibernated) append("💤 ")
            if (tab.isMuted) append("🔇 ")
        }
        holder.txtTitle.text = "$prefix${tab.title}"
        if (trailsEnabled && layoutMode != TabDrawerLayoutMode.PREVIEW_GRID) {
            val indentPx = (tab.trailDepth.coerceIn(0, 3) * 14 * holder.itemView.resources.displayMetrics.density).toInt()
            holder.layout.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart = indentPx
            }
        } else {
            holder.layout.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart = 0
            }
        }
        holder.itemView.alpha = if (tab.isHibernated) 0.78f else 1f
        if (layoutMode == TabDrawerLayoutMode.COMPACT_LIST) {
            val rowPx = (density.tabRowHeightDp * holder.itemView.resources.displayMetrics.density).toInt()
            holder.layout.updateLayoutParams<ViewGroup.LayoutParams> { height = rowPx }
        }
        holder.subtitle?.apply {
            val domain = runCatching { URI(tab.url).host }.getOrNull()
                ?.takeIf(String::isNotBlank)
                ?: tab.url
            text = domain
        }
        holder.engineBadge?.apply {
            isVisible = showEngineBadges
            val isAntares = tab.engine == BrowserCore.ANTARES
            setImageResource(
                if (isAntares) R.drawable.ic_antares_core_badge else R.drawable.ic_android_logo
            )
            contentDescription = context.getString(
                if (isAntares) R.string.browser_core_antares else R.string.browser_core_webview
            )
        }
        holder.previewImage?.let { previewView ->
            val path = tab.preview.first
            if (path.isNullOrBlank()) {
                previewView.load(null)
            } else {
                previewView.load(File(path))
            }
        }
        updateViewHolderAppearance(holder, tab.isSelected)
        updateViewHolderFavicon(holder, tab.icon, tab.isSelected)
        updateViewHolderBackground(holder, tab.isSelected)
    }

    private fun updateViewHolderFavicon(
        viewHolder: TabViewHolder,
        favicon: Bitmap?,
        isForeground: Boolean,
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
        val verticalBackground = viewHolder.layout.background as BackgroundDrawable
        verticalBackground.isCrossFadeEnabled = false
        if (isForeground) {
            verticalBackground.startTransition(200)
        } else {
            verticalBackground.reverseTransition(200)
        }
    }

    private fun updateViewHolderAppearance(
        viewHolder: TabViewHolder,
        isForeground: Boolean,
    ) {
        val textAppearance = if (isForeground) {
            R.style.TextAppearance_Arcturus_TabTitle_Selected
        } else {
            R.style.TextAppearance_Arcturus_TabTitle
        }
        TextViewCompat.setTextAppearance(viewHolder.txtTitle, textAppearance)
        viewHolder.txtTitle.setTextColor(
            ThemeUtils.getColor(viewHolder.itemView.context, R.attr.colorOnSurface),
        )
    }
}
