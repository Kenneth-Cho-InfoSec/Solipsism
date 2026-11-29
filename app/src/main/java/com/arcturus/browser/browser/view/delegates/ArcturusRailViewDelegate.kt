package com.arcturus.browser.browser.view.delegates

import com.arcturus.browser.browser.view.ViewDelegate
import com.arcturus.browser.databinding.BrowserActivityArcturusBinding
import com.arcturus.browser.icon.TabCountView
import com.arcturus.browser.search.SearchView
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar

class ArcturusRailViewDelegate(binding: BrowserActivityArcturusBinding) : ViewDelegate {
    override val root: CoordinatorLayout = binding.root
    override val toolbar: MaterialToolbar = binding.toolbar
    override val contentFrame: FrameLayout = binding.contentFrame
    override val uiLayout: FrameLayout = binding.uiLayout
    override val browserLayoutContainer: FrameLayout? = null
    override val toolbarLayout: ConstraintLayout = binding.toolbarLayout
    override val drawerLayout: DrawerLayout = binding.drawerLayout
    override val tabDrawer: LinearLayout = binding.tabDrawer
    override val bookmarkDrawer: LinearLayout = binding.bookmarkDrawer
    override val homeImageView: ImageView = binding.homeImageView
    override val tabCountView: TabCountView = binding.tabCountView
    override val drawerTabsList: RecyclerView = binding.drawerTabsList
    override val desktopTabsList: RecyclerView = binding.desktopTabsList
    override val bookmarkListView: RecyclerView = binding.bookmarkListView
    override val bookmarkSearch: EditText = binding.bookmarkSearch
    override val searchContainer: ConstraintLayout = binding.searchContainer
    override val search: SearchView = binding.search
    override val findBar: LinearLayout = binding.findBar
    override val findQuery: EditText = binding.findQuery
    override val findPrevious: ImageButton = binding.findPrevious
    override val findNext: ImageButton = binding.findNext
    override val findQuit: ImageButton = binding.findQuit
    override val homeButton: FrameLayout = binding.homeButton
    override val actionBack: ImageView = binding.actionBack
    override val actionForward: ImageView = binding.actionForward
    override val actionHome: ImageView = binding.actionHome
    override val newTabButton: ImageView = binding.newTabButton
    override val searchRefresh: ImageView = binding.searchRefresh
    override val searchQr: ImageView = binding.searchQr
    override val searchCopyUrl: ImageView = binding.searchCopyUrl
    override val tabLayoutToggleButton: ImageView = binding.tabLayoutToggleButton
    override val actionAddBookmark: ImageView = binding.actionAddBookmark
    override val actionPageTools: ImageView = binding.actionPageTools
    override val tabHeaderButton: ImageView = binding.tabHeaderButton
    override val bookmarkBackButton: ImageView = binding.bookmarkBackButton
    override val searchSslStatus: ImageView = binding.searchSslStatus
    override val progressView: ProgressBar = binding.progressView
    override val verticalUrlText: TextView = binding.verticalUrlText
    override val addressOverlay: View = binding.addressOverlay
    override val settingsButton: ImageView = binding.settingsButton
    override val addressRail: LinearLayout = binding.addressRail
    override val railNav: LinearLayout = binding.railNav
    override val tabSpaceChip: TextView = binding.tabSpaceChip
    val railTopActions: LinearLayout = binding.railTopActions
    val railBottomActions: LinearLayout = binding.railBottomActions
    val addressTopActions: LinearLayout = binding.addressTopActions
    val addressBottomActions: LinearLayout = binding.addressBottomActions
}
