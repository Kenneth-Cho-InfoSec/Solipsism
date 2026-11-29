package com.arcturus.browser.browser.ui

import android.content.ClipData
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.withStyledAttributes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.arcturus.browser.R
import com.arcturus.browser.ThemableBrowserActivity
import com.arcturus.browser.databinding.ActivityRailMenuStudioBinding
import com.arcturus.browser.utils.CustomFontManager

/** Native editor for the user-configurable Arcturus rail and overflow menu. */
class RailMenuStudioActivity : ThemableBrowserActivity() {
    private lateinit var binding: ActivityRailMenuStudioBinding
    private var stagedLayout = RailMenuLayout.default()
    private var previewPosition = ArcturusRailPosition.RIGHT
    private val positionButtons by lazy {
        listOf(
            binding.studioPositionLeft to ArcturusRailPosition.LEFT,
            binding.studioPositionRight to ArcturusRailPosition.RIGHT,
            binding.studioPositionTop to ArcturusRailPosition.TOP,
            binding.studioPositionBottom to ArcturusRailPosition.BOTTOM
        )
    }
    private val quickActionsToggleListener = CompoundButton.OnCheckedChangeListener { _, enabled ->
        if (stagedLayout.quickActionsEnabled != enabled) {
            stagedLayout = stagedLayout.copy(quickActionsEnabled = enabled)
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRailMenuStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)
        stagedLayout = savedInstanceState?.getString(STATE_LAYOUT)
            ?.let(RailMenuLayoutCodec::decode)
            ?: userPreferences.railMenuLayout
        previewPosition = savedInstanceState?.getString(STATE_POSITION)
            ?.let { runCatching { ArcturusRailPosition.valueOf(it) }.getOrNull() }
            ?: userPreferences.arcturusRailPosition

        binding.confirmButton.setOnClickListener {
            userPreferences.railMenuLayout = stagedLayout
            userPreferences.arcturusRailPosition = previewPosition
            if (previewPosition == ArcturusRailPosition.LEFT ||
                previewPosition == ArcturusRailPosition.RIGHT
            ) {
                userPreferences.arcturusRailOnLeft = previewPosition == ArcturusRailPosition.LEFT
            }
            setResult(RESULT_OK)
            finish()
        }
        binding.studioOverflowButton.setOnClickListener { binding.studioOverflowMenu.visibility = View.VISIBLE }
        binding.studioRail.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.BOTTOM, null) }
        }
        binding.studioRailActions.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.TOP, null) }
        }
        binding.studioUrlSurface.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.ADDRESS, null) }
        }
        binding.studioAddressTopActions.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.ADDRESS, null) }
        }
        binding.studioAddressBottomActions.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.ADDRESS, null) }
        }
        binding.studioRailBottomActions.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToZone(it, RailMenuZone.BOTTOM, null) }
        }
        binding.studioQuickActions.setOnDragListener { view, event ->
            handleDrop(view, event) { moveToQuick(it, null) }
        }
        positionButtons.forEach { (button, position) ->
            button.isCheckable = true
            button.setOnClickListener { previewPosition = position; render() }
        }
        binding.studioQuickActionsEnabled.setOnCheckedChangeListener(quickActionsToggleListener)
        // The complete menu surface is a target, including blank space below its last item.
        // This mirrors the Studio prototype: dragging a rail action back anywhere in the menu
        // removes it from the rail rather than requiring a tiny, populated target.
        binding.studioOverflowMenu.setOnDragListener { view, event ->
            handleDrop(view, event, ::moveToOverflow)
        }
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_LAYOUT, RailMenuLayoutCodec.encode(stagedLayout))
        outState.putString(STATE_POSITION, previewPosition.name)
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        stagedLayout = RailMenuLayoutCodec.normalise(stagedLayout)
        applyPreviewPosition()
        binding.studioRailActions.removeAllViews()
        binding.studioAddressTopActions.removeAllViews()
        binding.studioAddressBottomActions.removeAllViews()
        binding.studioRailBottomActions.removeAllViews()
        binding.studioQuickActions.removeAllViews()
        binding.studioOverflowActions.removeAllViews()
        val horizontal = horizontalZones()
        stagedLayout.topActions.forEach { action ->
            binding.studioRailActions.addView(createRailAction(action, RailMenuZone.TOP, horizontal))
        }
        stagedLayout.addressActions.forEachIndexed { index, action ->
            val container = if (index == 0) binding.studioAddressTopActions else binding.studioAddressBottomActions
            container.addView(createRailAction(action, RailMenuZone.ADDRESS, horizontal))
        }
        stagedLayout.bottomActions.forEach { action ->
            binding.studioRailBottomActions.addView(createRailAction(action, RailMenuZone.BOTTOM, horizontal))
        }
        stagedLayout.quickActions.forEach { action ->
            binding.studioQuickActions.addView(createQuickAction(action))
        }
        binding.studioQuickActions.isVisible = stagedLayout.quickActionsEnabled
        binding.studioQuickActionsEnabled.setOnCheckedChangeListener(null)
        binding.studioQuickActionsEnabled.isChecked = stagedLayout.quickActionsEnabled
        binding.studioQuickActionsEnabled.setOnCheckedChangeListener(quickActionsToggleListener)
        stagedLayout.visibleOverflowActions.forEach { action ->
            binding.studioOverflowActions.addView(createOverflowAction(action))
        }
        binding.studioOverflowMenu.visibility = View.VISIBLE
        CustomFontManager.applyToViewTree(binding.root, userPreferences.customFontPath)
    }

    /**
     * Mirrors the real rail placement in the mock preview. Zones keep their
     * leading/address/trailing semantics; only the mock orientation changes,
     * so arrangements transfer between sides without reinterpretation.
     */
    private fun applyPreviewPosition() {
        val horizontal = horizontalZones()
        positionButtons.forEach { (button, position) ->
            button.isChecked = previewPosition == position
        }

        binding.studioRail.layoutParams = (binding.studioRail.layoutParams as FrameLayout.LayoutParams).apply {
            if (horizontal) {
                width = FrameLayout.LayoutParams.MATCH_PARENT
                height = 72.dp
                gravity = if (previewPosition == ArcturusRailPosition.TOP) Gravity.TOP else Gravity.BOTTOM
            } else {
                width = 72.dp
                height = FrameLayout.LayoutParams.MATCH_PARENT
                gravity = if (previewPosition == ArcturusRailPosition.LEFT) Gravity.START else Gravity.END
            }
        }
        binding.studioRail.orientation =
            if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        binding.studioRailActions.orientation = binding.studioRail.orientation
        binding.studioAddressTopActions.orientation = binding.studioRail.orientation
        binding.studioAddressBottomActions.orientation = binding.studioRail.orientation
        binding.studioRailBottomActions.orientation = binding.studioRail.orientation

        binding.studioUrlSurface.layoutParams =
            (binding.studioUrlSurface.layoutParams as LinearLayout.LayoutParams).apply {
                if (horizontal) {
                    width = 0
                    height = LinearLayout.LayoutParams.MATCH_PARENT
                    weight = 1f
                    topMargin = 0
                    bottomMargin = 0
                    marginStart = 12.dp
                    marginEnd = 12.dp
                } else {
                    width = 52.dp
                    height = 0
                    weight = 1f
                    topMargin = 12.dp
                    bottomMargin = 22.dp
                    marginStart = 0
                    marginEnd = 0
                }
            }
        binding.studioUrlLabel.rotation = if (horizontal) 0f else 90f
        binding.studioUrlLabel.layoutParams =
            (binding.studioUrlLabel.layoutParams as ConstraintLayout.LayoutParams).apply {
                if (horizontal) {
                    width = 0
                    height = ConstraintLayout.LayoutParams.WRAP_CONTENT
                } else {
                    width = 170.dp
                    height = 0
                }
            }

        binding.studioOverflowMenu.layoutParams =
            (binding.studioOverflowMenu.layoutParams as FrameLayout.LayoutParams).apply {
                val rail = 86.dp
                val edge = 14.dp
                leftMargin = if (previewPosition == ArcturusRailPosition.LEFT) rail else edge
                rightMargin = if (previewPosition == ArcturusRailPosition.RIGHT) rail else edge
                topMargin = if (previewPosition == ArcturusRailPosition.TOP) rail else edge
                bottomMargin = if (previewPosition == ArcturusRailPosition.BOTTOM) rail else edge
            }
    }

    private fun horizontalZones(): Boolean =
        previewPosition == ArcturusRailPosition.TOP ||
            previewPosition == ArcturusRailPosition.BOTTOM

    private fun createRailAction(
        action: RailActionId,
        zone: RailMenuZone,
        horizontal: Boolean
    ): ImageButton = createActionButton(
        action = action,
        sizeDp = 42,
        backgroundRes = R.drawable.arcturus_blend_button_background,
        tintAttr = R.attr.iconColor,
        dropHighlight = binding.studioRail,
        isRail = true,
        configureMargins = {
            if (horizontal) marginEnd = 6.dp else bottomMargin = 6.dp
        },
        onDrop = { moveToZone(it, zone, action) }
    )

    private fun createQuickAction(action: RailActionId): ImageButton = createActionButton(
        action = action,
        sizeDp = 40,
        backgroundRes = R.drawable.browser_overflow_quick_button_background,
        tintAttr = R.attr.colorOnSurface,
        dropHighlight = binding.studioQuickActions,
        isRail = false,
        configureMargins = {
            marginStart = 2.dp
            marginEnd = 2.dp
        },
        onDrop = { moveToQuick(it, action) }
    )

    private fun createActionButton(
        action: RailActionId,
        sizeDp: Int,
        @DrawableRes backgroundRes: Int,
        @AttrRes tintAttr: Int,
        dropHighlight: View,
        isRail: Boolean,
        configureMargins: LinearLayout.LayoutParams.() -> Unit,
        onDrop: (RailActionId?) -> Boolean
    ): ImageButton {
        val actionDescriptor = descriptor(action)
        return ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizeDp.dp, sizeDp.dp).apply(configureMargins)
            background = AppCompatResources.getDrawable(context, backgroundRes)
            contentDescription = getString(actionDescriptor.label)
            setImageResource(actionDescriptor.icon)
            imageTintList = getColorStateListFromTheme(tintAttr)
            setPadding(8.dp, 8.dp, 8.dp, 8.dp)
            isFocusable = true
            setOnLongClickListener { beginDrag(this, action); true }
            setOnDragListener { _, event -> handleDrop(dropHighlight, event, onDrop) }
            addMoveAccessibilityActions(this, action, isRail = isRail, isQuick = !isRail)
        }
    }

    private fun createOverflowAction(action: RailActionId): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            46.dp
        ).apply { bottomMargin = 3.dp }
        background = AppCompatResources.getDrawable(context, R.drawable.browser_overflow_menu_item_background)
        isFocusable = true
        isClickable = true
        contentDescription = getString(descriptor(action).label)
        setPadding(6.dp, 4.dp, 8.dp, 4.dp)
        addView(ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(30.dp, 30.dp)
            background = null
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageResource(descriptor(action).icon)
            imageTintList = getColorStateListFromTheme(R.attr.colorOnSurfaceVariant)
        })
        addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 8.dp
            }
            setText(descriptor(action).label)
            setTextColor(themeColor(R.attr.colorOnSurface))
            textSize = 15f
            maxLines = 1
        })
        setOnLongClickListener { beginDrag(this, action); true }
        addMoveAccessibilityActions(this, action, isRail = false)
    }

    private fun beginDrag(source: View, action: RailActionId) {
        source.startDragAndDrop(
            ClipData.newPlainText("rail-action", action.name),
            View.DragShadowBuilder(source),
            action,
            0
        )
    }

    private fun handleDrop(
        highlightView: View,
        event: DragEvent,
        onDrop: (RailActionId?) -> Boolean
    ): Boolean = when (event.action) {
        DragEvent.ACTION_DRAG_STARTED -> event.localState is RailActionId
        DragEvent.ACTION_DRAG_ENTERED -> { highlightView.alpha = 0.82f; true }
        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> { highlightView.alpha = 1f; true }
        DragEvent.ACTION_DROP -> onDrop(event.localState as? RailActionId)
        else -> true
    }

    private fun moveToZone(action: RailActionId?, zone: RailMenuZone, before: RailActionId?): Boolean {
        action ?: return false
        val existingRailCount = stagedLayout.railActions.count { it != action && it != RailActionId.TABS }
        if (action !in stagedLayout.railActions && existingRailCount >= RailMenuLayout.MAX_MOVABLE_RAIL_ACTIONS) {
            announce(getString(R.string.rail_menu_studio_limit_reached))
            return false
        }
        val targetActions = insertBefore(stagedLayout.actionsIn(zone) - action, action, before)
        updateLayout(
            getString(R.string.rail_menu_studio_moved_to_rail, getString(descriptor(action).label))
        ) { it.without(action).withZone(zone, targetActions) }
        return true
    }

    private fun moveToOverflow(action: RailActionId?): Boolean {
        action ?: return false
        if (action == RailActionId.TABS) {
            announce(getString(R.string.rail_menu_studio_tabs_required))
            return false
        }
        if (action !in stagedLayout.railActions && action !in stagedLayout.quickActions) return false
        updateLayout(
            getString(R.string.rail_menu_studio_moved_to_menu, getString(descriptor(action).label))
        ) {
            it.without(action).copy(
                overflowActions = (it.overflowActions + action)
                    .distinct()
                    .sortedBy(RailActionId.entries::indexOf)
            )
        }
        return true
    }

    private fun moveToQuick(action: RailActionId?, before: RailActionId?): Boolean {
        action ?: return false
        if (action == RailActionId.TABS) {
            announce(getString(R.string.rail_menu_studio_tabs_required))
            return false
        }
        val existingQuickActions = stagedLayout.quickActions - action
        if (action !in stagedLayout.quickActions &&
            existingQuickActions.size >= RailMenuLayout.MAX_QUICK_ACTIONS
        ) {
            announce(getString(R.string.rail_menu_studio_quick_actions_limit_reached))
            return false
        }
        val quickActions = insertBefore(existingQuickActions, action, before)
        updateLayout(getString(R.string.rail_menu_studio_return_to_quick_actions)) {
            it.without(action).copy(quickActions = quickActions)
        }
        return true
    }

    private fun addMoveAccessibilityActions(
        view: View,
        action: RailActionId,
        isRail: Boolean,
        isQuick: Boolean = false
    ) {
        if (isRail && action != RailActionId.TABS) {
            ViewCompat.addAccessibilityAction(view, getString(R.string.rail_menu_studio_return_to_menu)) { _, _ ->
                moveToOverflow(action); true
            }
        }
        if (isRail) {
            ViewCompat.addAccessibilityAction(view, getString(R.string.rail_menu_studio_move_earlier)) { _, _ ->
                moveWithinRail(action, -1); true
            }
            ViewCompat.addAccessibilityAction(view, getString(R.string.rail_menu_studio_move_later)) { _, _ ->
                moveWithinRail(action, 1); true
            }
        }
        if (!isRail) {
            ViewCompat.addAccessibilityAction(view, getString(R.string.rail_menu_studio_add_to_rail)) { _, _ ->
                moveToZone(action, RailMenuZone.BOTTOM, null); true
            }
        }
        if (!isRail && !isQuick) {
            ViewCompat.addAccessibilityAction(view, getString(R.string.rail_menu_studio_return_to_quick_actions)) { _, _ ->
                moveToQuick(action, null); true
            }
        }
    }

    private fun moveWithinRail(action: RailActionId, direction: Int) {
        val zone = when {
            action in stagedLayout.topActions -> RailMenuZone.TOP
            action in stagedLayout.addressActions -> RailMenuZone.ADDRESS
            else -> RailMenuZone.BOTTOM
        }
        val currentActions = stagedLayout.actionsIn(zone)
        val currentIndex = currentActions.indexOf(action)
        val targetIndex = (currentIndex + direction).takeIf { it in currentActions.indices } ?: return
        val moved = currentActions.toMutableList().apply {
            removeAt(currentIndex)
            add(targetIndex, action)
        }
        updateLayout(
            getString(R.string.rail_menu_studio_moved_on_rail, getString(descriptor(action).label))
        ) { it.withZone(zone, moved) }
    }

    private fun updateLayout(
        announcement: String,
        transform: (RailMenuLayout) -> RailMenuLayout
    ) {
        stagedLayout = RailMenuLayoutCodec.normalise(transform(stagedLayout))
        render()
        announce(announcement)
    }

    private fun insertBefore(
        actions: List<RailActionId>,
        action: RailActionId,
        before: RailActionId?
    ): List<RailActionId> {
        val position = before?.let(actions::indexOf)?.takeIf { it >= 0 } ?: actions.size
        return actions.toMutableList().apply { add(position, action) }
    }

    private fun RailMenuLayout.actionsIn(zone: RailMenuZone): List<RailActionId> = when (zone) {
        RailMenuZone.TOP -> topActions
        RailMenuZone.ADDRESS -> addressActions
        RailMenuZone.BOTTOM -> bottomActions
    }

    private fun RailMenuLayout.withZone(
        zone: RailMenuZone,
        actions: List<RailActionId>
    ): RailMenuLayout = when (zone) {
        RailMenuZone.TOP -> copy(topActions = actions)
        RailMenuZone.ADDRESS -> copy(addressActions = actions)
        RailMenuZone.BOTTOM -> copy(bottomActions = actions)
    }

    private fun RailMenuLayout.without(action: RailActionId): RailMenuLayout = copy(
        topActions = topActions - action,
        addressActions = addressActions - action,
        bottomActions = bottomActions - action,
        quickActions = quickActions - action,
        overflowActions = overflowActions - action
    )

    private fun announce(message: String) {
        com.arcturus.browser.accessibility.AccessibilityAnnouncer.announce(binding.studioRoot, message)
    }

    private fun themeColor(@AttrRes attr: Int): Int {
        var color = 0
        withStyledAttributes(attrs = intArrayOf(attr)) { color = getColor(0, 0) }
        return color
    }

    private fun getColorStateListFromTheme(@AttrRes attr: Int): ColorStateList? {
        var colorStateList: ColorStateList? = null
        withStyledAttributes(attrs = intArrayOf(attr)) { colorStateList = getColorStateList(0) }
        return colorStateList
    }

    private fun descriptor(action: RailActionId): StudioActionDescriptor = when (action) {
        RailActionId.TABS -> StudioActionDescriptor(R.drawable.ic_action_tabs, R.string.tabs)
        RailActionId.REFRESH -> StudioActionDescriptor(R.drawable.ic_action_refresh, R.string.action_refresh)
        RailActionId.UTILITY -> StudioActionDescriptor(
            userPreferences.railUtilityAction.iconRes,
            userPreferences.railUtilityAction.labelRes
        )
        RailActionId.BACK -> StudioActionDescriptor(R.drawable.ic_action_back, R.string.action_back)
        RailActionId.FORWARD -> StudioActionDescriptor(R.drawable.ic_action_forward, R.string.action_forward)
        RailActionId.HOME -> StudioActionDescriptor(R.drawable.ic_action_home, R.string.action_homepage)
        RailActionId.ADD_BOOKMARK -> StudioActionDescriptor(R.drawable.ic_action_star, R.string.action_add_bookmark)
        RailActionId.NEW_TAB -> StudioActionDescriptor(R.drawable.ic_action_plus, R.string.action_new_tab)
        RailActionId.INCOGNITO -> StudioActionDescriptor(R.drawable.incognito_mode, R.string.action_incognito)
        RailActionId.FEELING_LUCKY -> StudioActionDescriptor(R.drawable.ic_action_invert, R.string.action_feeling_lucky)
        RailActionId.ADD_TO_HOME -> StudioActionDescriptor(R.drawable.ic_webpage, R.string.action_add_to_homescreen)
        RailActionId.HISTORY -> StudioActionDescriptor(R.drawable.ic_history, R.string.action_history)
        RailActionId.DOWNLOADS -> StudioActionDescriptor(R.drawable.ic_settings_download, R.string.action_downloads)
        RailActionId.BOOKMARKS -> StudioActionDescriptor(R.drawable.ic_bookmark, R.string.action_bookmarks)
        RailActionId.FIND -> StudioActionDescriptor(R.drawable.ic_search, R.string.action_find)
        RailActionId.READ_ALOUD -> StudioActionDescriptor(R.drawable.ic_settings_audio, R.string.action_read_aloud)
        RailActionId.COPY_LINK -> StudioActionDescriptor(R.drawable.ic_insert, R.string.action_copy)
        RailActionId.SCREENSHOT -> StudioActionDescriptor(R.drawable.ic_action_screenshot, R.string.action_screenshot)
        RailActionId.USER_AGENT -> StudioActionDescriptor(R.drawable.ic_action_desktop, R.string.display_as)
        RailActionId.BLOCK_ELEMENT -> StudioActionDescriptor(R.drawable.ic_settings_text, R.string.block_element)
        RailActionId.COOKIE_MANAGER -> StudioActionDescriptor(R.drawable.ic_settings_privacy, R.string.cookie_manager)
        RailActionId.CONSOLE -> StudioActionDescriptor(R.drawable.ic_action_console, R.string.action_console)
        RailActionId.SETTINGS -> StudioActionDescriptor(R.drawable.ic_action_settings, R.string.settings)
        RailActionId.OVERFLOW -> StudioActionDescriptor(R.drawable.ic_action_more_vertical, R.string.action_more)
    }

    private data class StudioActionDescriptor(@DrawableRes val icon: Int, @StringRes val label: Int)

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private companion object {
        const val STATE_LAYOUT = "rail_menu_studio_layout"
        const val STATE_POSITION = "rail_menu_studio_position"
    }
}
