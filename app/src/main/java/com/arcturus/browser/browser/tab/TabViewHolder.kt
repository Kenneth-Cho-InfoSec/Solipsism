package com.arcturus.browser.browser.tab

import com.arcturus.browser.R
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * The view holder for a tab.
 *
 * @param onClick Invoked when the tab is clicked.
 * @param onLongClick Invoked when the tab is long pressed.
 * @param onCloseClick Invoked when the tab's close button is clicked.
 */
class TabViewHolder(
    val view: View,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
    private val onCloseClick: (Int) -> Unit,
) : RecyclerView.ViewHolder(view), View.OnClickListener, View.OnLongClickListener {

    val txtTitle: TextView = view.findViewById(R.id.textTab)
    val favicon: ImageView = view.findViewById(R.id.faviconTab)
    val exitButton: View = view.findViewById(R.id.deleteAction)
    val layout: View = view.findViewById(R.id.tab_item_background)
    val subtitle: TextView? = view.findViewById(R.id.tab_subtitle)
    val engineBadge: ImageView? = view.findViewById(R.id.tab_engine_badge)
    val previewImage: ImageView? = view.findViewById(R.id.preview_image)

    init {
        exitButton.setOnClickListener(this)
        layout.setOnClickListener(this)
        layout.setOnLongClickListener(this)
    }

    override fun onClick(v: View) {
        val position = bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return
        if (v === exitButton) {
            onCloseClick.invoke(position)
        } else if (v === layout) {
            onClick.invoke(position)
        }
    }

    override fun onLongClick(v: View): Boolean {
        val position = bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return false
        onLongClick.invoke(position)
        return true
    }
}
