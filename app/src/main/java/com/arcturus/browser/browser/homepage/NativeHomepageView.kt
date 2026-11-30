package com.arcturus.browser.browser.homepage

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.GridLayoutManager
import coil3.load
import com.arcturus.browser.AppTheme
import com.arcturus.browser.R
import com.arcturus.browser.browser.BrowserActivity
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.di.MainScheduler
import com.arcturus.browser.browser.image.ImageLoader
import com.arcturus.browser.browser.ui.HomepageAlignment
import com.arcturus.browser.databinding.ViewNativeHomepageBinding
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.security.PrivacyStats
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.subscribeBy
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class NativeHomepageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private val binding = ViewNativeHomepageBinding.inflate(LayoutInflater.from(context), this, true)
    private val handler = Handler(Looper.getMainLooper())
    private var state: HomepageUiState? = null
    private var refreshAction: (() -> Unit)? = null
    private var disposeAction: (() -> Unit)? = null
    private val clockUpdate = object : Runnable {
        override fun run() {
            updateDateTime()
            handler.postDelayed(this, MILLIS_PER_MINUTE)
        }
    }

    fun render(
        state: HomepageUiState,
        adapter: HomepageShortcutAdapter,
        isLightTheme: Boolean,
    ) {
        this.state = state
        adapter.configureStyle(state.shortcutStyle, state.showShortcutLabels)
        binding.homepageShortcuts.apply {
            layoutManager = GridLayoutManager(context, state.bookmarkColumns)
            this.adapter = adapter
            isVisible = state.bookmarksVisible && state.bookmarks.isNotEmpty()
        }
        adapter.submitList(state.bookmarks)

        binding.homepageWallpaper.alpha = state.wallpaperOpacity
        binding.homepageWallpaper.focalX = state.wallpaperPositionX
        binding.homepageWallpaper.focalY = state.wallpaperPositionY
        when (val wallpaper = state.wallpaper) {
            HomepageUiState.Wallpaper.Black -> {
                binding.homepageWallpaper.load(null)
                binding.homepageWallpaper.setBackgroundColor(android.graphics.Color.BLACK)
            }
            is HomepageUiState.Wallpaper.Bundled -> {
                binding.homepageWallpaper.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                binding.homepageWallpaper.load("file:///android_asset/${wallpaper.assetName}")
            }
            is HomepageUiState.Wallpaper.Custom -> {
                binding.homepageWallpaper.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                binding.homepageWallpaper.load(File(wallpaper.path))
            }
        }
        binding.homepageOverlay.setBackgroundResource(
            if (isLightTheme) R.drawable.homepage_overlay_light else R.drawable.homepage_overlay_dark,
        )
        val primaryText = if (isLightTheme) Color.BLACK else Color.WHITE
        val secondaryText = if (isLightTheme) Color.rgb(72, 72, 72) else Color.rgb(220, 220, 220)
        binding.homepageDateTime.setTextColor(primaryText)
        binding.homepageTitle.setTextColor(primaryText)
        binding.homepageMotto.setTextColor(secondaryText)
        binding.homepageDateTime.isVisible = state.dateTimeVisible
        binding.homepageDateTime.alpha = state.dateTimeOpacity
        binding.homepageMotto.isVisible = state.mottoVisible
        binding.homepageMotto.text = state.motto
        binding.homepageMotto.alpha = state.mottoOpacity
        binding.homepageMotto.setTextSize(TypedValue.COMPLEX_UNIT_SP, state.mottoSizeSp)
        binding.homepagePrivacyStats.isVisible = state.privacyStats != null
        state.privacyStats?.let { renderPrivacyStats(it, secondaryText) }
            ?: binding.homepagePrivacyStats.removeAllViews()
        renderOfflineShelf(state, secondaryText)
        renderWatchpinsShelf(state, secondaryText)
        applyWidgetOrderAndAlignment(state)
        runCatching {
            Typeface.createFromAsset(context.assets, "fonts/google_sans_flex_500.ttf")
        }.getOrNull()?.let { typeface ->
            binding.homepageDateTime.typeface = typeface
            binding.homepageTitle.typeface = typeface
        }
        updateDateTime()
    }

    private fun renderPrivacyStats(stats: PrivacyStats, textColor: Int) {
        val row = binding.homepagePrivacyStats
        row.removeAllViews()
        val density = resources.displayMetrics.density
        val iconSize = (14 * density).toInt()
        val countGap = (3 * density).toInt()
        val groupGap = (10 * density).toInt()

        fun addIcon(resId: Int, labelRes: Int) {
            row.addView(ImageView(context).apply {
                setImageResource(resId)
                imageTintList = ColorStateList.valueOf(textColor)
                contentDescription = context.getString(labelRes)
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginStart = if (row.childCount == 0) 0 else groupGap
                }
            })
        }

        fun addCount(value: Long, labelRes: Int) {
            row.addView(TextView(context).apply {
                text = value.toString()
                setTextColor(textColor)
                textSize = 12f
                contentDescription = "${context.getString(labelRes)}: $value"
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = countGap
                }
            })
        }

        addIcon(R.drawable.ic_settings_shield, R.string.homepage_privacy_stat_shield)
        addIcon(R.drawable.ic_block, R.string.homepage_privacy_stat_trackers)
        addCount(stats.trackersBlocked, R.string.homepage_privacy_stat_trackers)
        addIcon(R.drawable.ic_homepage_params, R.string.homepage_privacy_stat_params)
        addCount(stats.paramsStripped, R.string.homepage_privacy_stat_params)
        addIcon(R.drawable.ic_homepage_threat, R.string.homepage_privacy_stat_threats)
        addCount(stats.threatsBlocked, R.string.homepage_privacy_stat_threats)
        addIcon(R.drawable.ic_search, R.string.homepage_privacy_stat_scans)
        addCount(stats.downloadsScanned, R.string.homepage_privacy_stat_scans)
    }

    private fun renderOfflineShelf(state: HomepageUiState, textColor: Int) {
        val shelf = binding.homepageOfflineShelf
        shelf.removeAllViews()
        if (!state.showOfflineShelf || state.offlineArticles.isEmpty()) {
            shelf.isVisible = false
            return
        }
        shelf.isVisible = true
        state.offlineArticles.forEach { article ->
            val itemView = android.widget.TextView(context).apply {
                text = context.getString(R.string.homepage_offline_item_format, article.title)
                setTextColor(textColor)
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 4, 0, 4)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    (context as? BrowserActivity)?.openOfflineArticle(article.id)
                }
            }
            shelf.addView(itemView)
        }
    }

    private fun renderWatchpinsShelf(state: HomepageUiState, textColor: Int) {
        val shelf = binding.homepageWatchpinsShelf
        shelf.removeAllViews()
        if (!state.showWatchpins || state.watchpins.isEmpty()) {
            shelf.isVisible = false
            return
        }
        shelf.isVisible = true
        state.watchpins.forEach { pin ->
            val delta = if (pin.lastDeltaSummary.isNotBlank()) " (${pin.lastDeltaSummary})" else ""
            val itemView = android.widget.TextView(context).apply {
                text = context.getString(
                    R.string.homepage_watchpin_item_format,
                    pin.title,
                    pin.lastText,
                    delta,
                )
                setTextColor(textColor)
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 4, 0, 4)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    (context as? BrowserActivity)?.openUrlFromHomepage(pin.url)
                }
            }
            shelf.addView(itemView)
        }
    }

    private fun applyWidgetOrderAndAlignment(state: HomepageUiState) {
        val identity = binding.homepageIdentity
        val widgetMap = mapOf(
            "datetime" to binding.homepageDateTime,
            "title" to binding.homepageTitle,
            "motto" to binding.homepageMotto,
            "privacy" to binding.homepagePrivacyStats,
            "offline" to binding.homepageOfflineShelf,
            "watchpins" to binding.homepageWatchpinsShelf,
        )
        identity.removeAllViews()
        val ordered = (state.widgetOrder + widgetMap.keys).distinct()
        ordered.forEach { key -> widgetMap[key]?.let(identity::addView) }

        identity.updateLayoutParams<ConstraintLayout.LayoutParams> {
            when (state.alignment) {
                HomepageAlignment.TOP -> {
                    topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    bottomToBottom = ConstraintLayout.LayoutParams.UNSET
                    verticalBias = 0f
                }
                HomepageAlignment.CENTER -> {
                    topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    verticalBias = 0.5f
                }
                else -> {
                    topToTop = ConstraintLayout.LayoutParams.UNSET
                    bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    verticalBias = 1f
                }
            }
        }
        binding.homepageShortcuts.updateLayoutParams<ConstraintLayout.LayoutParams> {
            if (state.alignment == HomepageAlignment.TOP) {
                topToBottom = R.id.homepage_identity
                topToTop = ConstraintLayout.LayoutParams.UNSET
                bottomToTop = ConstraintLayout.LayoutParams.UNSET
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            } else {
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                topToBottom = ConstraintLayout.LayoutParams.UNSET
                bottomToTop = R.id.homepage_identity
                bottomToBottom = ConstraintLayout.LayoutParams.UNSET
            }
        }
    }

    fun setRefreshAction(action: () -> Unit) {
        refreshAction = action
    }

    fun setDisposeAction(action: () -> Unit) {
        disposeAction = action
    }

    fun refresh() = refreshAction?.invoke()

    fun dispose() {
        handler.removeCallbacks(clockUpdate)
        refreshAction = null
        disposeAction?.invoke()
        disposeAction = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
        handler.removeCallbacks(clockUpdate)
        handler.post(clockUpdate)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(clockUpdate)
        super.onDetachedFromWindow()
    }

    private fun updateDateTime() {
        val value = state ?: return
        if (!value.dateTimeVisible) return
        val now = Date()
        binding.homepageDateTime.text = buildString {
            append(SimpleDateFormat(value.timePattern, Locale.getDefault()).format(now))
            append("  •  ")
            append(SimpleDateFormat(value.datePattern, Locale.getDefault()).format(now))
        }
    }

    class Factory @Inject constructor(
        private val stateFactory: HomepageStateFactory,
        private val imageLoader: ImageLoader,
        private val userPreferences: UserPreferences,
        @DiskScheduler private val diskScheduler: Scheduler,
        @MainScheduler private val mainScheduler: Scheduler,
    ) {
        fun create(context: Context, onOpen: (String) -> Unit): NativeHomepageView {
            val view = NativeHomepageView(context)
            val disposables = CompositeDisposable()
            val adapter = HomepageShortcutAdapter(imageLoader, onOpen)
            val refresh = {
                disposables.clear()
                stateFactory.create()
                    .subscribeOn(diskScheduler)
                    .observeOn(mainScheduler)
                    .subscribeBy(onSuccess = { state ->
                        view.render(
                            state,
                            adapter,
                            userPreferences.useTheme.effective(context) == AppTheme.LIGHT,
                        )
                    })
                    .also(disposables::add)
                Unit
            }
            view.setRefreshAction(refresh)
            view.setDisposeAction(disposables::dispose)
            return view
        }
    }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
