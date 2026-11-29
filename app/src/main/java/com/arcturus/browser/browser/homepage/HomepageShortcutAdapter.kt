package com.arcturus.browser.browser.homepage

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.arcturus.browser.R
import com.arcturus.browser.browser.image.ImageLoader
import com.arcturus.browser.browser.ui.HomepageShortcutStyle
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.databinding.ItemHomepageShortcutBinding

class HomepageShortcutAdapter(
    private val imageLoader: ImageLoader,
    private val onOpen: (String) -> Unit,
) : ListAdapter<Bookmark.Entry, HomepageShortcutAdapter.Holder>(DIFF) {
    private var shortcutStyle: Int = HomepageShortcutStyle.CARD
    private var showLabels: Boolean = true

    fun configureStyle(shortcutStyle: Int, showLabels: Boolean) {
        if (this.shortcutStyle != shortcutStyle || this.showLabels != showLabels) {
            this.shortcutStyle = shortcutStyle
            this.showLabels = showLabels
            if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(
        ItemHomepageShortcutBinding.inflate(LayoutInflater.from(parent.context), parent, false),
    )

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    inner class Holder(
        private val binding: ItemHomepageShortcutBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(bookmark: Bookmark.Entry) {
            val density = binding.root.resources.displayMetrics.density
            val card = binding.root
            when (shortcutStyle) {
                HomepageShortcutStyle.CIRCLE -> {
                    card.radius = 42f * density
                    card.strokeWidth = (1 * density).toInt()
                }
                HomepageShortcutStyle.SQUIRCLE -> {
                    card.radius = 12f * density
                    card.strokeWidth = (1 * density).toInt()
                }
                HomepageShortcutStyle.MINIMAL_TEXT -> {
                    card.radius = 8f * density
                    card.strokeWidth = 0
                    card.setCardBackgroundColor(Color.TRANSPARENT)
                }
                else -> {
                    card.radius = 22f * density
                    card.strokeWidth = (1 * density).toInt()
                }
            }
            binding.shortcutTitle.isVisible = showLabels
            val title = bookmark.title.ifBlank { bookmark.url }
            binding.shortcutTitle.text = title
            binding.shortcutInitial.text = title.trim().firstOrNull()?.uppercase().orEmpty()
            binding.root.contentDescription = binding.root.context.getString(
                R.string.homepage_open_bookmark,
                title,
            )
            binding.root.setOnClickListener { onOpen(bookmark.url) }
            imageLoader.loadImage(binding.shortcutIcon, bookmark)
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<Bookmark.Entry>() {
            override fun areItemsTheSame(oldItem: Bookmark.Entry, newItem: Bookmark.Entry): Boolean =
                oldItem.url == newItem.url

            override fun areContentsTheSame(oldItem: Bookmark.Entry, newItem: Bookmark.Entry): Boolean =
                oldItem == newItem
        }
    }
}
