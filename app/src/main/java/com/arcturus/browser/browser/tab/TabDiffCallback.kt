package com.arcturus.browser.browser.tab

import androidx.recyclerview.widget.DiffUtil

/** The one tab-list diff used by every tab adapter (drawer, desktop, bottom drawer). */
internal object TabDiffCallback : DiffUtil.ItemCallback<TabViewState>() {
    override fun areItemsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
        oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: TabViewState, newItem: TabViewState): Boolean =
        oldItem == newItem
}
