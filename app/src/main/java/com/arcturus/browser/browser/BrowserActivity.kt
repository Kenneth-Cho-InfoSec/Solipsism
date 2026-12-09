package com.arcturus.browser.browser

import com.arcturus.browser.R
import com.arcturus.browser.ThemableBrowserActivity
import com.arcturus.browser.browser.bookmark.BookmarkRecyclerViewAdapter
import com.arcturus.browser.browser.color.ColorAnimator
import com.arcturus.browser.browser.di.MainHandler
import com.arcturus.browser.browser.di.injector
import com.arcturus.browser.browser.image.ImageLoader
import com.arcturus.browser.browser.keys.KeyEventAdapter
import com.arcturus.browser.browser.menu.MenuItemAdapter
import com.arcturus.browser.browser.console.ConsoleBottomSheet
import com.arcturus.browser.browser.console.ConsolePlusBottomSheet
import com.arcturus.browser.browser.console.ConsoleStore
import com.arcturus.browser.browser.data.CookieManagerSheet
import com.arcturus.browser.browser.menu.MenuSelection
import com.arcturus.browser.browser.search.IntentExtractor
import com.arcturus.browser.browser.search.SearchListener
import com.arcturus.browser.browser.search.StyleRemovingTextWatcher
import com.arcturus.browser.browser.tab.BottomDrawerTabRecyclerViewAdapter
import com.arcturus.browser.browser.tab.DesktopTabRecyclerViewAdapter
import com.arcturus.browser.browser.tab.DrawerTabRecyclerViewAdapter
import com.arcturus.browser.browser.tab.TabPager
import com.arcturus.browser.browser.tab.TabViewHolder
import com.arcturus.browser.browser.tab.TabViewState
import com.arcturus.browser.browser.theme.ThemeProvider
import com.arcturus.browser.browser.ui.BookmarkConfiguration
import com.arcturus.browser.browser.ui.TabConfiguration
import com.arcturus.browser.browser.ui.ArcturusRailPosition
import com.arcturus.browser.browser.ui.RailUtilityAction
import com.arcturus.browser.browser.ui.RailActionId
import com.arcturus.browser.browser.ui.UiConfiguration
import com.arcturus.browser.browser.view.ViewDelegate
import com.arcturus.browser.browser.download.DownloadPermissionsHelper
import com.arcturus.browser.browser.data.CookieManagerRepository
import com.arcturus.browser.browser.view.delegates.ArcturusRailViewDelegate
import com.arcturus.browser.browser.view.targetUrl.LongPress
import com.arcturus.browser.system.SystemBarsController
import com.arcturus.browser.browser.history.DecoyTimeframe
import com.arcturus.browser.constant.FALLBACK_URL
import com.arcturus.browser.constant.HTTP
import com.arcturus.browser.constant.KO_FI_URL
import com.arcturus.browser.database.Bookmark
import com.arcturus.browser.database.HistoryEntry
import com.arcturus.browser.database.SearchSuggestion
import com.arcturus.browser.database.WebPage
import com.arcturus.browser.database.downloads.DownloadEntry
import com.arcturus.browser.databinding.BrowserActivityArcturusBinding
import com.arcturus.browser.databinding.BrowserBottomTabsBinding
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.dialog.ArcturusDialogBuilder
import com.arcturus.browser.extensions.color
import com.arcturus.browser.extensions.drawable
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.extensions.tint
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.favicon.FaviconModel
import com.arcturus.browser.qr.QrScannerActivity
import com.arcturus.browser.vault.VaultActivity
import com.arcturus.browser.screenshot.ScreenshotStudioActivity
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.browser.engine.BrowserCoreChooserActivity
import com.arcturus.browser.browser.engine.BrowserCoreSwitchRequest
import com.arcturus.browser.browser.engine.OnboardingStarterTabs
import com.arcturus.browser.browser.engine.AntaresMediaPlayerView
import com.arcturus.browser.search.SuggestionsAdapter
import com.arcturus.browser.search.SearchSuggestionsRecyclerAdapter
import com.arcturus.browser.ssl.SslCertificateInfo
import com.arcturus.browser.ssl.createSslDrawableForState
import com.arcturus.browser.ssl.showSslDialog as showSslCertificateDialog
import com.arcturus.browser.AccentPalette
import com.arcturus.browser.AppTheme
import com.arcturus.browser.adblock.custom.CustomFilterRepository
import com.arcturus.browser.adblock.custom.CustomFilterSource
import com.arcturus.browser.adblock.custom.ElementPickerController
import com.arcturus.browser.browser.tab.TabSpace
import com.arcturus.browser.browser.tab.TabSpacesStore
import com.arcturus.browser.browser.ui.ChromeSurfaceStyle
import com.arcturus.browser.browser.ui.GestureAction
import com.arcturus.browser.browser.ui.SiteShieldDialog
import com.arcturus.browser.browser.ui.TabDrawerLayoutMode
import com.arcturus.browser.browser.ui.createStyledChromeBackground
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.preference.SitePermissionStore
import com.arcturus.browser.preference.SiteShieldStore
import com.arcturus.browser.reader.OfflineArchiveStore
import com.arcturus.browser.reader.ReaderModeExtractor
import com.arcturus.browser.settings.activity.UserScriptEditorActivity
import com.arcturus.browser.userscript.UserScript
import com.arcturus.browser.utils.ProxyUtils
import com.arcturus.browser.utils.openUrlInOwnBrowser
import com.arcturus.browser.utils.value
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.content.Intent
import android.os.CancellationSignal
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.widget.ArrayAdapter
import android.widget.GridLayout
import android.widget.Spinner
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.view.animation.PathInterpolator
import android.widget.AdapterView
import androidx.core.content.ContextCompat
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.annotation.OptIn
import androidx.core.graphics.drawable.toDrawable
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doOnTextChanged
import androidx.webkit.WebViewCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.recyclerview.widget.ItemTouchHelper
import com.arcturus.browser.database.bookmark.BookmarkSortOrder
import com.arcturus.browser.browser.view.RailAutoHideController
import com.arcturus.browser.interpolator.BezierDecelerateInterpolator
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import org.json.JSONTokener
import androidx.lifecycle.lifecycleScope
import javax.inject.Inject
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.arcturus.browser.release.ReleaseUpdateCoordinator
import kotlin.math.abs
import kotlin.math.roundToInt

/** Maximum dimension when downsampling a user-picked bookmark icon. */
private const val MAX_BOOKMARK_ICON_DIMENSION_PX = 512

/**
 * The base browser activity that governs the browsing experience for both default and incognito
 * browsers.
 */
abstract class BrowserActivity : ThemableBrowserActivity(), BrowserContract.View,
    ConsoleBottomSheet.ConsoleHost, ConsolePlusBottomSheet.ConsoleHost, CookieManagerSheet.CookieHost {

    private var textToSpeech: TextToSpeech? = null
    private var textToSpeechReady = false
    private var pendingSpeechText: String? = null

    private lateinit var binding: ViewDelegate
    private lateinit var systemBarsController: SystemBarsController
    private lateinit var tabsAdapter: ListAdapter<TabViewState, TabViewHolder>
    private lateinit var bookmarksAdapter: BookmarkRecyclerViewAdapter
    private var activeRecyclerView: RecyclerView? = null
    private var customView: View? = null
    private var customViewOriginalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var customViewHidSystemUi = false
    private var immersiveFullscreen = false
    private var browserMenuPopup: PopupWindow? = null
    private var bookmarkQuery = ""
    private var currentBookmarks: List<Bookmark> = emptyList()
    private var bookmarkTouchHelper: ItemTouchHelper? = null
    private var bookmarkDragOrderedList: List<Bookmark>? = null
    private var currentRailWidthPx: Int = 0
    private var currentRailOnLeft: Boolean = false
    private var railAutoHideHidden: Boolean = false
    private var urlRailTransition: BrowserPresenter.UrlBarTabTransition? = null
    private var railHapticActive = false
    private var railHapticLastMovementAt = 0L
    private var browserCoreReceiverRegistered = false
    private var addressOverlayOpen = false
    private var inlineSuggestionsView: RecyclerView? = null
    private var suggestionsHeightAnimator: ValueAnimator? = null
    private var addressOverlayGeneration = 0
    private var browserChromeGestureActive = false
    private val dialogDisposables = CompositeDisposable()
    private var lastInspectedElement: ElementPickerController.InspectedElement? = null
    private var lastConsoleTabId: Int = -1

    private val browserCoreSwitchReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val core = BrowserCore.fromPreference(
                intent?.getStringExtra(BrowserCoreSwitchRequest.EXTRA_CORE)
            )
            presenter.onBrowserCoreSelected(core)
        }
    }

    private var menuItemShare: MenuItem? = null
    private var menuItemCopyLink: MenuItem? = null

    @Inject internal lateinit var presenter: BrowserPresenter
    @Inject internal lateinit var imageLoader: ImageLoader
    @Inject internal lateinit var themeProvider: ThemeProvider
    @Inject internal lateinit var uiConfiguration: UiConfiguration
    @Inject internal lateinit var intentExtractor: IntentExtractor
    @Inject internal lateinit var downloadPermissionsHelper: DownloadPermissionsHelper
    @Inject internal lateinit var cookieManagerRepository: CookieManagerRepository
    @Inject internal lateinit var arcturusDialogBuilder: ArcturusDialogBuilder
    @Inject internal lateinit var faviconModel: FaviconModel
    @Inject internal lateinit var tabPager: TabPager
    @Inject internal lateinit var railAutoHideController: RailAutoHideController
    @Inject internal lateinit var siteShieldStore: SiteShieldStore
    @Inject internal lateinit var offlineArchiveStore: OfflineArchiveStore
    @Inject internal lateinit var elementPickerController: ElementPickerController
    @Inject internal lateinit var customFilterRepository: CustomFilterRepository
    @Inject internal lateinit var localMalwareDatabase: com.arcturus.browser.malware.LocalMalwareDatabase
    @Inject internal lateinit var virusTotalScanner: com.arcturus.browser.virustotal.VirusTotalScanner
    @Inject internal lateinit var adBlocker: com.arcturus.browser.adblock.AdBlocker
    @Inject internal lateinit var pageNotesStore: com.arcturus.browser.reader.PageNotesStore
    @Inject internal lateinit var rssFeedStore: com.arcturus.browser.reader.RssFeedStore
    @Inject internal lateinit var perDomainProxyStore: com.arcturus.browser.browser.proxy.PerDomainProxyStore
    @Inject internal lateinit var focusModeStore: com.arcturus.browser.security.FocusModeStore
    @Inject @MainHandler internal lateinit var mainHandler: Handler
    private var splitPaneController: com.arcturus.browser.browser.ui.SplitPaneController? = null
    private var peekSheetController: com.arcturus.browser.posttab.PeekSheetController? = null
    @Inject lateinit var watchpinStore: com.arcturus.browser.posttab.WatchpinStore
    @Inject lateinit var tabTrailStore: com.arcturus.browser.posttab.TabTrailStore
    @Inject lateinit var trailCrystallizer: com.arcturus.browser.posttab.TrailCrystallizer

    private val inputMethodManager: InputMethodManager by lazy {
        getSystemService(InputMethodManager::class.java)
    }

    private val vibrator: Vibrator? by lazy {
        getSystemService(Vibrator::class.java)
    }

    private val railHapticStopRunnable: Runnable = Runnable {
        if (System.currentTimeMillis() - railHapticLastMovementAt >= RAIL_HAPTIC_IDLE_TIMEOUT_MS) {
            stopContinuousRailHaptic()
        } else {
            mainHandler.postDelayed(railHapticStopRunnable, RAIL_HAPTIC_IDLE_TIMEOUT_MS)
        }
    }

    private val expressiveSpatialInterpolator by lazy {
        PathInterpolator(0.2f, 0f, 0f, 1f)
    }

    private val expressiveEffectsInterpolator by lazy {
        PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
    }

    private val qrScannerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val scannedValue = result.data?.getStringExtra(QrScannerActivity.EXTRA_SCAN_RESULT)
        if (result.resultCode == RESULT_OK && scannedValue != null) {
            presenter.onSearch(scannedValue)
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        fileChooserInProgress = false
        presenter.onFileChooserResult(result)
    }

    private var bookmarkIconSetter: ((Bitmap?) -> Unit)? = null

    private val bookmarkIconPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val bitmap = uri?.let(::decodeBookmarkIconSafely)
        if (bitmap == null && uri != null) {
            toast(R.string.bookmark_icon_invalid)
        }
        bookmarkIconSetter?.invoke(bitmap)
        bookmarkIconSetter = null
    }

    /**
     * Decodes a user-picked image into a memory-safe icon bitmap, downsampling
     * anything larger than [MAX_BOOKMARK_ICON_DIMENSION_PX].
     */
    private fun decodeBookmarkIconSafely(uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_BOOKMARK_ICON_DIMENSION_PX ||
            bounds.outHeight / sampleSize > MAX_BOOKMARK_ICON_DIMENSION_PX
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull()

    /**
     * A WebView can temporarily place Binder or file-descriptor objects in its saved state while
     * an upload picker owns the foreground. Persisting that transient state is both unnecessary
     * and unsupported by [android.os.Parcel.marshall], so keep the last valid snapshot instead.
     */
    private var fileChooserInProgress = false

    private fun applyArcturusRailPreferences() {
        configureSearchRefreshOrUtilityButton()
        val railWidth = userPreferences.arcturusRailSize.coerceIn(
            MIN_ARCTURUS_RAIL_WIDTH_DP,
            MAX_ARCTURUS_RAIL_WIDTH_DP
        ).dp
        val railPosition = activeArcturusRailPosition()
        val railOnLeft = railPosition == ArcturusRailPosition.LEFT
        val superCompact = userPreferences.arcturusRailSize <= SUPER_COMPACT_RAIL_WIDTH_DP &&
            !userPreferences.largeAccessibilityTargetsEnabled
        val hideRail = !railPosition.isExperimental &&
            ((userPreferences.fullScreenEnabled && userPreferences.hideRailInFullscreen) ||
                immersiveFullscreen)

        if (railPosition.isExperimental) {
            binding.toolbarLayout.visibility = View.VISIBLE
            railAutoHideController.inputEnabled = false
            railAutoHideController.showImmediately()
            binding.toolbarLayout.animate().cancel()
            binding.toolbarLayout.translationX = 0f
            binding.toolbarLayout.translationY = 0f
            binding.toolbarLayout.alpha = 1f
            railAutoHideHidden = false
            applyHorizontalArcturusRailPreferences(railWidth, superCompact)
            renderRailMenuLayout()
            configureHorizontalArcturusRailConstraints(railWidth)
            applyHorizontalRailContentMargins(railWidth, railPosition == ArcturusRailPosition.TOP)
            applyChromeSurfaceAppearance()
            return
        }

        binding.actionHome.visibility = View.VISIBLE
        binding.actionAddBookmark.visibility = View.VISIBLE
        currentRailWidthPx = railWidth
        currentRailOnLeft = railOnLeft
        val autoHideRequested = userPreferences.railAutoHideOnScroll &&
            uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS
        railAutoHideController.inputEnabled = autoHideRequested && !hideRail
        if (hideRail) {
            binding.toolbarLayout.animate().cancel()
            binding.toolbarLayout.visibility = View.INVISIBLE
            binding.toolbarLayout.translationX = 0f
            binding.toolbarLayout.alpha = 1f
            railAutoHideHidden = false
        } else if (railAutoHideController.isHidden && autoHideRequested) {
            binding.toolbarLayout.animate().cancel()
            binding.toolbarLayout.visibility = View.INVISIBLE
            binding.toolbarLayout.translationX = if (railOnLeft) -railWidth.toFloat() else railWidth.toFloat()
            binding.toolbarLayout.alpha = 0f
            railAutoHideHidden = true
        } else {
            if (!railAutoHideHidden) {
                binding.toolbarLayout.visibility = View.VISIBLE
            }
        }

        binding.toolbarLayout.updateLayoutParams<FrameLayout.LayoutParams> {
            width = railWidth
            gravity = if (railOnLeft) Gravity.START else Gravity.END
        }
        binding.toolbarLayout.setPaddingRelative(
            if (superCompact) 1.dp else 10.dp,
            if (superCompact) 30.dp else 42.dp,
            if (superCompact) 1.dp else 10.dp,
            if (superCompact) 16.dp else 28.dp
        )
        binding.tabCountView.setShowCount(!superCompact)
        applySuperCompactTabsButton(superCompact)

        if (superCompact) {
            val railButtonSize = 28.dp
            val urlButtonSize = 27.dp
            val navButtonSize = 28.dp
            val addressRailWidth = 28.dp
            val iconPadding = 5.dp

            binding.homeButton.setSquareSize(railButtonSize)
            binding.tabCountView.setSquareSize(24.dp)
            binding.verticalUrlText?.updateLayoutParams<ViewGroup.LayoutParams> {
                width = 148.dp
            }
            binding.verticalUrlText?.textSize = 11.5f
            binding.settingsButton?.setSquareSize(urlButtonSize)
            binding.searchRefresh.setSquareSize(urlButtonSize)
            binding.actionBack.setSquareSize(navButtonSize)
            binding.actionForward.setSquareSize(navButtonSize)
            binding.actionHome.setSquareSize(navButtonSize)
            binding.actionAddBookmark.setSquareSize(navButtonSize)
            binding.toolbar.setSquareSize(navButtonSize)
            binding.toolbar.minimumHeight = navButtonSize
            configureRailToolbarAndButtonPadding(iconPadding)

            (binding.verticalUrlText?.parent as? View)?.apply {
                updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    width = addressRailWidth
                    topMargin = 8.dp
                    bottomMargin = 8.dp
                }
                setPaddingRelative(1.dp, 4.dp, 1.dp, 4.dp)
            }
            (binding.actionBack.parent as? View)?.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                width = addressRailWidth
            }
            listOf(
                binding.actionForward,
                binding.actionHome,
                binding.actionAddBookmark,
                binding.toolbar
            ).forEach { it.setTopMargin(3.dp) }
        }

        renderRailMenuLayout()

        val autoHidden = railAutoHideHidden && railAutoHideController.isHidden
        applyVerticalRailContentMargins(railWidth, railOnLeft, hideRail || autoHidden)
        applyChromeSurfaceAppearance()
    }

    private fun applyChromeSurfaceAppearance() {
        if (!::binding.isInitialized || !::themeProvider.isInitialized) return
        val style = userPreferences.chromeSurfaceStyle
        val radiusPx = userPreferences.chromeCornerRadiusDp.coerceIn(0, 28).dp.toFloat()
        val opacity = userPreferences.chromeSurfaceOpacity
        val spaceAccent = presenter.activeSpace().accent?.previewColor
        val fillColor = themeProvider.color(R.attr.colorSurfaceContainer)
        val railFillColor = themeProvider.color(R.attr.colorSurfaceContainerHigh)
        val strokeColor = themeProvider.color(R.attr.colorOutlineVariant)

        val railImagePath = userPreferences.railBackgroundImagePath
        val hasRailImage = !railImagePath.isNullOrBlank()
        if (hasRailImage) {
            val railStrokeColor = spaceAccent ?: if (style == ChromeSurfaceStyle.AMOLED_HAIRLINE) strokeColor else null
            val railCornerPx = (radiusPx * 0.5f).coerceAtLeast(0f)
            val railImageOpacity = userPreferences.railBackgroundImageOpacity
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    com.arcturus.browser.browser.ui.ChromeBackgroundImageStore.decodeCached(railImagePath)
                }
                if (bitmap != null && !isFinishing && !isDestroyed) {
                    binding.toolbarLayout.background =
                        com.arcturus.browser.browser.ui.ChromeImageBackgroundDrawable(
                            bitmap = bitmap,
                            baseFillColor = fillColor,
                            strokeColor = railStrokeColor,
                            cornerRadiusPx = railCornerPx,
                            imageOpacityPercent = railImageOpacity,
                            strokeWidthPx = 2.dp,
                        )
                }
            }
        }

        if (style != ChromeSurfaceStyle.SOLID ||
            userPreferences.chromeCornerRadiusDp != 20 ||
            spaceAccent != null ||
            hasRailImage
        ) {
            if (!hasRailImage) {
                binding.toolbarLayout.background = createStyledChromeBackground(
                    baseFillColor = fillColor,
                    baseStrokeColor = strokeColor,
                    cornerRadiusPx = (radiusPx * 0.5f).coerceAtLeast(0f),
                    surfaceStyle = style,
                    opacityPercent = opacity,
                    accentColor = spaceAccent,
                    strokeWidthPx = 2.dp,
                )
            }
            binding.addressRail?.background = createStyledChromeBackground(
                baseFillColor = if (hasRailImage) ColorUtils.setAlphaComponent(railFillColor, 185) else railFillColor,
                baseStrokeColor = strokeColor,
                cornerRadiusPx = radiusPx,
                surfaceStyle = style,
                opacityPercent = opacity,
                accentColor = spaceAccent,
                strokeWidthPx = 1.dp,
            )
            binding.tabDrawer.background = createStyledChromeBackground(
                baseFillColor = fillColor,
                baseStrokeColor = strokeColor,
                cornerRadiusPx = radiusPx,
                surfaceStyle = style,
                opacityPercent = opacity,
                accentColor = spaceAccent,
                strokeWidthPx = 1.dp,
            )
            binding.bookmarkDrawer.background = createStyledChromeBackground(
                baseFillColor = fillColor,
                baseStrokeColor = strokeColor,
                cornerRadiusPx = radiusPx,
                surfaceStyle = style,
                opacityPercent = opacity,
                accentColor = spaceAccent,
                strokeWidthPx = 1.dp,
            )
        } else {
            binding.toolbarLayout.setBackgroundResource(R.drawable.arcturus_rail_background)
            binding.addressRail?.setBackgroundResource(R.drawable.arcturus_address_rail_background)
            binding.tabDrawer.setBackgroundResource(R.drawable.browser_sheet_background)
            binding.bookmarkDrawer.setBackgroundResource(R.drawable.browser_sheet_background)
        }
    }

    private fun updateContentBackdropBlur(active: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !::binding.isInitialized) return
        val shouldBlur = active && userPreferences.chromeSurfaceStyle == ChromeSurfaceStyle.FROSTED
        binding.contentFrame.setRenderEffect(
            if (shouldBlur) RenderEffect.createBlurEffect(12f, 12f, Shader.TileMode.CLAMP) else null,
        )
    }

    private fun applyTabDrawerHeaderPosition(reverseOrder: Boolean) {
        if (binding !is ArcturusRailViewDelegate) return
        val header = binding.tabHeaderButton.parent as? View ?: return
        val drawer = binding.tabDrawer
        if (header.parent !== drawer) return
        val headerOnTop = !reverseOrder
        val desiredIndex = if (headerOnTop) 0 else drawer.childCount - 1
        if (drawer.indexOfChild(header) != desiredIndex) {
            drawer.removeView(header)
            drawer.addView(header, desiredIndex.coerceIn(0, drawer.childCount))
        }
        val gap = 8.dp
        (header.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
            params.bottomMargin = if (headerOnTop) gap else 0
            header.layoutParams = params
        }
        (binding.drawerTabsList.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
            params.bottomMargin = if (headerOnTop) 0 else gap
            binding.drawerTabsList.layoutParams = params
        }
    }

    private fun applyTabDrawerLayoutMode() {
        if (!::binding.isInitialized) return
        val drawerAdapter = tabsAdapter as? DrawerTabRecyclerViewAdapter ?: return
        val mode = userPreferences.tabDrawerLayoutMode
        drawerAdapter.layoutMode = mode
        drawerAdapter.density = userPreferences.uiDensity
        drawerAdapter.showEngineBadges = userPreferences.showTabEngineBadges
        drawerAdapter.showListEngineBadge = userPreferences.showTabListEngineBadge
        drawerAdapter.showRichCardStatusChips = userPreferences.showRichCardStatusChips
        drawerAdapter.trailsEnabled = userPreferences.isTrailsActive
        val desiredSpan = if (mode == TabDrawerLayoutMode.PREVIEW_GRID) 2 else 1
        val reverseOrder = userPreferences.reverseTabDrawerOrder
        applyTabDrawerHeaderPosition(reverseOrder)
        val currentLm = binding.drawerTabsList.layoutManager
        val needsNewLm = when (currentLm) {
            is GridLayoutManager ->
                desiredSpan != 2 || currentLm.spanCount != 2 || currentLm.reverseLayout != reverseOrder
            is LinearLayoutManager ->
                desiredSpan == 2 || currentLm.reverseLayout != reverseOrder ||
                    currentLm.stackFromEnd != reverseOrder
            else -> true
        }
        if (needsNewLm) {
            binding.drawerTabsList.layoutManager = if (desiredSpan == 2) {
                GridLayoutManager(this, 2, RecyclerView.VERTICAL, reverseOrder)
            } else {
                LinearLayoutManager(this, RecyclerView.VERTICAL, reverseOrder).apply {
                    stackFromEnd = reverseOrder
                }
            }
        }
        binding.drawerTabsList.adapter = drawerAdapter
    }

    private fun isRailInteractionBlocked(): Boolean {
        if (!::binding.isInitialized) return true
        if (customView != null) return true
        if (addressOverlayOpen) return true
        if (binding.findBar.isVisible) return true
        return try {
            binding.drawerLayout.isDrawerOpen(binding.tabDrawer) ||
                binding.drawerLayout.isDrawerOpen(binding.bookmarkDrawer)
        } catch (_: Exception) {
            false
        }
    }

    private fun hideRailForAutoHide() {
        if (!::binding.isInitialized) return
        if (binding.toolbarLayout.visibility != View.VISIBLE) return
        if (isRailInteractionBlocked()) {
            railAutoHideController.showImmediately()
            return
        }
        val rail = binding.toolbarLayout
        val offScreenX = if (currentRailOnLeft) -currentRailWidthPx.toFloat() else currentRailWidthPx.toFloat()
        rail.animate().cancel()
        if (userPreferences.reducedMotionEnabled) {
            applyRailAutoHideMargins(hidden = true)
            rail.translationX = offScreenX
            rail.alpha = 0f
            rail.visibility = View.INVISIBLE
            railAutoHideHidden = true
            return
        }
        rail.animate()
            .translationX(offScreenX)
            .alpha(0f)
            .setDuration(RAIL_AUTO_HIDE_DURATION_MS)
            .setInterpolator(BezierDecelerateInterpolator())
            .withEndAction {
                applyRailAutoHideMargins(hidden = true)
                rail.visibility = View.INVISIBLE
                railAutoHideHidden = true
            }
            .start()
    }

    private fun showRailForAutoHide() {
        if (!::binding.isInitialized) return
        applyRailAutoHideMargins(hidden = false)
        val rail = binding.toolbarLayout
        rail.visibility = View.VISIBLE
        railAutoHideHidden = false
        val offScreenX = if (currentRailOnLeft) -currentRailWidthPx.toFloat() else currentRailWidthPx.toFloat()
        if (userPreferences.reducedMotionEnabled) {
            rail.animate().cancel()
            rail.translationX = 0f
            rail.alpha = 1f
            return
        }
        rail.translationX = offScreenX
        rail.alpha = 0f
        rail.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(RAIL_AUTO_HIDE_DURATION_MS)
            .setInterpolator(BezierDecelerateInterpolator())
            .withEndAction {
                rail.translationX = 0f
                rail.alpha = 1f
            }
            .start()
    }

    private fun applyRailAutoHideMargins(hidden: Boolean) {
        if (!::binding.isInitialized) return
        applyVerticalRailContentMargins(currentRailWidthPx, currentRailOnLeft, hidden)
    }

    private fun configureSearchRefreshOrUtilityButton() {
        if (uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
            val action = userPreferences.railUtilityAction
            binding.searchRefresh.apply {
                setImageResource(action.iconRes)
                contentDescription = getString(action.labelRes)
                setOnClickListener {
                    when (action) {
                        RailUtilityAction.QR -> presenter.onQrButtonClick()
                        RailUtilityAction.VAULT -> presenter.onVaultButtonClick()
                        RailUtilityAction.SCREENSHOT -> presenter.onScreenshotClick()
                        RailUtilityAction.SWITCH_RAIL_SIDE -> toggleRailSide()
                    }
                }
                setOnLongClickListener {
                    when (action) {
                        RailUtilityAction.QR -> presenter.onQrButtonLongClick()
                        RailUtilityAction.VAULT -> presenter.onVaultButtonLongClick()
                        RailUtilityAction.SCREENSHOT,
                        RailUtilityAction.SWITCH_RAIL_SIDE -> return@setOnLongClickListener false
                    }
                    true
                }
            }
        } else {
            binding.searchRefresh.setOnClickListener { presenter.onRefreshOrStopClick() }
            binding.searchRefresh.setOnLongClickListener { false }
        }
    }

    private fun toggleRailSide() {
        val next = when (activeArcturusRailPosition()) {
            ArcturusRailPosition.LEFT -> ArcturusRailPosition.RIGHT
            ArcturusRailPosition.RIGHT -> ArcturusRailPosition.LEFT
            ArcturusRailPosition.TOP -> ArcturusRailPosition.BOTTOM
            ArcturusRailPosition.BOTTOM -> ArcturusRailPosition.TOP
        }
        userPreferences.arcturusRailPosition = next
        userPreferences.arcturusRailOnLeft = next != ArcturusRailPosition.RIGHT
        applyArcturusRailPreferences()
    }

    private fun setImmersiveFullscreen(enabled: Boolean) {
        immersiveFullscreen = enabled
        if (::systemBarsController.isInitialized) {
            systemBarsController.setImmersiveHidden(enabled || customViewHidSystemUi)
        }
        if (::binding.isInitialized && ::uiConfiguration.isInitialized &&
            uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS
        ) {
            applyArcturusRailPreferences()
            applyTabDrawerLayoutMode()
        }
        snackbar(if (enabled) R.string.fullscreen_enabled else R.string.fullscreen_disabled)
    }

    private fun applyHorizontalArcturusRailPreferences(railHeight: Int, superCompact: Boolean) {
        // Horizontal rails use one adaptive row. Every action keeps a 48dp touch target while
        // the address field expands into the space left between the action groups.
        val buttonSize = 48.dp
        // Keep the 48dp interactive surface, but use the smaller visual glyph size of the
        // overflow action so horizontal rails do not look crowded. Vertical rails retain their
        // existing icon sizing in the side-rail code path.
        val iconPadding = 12.dp
        val railBinding = binding as? ArcturusRailViewDelegate ?: return
        binding.toolbarLayout.updateLayoutParams<FrameLayout.LayoutParams> {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = railHeight
            gravity = if (activeArcturusRailPosition() == ArcturusRailPosition.TOP) {
                Gravity.TOP
            } else {
                Gravity.BOTTOM
            }
        }
        binding.toolbarLayout.setPaddingRelative(
            if (superCompact) 1.dp else 10.dp,
            if (superCompact) 1.dp else 8.dp,
            if (superCompact) 1.dp else 10.dp,
            if (superCompact) 1.dp else 8.dp
        )
        binding.tabCountView.setShowCount(!superCompact)
        applySuperCompactTabsButton(superCompact)
        binding.homeButton.setSquareSize(buttonSize)
        binding.settingsButton?.setSquareSize(buttonSize)
        binding.searchRefresh.setSquareSize(buttonSize)
        binding.actionBack.setSquareSize(buttonSize)
        binding.actionForward.setSquareSize(buttonSize)
        binding.actionHome.setSquareSize(buttonSize)
        binding.actionAddBookmark.setSquareSize(buttonSize)
        binding.actionHome.visibility = View.GONE
        binding.actionAddBookmark.visibility = View.GONE
        binding.toolbar.setSquareSize(buttonSize)
        binding.toolbar.minimumHeight = buttonSize
        binding.verticalUrlText?.apply {
            rotation = 0f
            textSize = if (superCompact) 11.5f else 15f
            updateLayoutParams<LinearLayout.LayoutParams> {
                width = 0
                height = ViewGroup.LayoutParams.MATCH_PARENT
                weight = 1f
            }
        }
        binding.addressRail?.apply {
            orientation = LinearLayout.HORIZONTAL
            setPaddingRelative(8.dp, 0, 8.dp, 0)
        }
        railBinding.railTopActions.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
                startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                endToStart = R.id.address_rail
                topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            }
        }
        railBinding.addressTopActions.apply {
            orientation = LinearLayout.HORIZONTAL
            updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        railBinding.addressBottomActions.apply {
            orientation = LinearLayout.HORIZONTAL
            updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        railBinding.railNav.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        railBinding.railBottomActions.apply {
            orientation = LinearLayout.HORIZONTAL
            updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        configureRailToolbarAndButtonPadding(iconPadding)
    }

    private fun applySuperCompactTabsButton(superCompact: Boolean) {
        if (superCompact) {
            binding.homeImageView.apply {
                setImageResource(R.drawable.ic_action_book)
                contentDescription = getString(R.string.tabs)
                visibility = View.VISIBLE
            }
            binding.tabCountView.visibility = View.GONE
        } else {
            binding.homeImageView.visibility = View.GONE
            binding.tabCountView.visibility = View.VISIBLE
        }
    }

    private fun configureHorizontalArcturusRailConstraints(railHeight: Int) {
        val parentId = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
        val addressRail = binding.addressRail ?: return
        val railNav = binding.railNav ?: return
        val railBinding = binding as? ArcturusRailViewDelegate ?: return
        addressRail.updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
            width = 0
            height = ViewGroup.LayoutParams.MATCH_PARENT
            startToStart = -1
            startToEnd = R.id.rail_top_actions
            endToEnd = -1
            endToStart = R.id.rail_nav
            topToTop = parentId
            topToBottom = -1
            bottomToBottom = parentId
            bottomToTop = -1
            topMargin = 0
            bottomMargin = 0
            marginStart = 8.dp
            marginEnd = 8.dp
        }
        railBinding.railTopActions.updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
            width = ViewGroup.LayoutParams.WRAP_CONTENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
            startToStart = parentId
            endToStart = R.id.address_rail
            startToEnd = -1
            endToEnd = -1
            topToTop = parentId
            bottomToBottom = parentId
            topMargin = 0
            bottomMargin = 0
        }
        railNav.updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
            width = ViewGroup.LayoutParams.WRAP_CONTENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
            startToStart = -1
            startToEnd = R.id.address_rail
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            topMargin = 0
            bottomMargin = 0
            marginStart = 8.dp
        }
        listOf(
            binding.actionBack,
            binding.actionForward,
            binding.actionHome,
            binding.actionAddBookmark,
            binding.toolbar
        ).forEach { view ->
            view.updateLayoutParams<LinearLayout.LayoutParams> {
                topMargin = 0
                bottomMargin = 0
                marginStart = 3.dp
            }
        }
        addressRail.requestLayout()
        railNav.requestLayout()
    }

    private fun configureRailToolbarAndButtonPadding(iconPadding: Int) {
        binding.toolbar.overflowIcon = drawable(R.drawable.ic_action_more_vertical).also {
            it.tint(color(R.color.arcturus_rail_text))
        }
        binding.toolbar.contentInsetStartWithNavigation = 0
        binding.toolbar.setContentInsetsRelative(0, 0)
        listOfNotNull(
            binding.settingsButton,
            binding.searchRefresh,
            binding.actionBack,
            binding.actionForward,
            binding.actionHome,
            binding.actionAddBookmark
        ).forEach {
            val adjusted = (iconPadding + userPreferences.uiDensity.railPaddingDeltaDp.dp).coerceAtLeast(2.dp)
            it.setPadding(adjusted, adjusted, adjusted, adjusted)
        }
    }

    private fun applyVerticalRailContentMargins(
        railWidth: Int,
        railOnLeft: Boolean,
        railHidden: Boolean
    ) {
        val contentWidth = if (railHidden) 0 else railWidth
        val outerMargin = resources.getDimensionPixelSize(R.dimen.chrome_outer_margin)
        binding.contentFrame.applyRailMargin(contentWidth, railOnLeft)
        binding.progressView.applyRailMargin(contentWidth, railOnLeft)
        binding.addressOverlay?.applyRailMargin(
            railWidth = contentWidth,
            railOnLeft = railOnLeft,
            oppositeMargin = outerMargin,
            extraRailMargin = if (railHidden) 0 else ADDRESS_OVERLAY_RAIL_GAP_DP.dp
        )
        binding.findBar.applyRailMargin(
            railWidth = contentWidth,
            railOnLeft = railOnLeft,
            oppositeMargin = outerMargin,
            extraRailMargin = if (railHidden) 0 else FIND_BAR_RAIL_GAP_DP.dp
        )
    }

    private fun applyHorizontalRailContentMargins(railHeight: Int, railAtTop: Boolean) {
        val outerMargin = resources.getDimensionPixelSize(R.dimen.chrome_outer_margin)
        val topBarMargin = if (railAtTop) railHeight else 0
        val bottomBarMargin = if (railAtTop) 0 else railHeight
        binding.contentFrame.applyHorizontalMargin(0, topBarMargin, bottomBarMargin)
        binding.progressView.applyHorizontalMargin(0, topBarMargin, bottomBarMargin)
        binding.addressOverlay?.applyHorizontalMargin(
            horizontalMargin = outerMargin,
            topMargin = outerMargin + topBarMargin
        )
        binding.findBar.applyHorizontalMargin(
            horizontalMargin = outerMargin,
            topMargin = outerMargin,
            bottomMargin = outerMargin + bottomBarMargin
        )
    }

    private fun View.applyHorizontalMargin(
        horizontalMargin: Int,
        topMargin: Int,
        bottomMargin: Int? = null
    ) {
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = horizontalMargin
            marginEnd = horizontalMargin
            this.topMargin = topMargin
            if (bottomMargin != null) {
                this.bottomMargin = bottomMargin
            }
        }
    }

    private fun View.applyRailMargin(
        railWidth: Int,
        railOnLeft: Boolean,
        oppositeMargin: Int = 0,
        extraRailMargin: Int = 0
    ) {
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            val railMargin = railWidth + extraRailMargin
            marginStart = if (railOnLeft) railMargin else oppositeMargin
            marginEnd = if (railOnLeft) oppositeMargin else railMargin
        }
    }

    private fun View.setSquareSize(size: Int) {
        updateLayoutParams<ViewGroup.LayoutParams> {
            width = size
            height = size
        }
    }

    /** Renders the user-owned action arrangement without recreating controls or listeners. */
    private fun renderRailMenuLayout() {
        val railBinding = binding as? ArcturusRailViewDelegate ?: return
        val layout = userPreferences.railMenuLayout
        val staticControls = mapOf(
            RailActionId.TABS to binding.homeButton,
            RailActionId.REFRESH to (binding.settingsButton ?: return),
            RailActionId.UTILITY to binding.searchRefresh,
            RailActionId.BACK to binding.actionBack,
            RailActionId.FORWARD to binding.actionForward,
            RailActionId.HOME to binding.actionHome,
            RailActionId.ADD_BOOKMARK to binding.actionAddBookmark
        )
        val controls = staticControls.values + binding.toolbar
        controls.forEach { control -> (control.parent as? ViewGroup)?.removeView(control) }
        railBinding.railTopActions.removeAllViews()
        railBinding.addressTopActions.removeAllViews()
        railBinding.addressBottomActions.removeAllViews()
        railBinding.railBottomActions.removeAllViews()
        railBinding.railNav.removeAllViews()

        layout.topActions.forEach { action ->
            val control = staticControls[action] ?: createConfiguredRailAction(action)
            railBinding.railTopActions.addView(control, railActionLayoutParams())
        }
        layout.addressActions.forEachIndexed { index, action ->
            val control = staticControls[action] ?: createConfiguredRailAction(action)
            val container = if (index == 0) {
                railBinding.addressTopActions
            } else {
                railBinding.addressBottomActions
            }
            container.addView(control, railActionLayoutParams())
        }
        // Preserve the familiar refresh-at-top / utility-at-bottom address preset while still
        // allowing Studio to move any action into this region. The first address action is above
        // the URL text and all following actions are below it.
        railBinding.railNav.addView(railBinding.railBottomActions)
        layout.bottomActions.forEach { action ->
            val control = staticControls[action] ?: createConfiguredRailAction(action)
            railBinding.railBottomActions.addView(control, railActionLayoutParams())
        }
        railBinding.railNav.addView(binding.toolbar, railActionLayoutParams())
    }

    private fun railActionLayoutParams(): LinearLayout.LayoutParams {
        val size = binding.actionBack.layoutParams.width.takeIf { it > 0 } ?: 42.dp
        return LinearLayout.LayoutParams(size, size).apply {
            gravity = Gravity.CENTER
            // Vertical rails use a small downward rhythm; horizontal rails must remain visually
            // centred in the row, matching the overflow button's alignment.
            bottomMargin = if (activeArcturusRailPosition().isExperimental) 0 else 6.dp
        }
    }

    private fun createConfiguredRailAction(action: RailActionId): ImageButton = ImageButton(this).apply {
        background = drawable(R.drawable.arcturus_blend_button_background)
        contentDescription = railActionContentDescription(action)
        setImageResource(railActionMeta(action).first)
        setColorFilter(themeProvider.color(R.attr.iconColor))
        setPadding(8.dp, 8.dp, 8.dp, 8.dp)
        isFocusable = true
        isClickable = true
        isEnabled = railActionAvailable(action)
        setOnClickListener { runConfiguredRailAction(action) }
    }

    private fun railActionAvailable(action: RailActionId): Boolean = when (action) {
        RailActionId.BLOCK_ELEMENT, RailActionId.COOKIE_MANAGER ->
            presenter.viewState.displayUrl.startsWith("http://") || presenter.viewState.displayUrl.startsWith("https://")
        else -> true
    }

    private fun runConfiguredRailAction(action: RailActionId) {
        if (!railActionAvailable(action)) return
        when (action) {
            RailActionId.REFRESH -> presenter.onReloadClick()
            RailActionId.UTILITY -> binding.searchRefresh.performClick()
            RailActionId.BACK -> presenter.onBackClick()
            RailActionId.FORWARD -> presenter.onForwardClick()
            RailActionId.HOME -> presenter.onHomeClick()
            RailActionId.ADD_BOOKMARK -> presenter.onStarClick()
            RailActionId.NEW_TAB -> presenter.onMenuClick(MenuSelection.NEW_TAB)
            RailActionId.INCOGNITO -> presenter.onMenuClick(MenuSelection.NEW_INCOGNITO_TAB)
            RailActionId.FEELING_LUCKY -> presenter.onMenuClick(MenuSelection.FEELING_LUCKY)
            RailActionId.ADD_TO_HOME -> presenter.onMenuClick(MenuSelection.ADD_TO_HOME)
            RailActionId.HISTORY -> presenter.onMenuClick(MenuSelection.HISTORY)
            RailActionId.DOWNLOADS -> presenter.onMenuClick(MenuSelection.DOWNLOADS)
            RailActionId.BOOKMARKS -> presenter.onMenuClick(MenuSelection.BOOKMARKS)
            RailActionId.FIND -> presenter.onMenuClick(MenuSelection.FIND)
            RailActionId.READ_ALOUD -> presenter.onReadPageAloud()
            RailActionId.COPY_LINK -> presenter.onMenuClick(MenuSelection.COPY_LINK)
            RailActionId.SCREENSHOT -> presenter.onScreenshotClick()
            RailActionId.USER_AGENT -> presenter.onUserAgentMenuClick()
            RailActionId.BLOCK_ELEMENT -> presenter.onPickElement()
            RailActionId.COOKIE_MANAGER -> presenter.onCookieManager()
            RailActionId.CONSOLE -> presenter.onConsoleClick()
            RailActionId.SETTINGS -> presenter.onMenuClick(MenuSelection.SETTINGS)
            else -> Unit
        }
    }

    private fun railActionMeta(action: RailActionId): Pair<Int, Int> = when (action) {
        RailActionId.TABS -> R.drawable.ic_action_tabs to R.string.tabs
        RailActionId.REFRESH -> R.drawable.ic_action_refresh to R.string.action_refresh
        RailActionId.UTILITY -> userPreferences.railUtilityAction.iconRes to userPreferences.railUtilityAction.labelRes
        RailActionId.BACK -> R.drawable.ic_action_back to R.string.action_back
        RailActionId.FORWARD -> R.drawable.ic_action_forward to R.string.action_forward
        RailActionId.HOME -> R.drawable.ic_action_home to R.string.action_homepage
        RailActionId.ADD_BOOKMARK -> R.drawable.ic_action_star to R.string.action_add_bookmark
        RailActionId.NEW_TAB -> R.drawable.ic_action_plus to R.string.action_new_tab
        RailActionId.INCOGNITO -> R.drawable.incognito_mode to R.string.action_incognito
        RailActionId.FEELING_LUCKY -> R.drawable.ic_action_invert to R.string.action_feeling_lucky
        RailActionId.ADD_TO_HOME -> R.drawable.ic_webpage to R.string.action_add_to_homescreen
        RailActionId.HISTORY -> R.drawable.ic_history to R.string.action_history
        RailActionId.DOWNLOADS -> R.drawable.ic_settings_download to R.string.action_downloads
        RailActionId.BOOKMARKS -> R.drawable.ic_bookmark to R.string.action_bookmarks
        RailActionId.FIND -> R.drawable.ic_search to R.string.action_find
        RailActionId.READ_ALOUD -> R.drawable.ic_settings_audio to R.string.action_read_aloud
        RailActionId.COPY_LINK -> R.drawable.ic_insert to R.string.action_copy
        RailActionId.SCREENSHOT -> R.drawable.ic_action_screenshot to R.string.action_screenshot
        RailActionId.USER_AGENT -> R.drawable.ic_action_desktop to R.string.display_as
        RailActionId.BLOCK_ELEMENT -> R.drawable.ic_settings_text to R.string.block_element
        RailActionId.COOKIE_MANAGER -> R.drawable.ic_settings_privacy to R.string.cookie_manager
        RailActionId.CONSOLE -> R.drawable.ic_action_console to R.string.action_console
        RailActionId.SETTINGS -> R.drawable.ic_action_settings to R.string.settings
        else -> R.drawable.ic_action_more_vertical to R.string.action_more
    }

    private fun railActionContentDescription(action: RailActionId): String =
        if (action == RailActionId.USER_AGENT) {
            getString(
                R.string.display_as_current,
                when (userPreferences.userAgentChoice) {
                    2 -> getString(R.string.agent_desktop)
                    3 -> getString(R.string.agent_mobile)
                    4 -> getString(R.string.agent_custom)
                    5 -> getString(R.string.agent_folding)
                    else -> getString(R.string.agent_default)
                }
            )
        } else {
            getString(railActionMeta(action).second)
        }

    private fun toolbarLayoutForRail(): androidx.constraintlayout.widget.ConstraintLayout = binding.toolbarLayout

    private fun horizontalRailButtonParams(width: Int, height: Int) =
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(width, height).apply {
            startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
        }

    private fun View.setTopMargin(topMargin: Int) {
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            this.topMargin = topMargin
        }
    }

    private fun View.setStartMargin(startMargin: Int) {
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = startMargin
        }
    }

    private inline fun <reified T : ViewGroup.LayoutParams> View.updateLayoutParams(
        block: T.() -> Unit
    ) {
        val params = layoutParams as? T ?: return
        params.block()
        layoutParams = params
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).roundToInt()

    protected abstract fun isIncognito(): Boolean

    @DrawableRes
    protected abstract fun homeIcon(): Int

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // A broken system WebView provider crashes the app on first use (#48).
        // Fail early with guidance instead of an obscure native stack.
        if (!ensureWebViewProvider()) return

        binding = ArcturusRailViewDelegate(
            BrowserActivityArcturusBinding.inflate(layoutInflater)
        )

        setContentView(binding.root)
        systemBarsController = SystemBarsController(
            activity = this,
            protectionView = binding.root.findViewById(R.id.status_bar_protection),
            userPreferences = userPreferences
        )
        systemBarsController.apply()
        setSupportActionBar(binding.toolbar)

        val bottomTabsBinding = if (binding.browserLayoutContainer != null) {
            BrowserBottomTabsBinding.inflate(layoutInflater)
        } else {
            null
        }

        injector.browser2ComponentBuilder()
            .activity(this)
            .browserFrame(binding.contentFrame)
            .toolbarRoot(binding.uiLayout)
            .browserRoot(binding.browserLayoutContainer)
            .bottomTabsLayout(bottomTabsBinding)
            .toolbar(binding.toolbarLayout)
            .initialIntent(intent)
            .incognitoMode(isIncognito())
            .build()
            .inject(this)
        railAutoHideController.onHide = ::hideRailForAutoHide
        railAutoHideController.onShow = ::showRailForAutoHide
        // Rail configuration reads UiConfiguration, which is provided by the activity component.
        // Apply it only after injection so cold starts do not access an uninitialised property.
        applyArcturusRailPreferences()
        configureArcturusOverflowMenu()

        if (uiConfiguration.tabConfiguration == TabConfiguration.DESKTOP) {
            tabsAdapter = DesktopTabRecyclerViewAdapter(
                context = this,
                onClick = presenter::onTabClick,
                onLongClick = presenter::onTabLongClick,
                onCloseClick = presenter::onTabClose
            )
            binding.desktopTabsList.adapter = tabsAdapter
            binding.desktopTabsList.layoutManager =
                LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
            (binding.desktopTabsList.itemAnimator as? SimpleItemAnimator)
                ?.supportsChangeAnimations = false
            binding.drawerTabsList.isVisible = false
            activeRecyclerView = binding.desktopTabsList
        } else {
            tabsAdapter = if (uiConfiguration.tabConfiguration == TabConfiguration.DRAWER_BOTTOM) {
                BottomDrawerTabRecyclerViewAdapter(
                    themeProvider = themeProvider,
                    onClick = presenter::onTabClick,
                    onLongClick = presenter::onTabLongClick,
                    onCloseClick = presenter::onTabClose
                )
            } else {
                DrawerTabRecyclerViewAdapter(
                    onClick = presenter::onTabClick,
                    onLongClick = presenter::onTabLongClick,
                    onCloseClick = presenter::onTabClose
                )
            }
            binding.drawerTabsList.adapter = tabsAdapter
            applyTabDrawerLayoutMode()
            (binding.drawerTabsList.itemAnimator as? SimpleItemAnimator)
                ?.supportsChangeAnimations = false
            binding.desktopTabsList.isVisible = false
            activeRecyclerView = binding.drawerTabsList

            if (uiConfiguration.tabConfiguration == TabConfiguration.DRAWER_SIDE || uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
                binding.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
                    private fun notifyDrawerMoved(drawerView: View, isOpen: Boolean) {
                        updateContentBackdropBlur(isOpen)
                        when (drawerView) {
                            binding.tabDrawer -> presenter.onTabDrawerMoved(isOpen)
                            binding.bookmarkDrawer -> presenter.onBookmarkDrawerMoved(isOpen)
                        }
                    }

                    override fun onDrawerSlide(drawerView: View, slideOffset: Float) =
                        notifyDrawerMoved(drawerView, slideOffset > 0f)

                    override fun onDrawerOpened(drawerView: View) =
                        notifyDrawerMoved(drawerView, true)

                    override fun onDrawerClosed(drawerView: View) =
                        notifyDrawerMoved(drawerView, false)
                })
            }
        }

        bookmarksAdapter = BookmarkRecyclerViewAdapter(
            onClick = presenter::onBookmarkClick,
            onLongClick = presenter::onBookmarkLongClick,
            imageLoader = imageLoader,
            showFavicons = { userPreferences.bookmarkFaviconsEnabled }
        )
        bookmarksAdapter.onStartDrag = { holder -> bookmarkTouchHelper?.startDrag(holder) }
        binding.bookmarkListView.adapter = bookmarksAdapter
        binding.bookmarkListView.layoutManager = LinearLayoutManager(this)
        attachBookmarkReorderHelper()
        binding.bookmarkSearch.doOnTextChanged { s, _, _, _ ->
            bookmarkQuery = s?.toString().orEmpty()
            updateBookmarkList(currentBookmarks)
        }

        presenter.onViewAttached(BrowserStateAdapter(this))
        ContextCompat.registerReceiver(
            this,
            browserCoreSwitchReceiver,
            IntentFilter(BrowserCoreSwitchRequest.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        browserCoreReceiverRegistered = true
        maybeShowFirstRunDonationDialog()
        window.decorView.post {
            lifecycleScope.launch {
                ReleaseUpdateCoordinator(this@BrowserActivity, userPreferences).check(this@BrowserActivity)
            }
        }

        val suggestionsAdapter = SuggestionsAdapter(this, isIncognito = isIncognito()).apply {
            onSuggestionInsertClick = ::insertSuggestionText
        }
        binding.search.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            selectSearchSuggestion(suggestionsAdapter.getItem(position) as WebPage)
        }
        binding.search.setAdapter(suggestionsAdapter)
        inlineSuggestionsView =
            binding.root.findViewById<RecyclerView>(R.id.search_suggestions)?.apply {
                layoutManager = LinearLayoutManager(this@BrowserActivity)
                adapter = SearchSuggestionsRecyclerAdapter(
                    onItemClick = ::selectSearchSuggestion,
                    onInsertClick = ::insertSuggestionText
                )
                itemAnimator = null
            }
        binding.search.inlineSuggestionsEnabled = inlineSuggestionsView != null
        suggestionsAdapter.onFilteredListChanged = ::updateInlineSuggestions
        val searchListener = SearchListener(
            onConfirm = {
                val query = binding.search.text.toString()
                val trimmed = query.trimStart()
                if (trimmed.startsWith(">")) {
                    hideAddressOverlay()
                    showCommandPalette(trimmed.removePrefix(">").trim())
                } else if (trimmed.startsWith("=")) {
                    val mathResult = com.arcturus.browser.search.SearchBangsEngine.evaluateMath(trimmed)
                    if (mathResult != null) {
                        hideAddressOverlay()
                        showCalculatorResultDialog(trimmed.removePrefix("=").trim(), mathResult)
                    } else {
                        presenter.onSearch(query)
                        hideAddressOverlay()
                    }
                } else {
                    presenter.onSearch(query)
                    hideAddressOverlay()
                }
            },
            inputMethodManager = inputMethodManager
        )
        binding.search.setOnEditorActionListener(searchListener)
        binding.search.setOnKeyListener(searchListener)
        binding.search.addTextChangedListener(StyleRemovingTextWatcher())
        // The suggestion stream filters out empty queries, so collapsing on
        // clear has to be triggered here explicitly.
        binding.search.doAfterTextChanged { s ->
            if (s.isNullOrEmpty()) updateInlineSuggestions(emptyList())
        }
        binding.search.setOnFocusChangeListener { _, hasFocus ->
            presenter.onSearchFocusChanged(hasFocus)
            if (hasFocus) {
                binding.search.selectAll()
                if (!addressOverlayOpen) showAddressOverlay()
            } else if (addressOverlayOpen) {
                hideAddressOverlay()
            }
        }

        binding.findPrevious.setOnClickListener { presenter.onFindPrevious() }
        binding.findNext.setOnClickListener { presenter.onFindNext() }
        binding.findQuit.setOnClickListener {
            binding.findBar.isVisible = false
            binding.findQuery.clearFocus()
            inputMethodManager.hideSoftInputFromWindow(binding.findQuery.windowToken, 0)
            presenter.onFindDismiss()
        }
        binding.findQuery.doOnTextChanged { s, _, _, _ ->
            presenter.onFindInPage(s?.toString().orEmpty())
        }
        listOfNotNull(
            binding.homeButton,
            binding.actionBack,
            binding.actionForward,
            binding.actionHome,
            binding.newTabButton,
            binding.searchRefresh,
            binding.searchQr,
            binding.actionAddBookmark,
            binding.tabHeaderButton,
            binding.bookmarkBackButton,
            binding.settingsButton,
            binding.verticalUrlText?.parent as? View
        ).forEach {
            it.applyPhysicalPressFeedback(
                pressInterpolator = expressiveEffectsInterpolator,
                releaseInterpolator = expressiveSpatialInterpolator
            )
        }

        binding.homeButton.setOnClickListener {
            if (uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
                toggleTabDrawerDirectly()
            } else {
                presenter.onTabCountViewClick(
                    drawerIsOpen = binding.drawerLayout.isDrawerOpen(binding.tabDrawer)
                )
            }
        }
        binding.homeButton.setOnLongClickListener {
            executeGestureAction(userPreferences.railTabsLongPressAction)
            true
        }
        if (uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
            // DrawerLayout's edge swipe begins on ACTION_DOWN and remains reliable even while an
            // embedded Antares hierarchy owns page focus. Mirror that path for the rail button:
            // invoke the same DrawerLayout operation immediately instead of waiting for Android's
            // focus-sensitive ACTION_UP click synthesis. performClick preserves accessibility and
            // keyboard activation through the normal click listener above.
            (binding.homeButton as? com.arcturus.browser.browser.ui.RailButtonFrameLayout)
                ?.enableTouchDownClick()
        }
        binding.actionBack.setOnClickListener { presenter.onBackClick() }
        binding.actionForward.setOnClickListener { presenter.onForwardClick() }
        binding.actionHome.setOnClickListener { presenter.onHomeClick() }
        binding.actionHome.setOnLongClickListener {
            executeGestureAction(userPreferences.railHomeLongPressAction)
            true
        }
        binding.newTabButton.setOnClickListener { presenter.onNewTabClick() }
        binding.newTabButton.setOnLongClickListener {
            presenter.onNewTabLongClick()
            true
        }
        configureSearchRefreshOrUtilityButton()
        binding.actionAddBookmark.setOnClickListener { presenter.onStarClick() }
        binding.actionPageTools.setOnClickListener { presenter.onToolsClick() }
        binding.tabHeaderButton.setOnClickListener { presenter.onTabMenuClick() }
        binding.tabSpaceChip?.setOnClickListener { showTabSpacesDialog() }
        updateSpaceChip()
        binding.bookmarkBackButton.setOnClickListener { presenter.onBookmarkMenuClick() }
        binding.searchSslStatus.setOnClickListener { presenter.onSslIconClick() }
        binding.verticalUrlText?.setOnClickListener { showAddressOverlay() }
        (binding.verticalUrlText?.parent as? View)?.setOnClickListener { showAddressOverlay() }
        installUrlRailGestures()
        binding.settingsButton?.setOnClickListener {
            presenter.onReloadClick()
        }
        binding.settingsButton?.setOnLongClickListener {
            presenter.onJavaScriptDisabledReload()
            true
        }

        binding.searchQr?.setOnClickListener { presenter.onQrButtonClick() }
        binding.searchQr?.setOnLongClickListener {
            presenter.onQrButtonLongClick()
            true
        }
        binding.searchCopyUrl?.setOnClickListener {
            presenter.onMenuClick(MenuSelection.COPY_LINK)
            binding.search.clearFocus()
            hideAddressOverlay()
            inputMethodManager.hideSoftInputFromWindow(binding.root.windowToken, 0)
        }
        binding.tabLayoutToggleButton?.setOnClickListener {
            val modes = TabDrawerLayoutMode.entries
            val next = modes[(userPreferences.tabDrawerLayoutMode.ordinal + 1) % modes.size]
            userPreferences.tabDrawerLayoutMode = next
            applyTabDrawerLayoutMode()
        }

        tabPager.longPressListener = presenter::onPageLongPress

        onBackPressedDispatcher.addCallback {
            if (immersiveFullscreen) {
                setImmersiveFullscreen(false)
            } else {
                presenter.onNavigateBack()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        setIntent(intent)
        handleUrlIntent(intent)
        super.onNewIntent(intent)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (::binding.isInitialized && event.actionMasked == MotionEvent.ACTION_DOWN) {
            // The homepage is a native surface, so it does not provide the WebView's usual
            // focus-loss path. Dismiss the expanded address editor when the user taps anywhere
            // outside it, including homepage shortcuts and rail actions.
            if (addressOverlayOpen && !event.isInside(binding.addressOverlay ?: binding.toolbarLayout)) {
                hideAddressOverlay()
            }
            if (event.isInside(binding.toolbarLayout)) {
            browserChromeGestureActive = true
            // Release embedded Antares input before dispatching the rail gesture. Persistent
            // chrome such as the address editor, drawer or overflow menu keeps it released after
            // ACTION_UP through the presenter's combined state calculation.
            presenter.onBrowserChromeGestureMoved(true)
            }
        }

        val handled = super.dispatchTouchEvent(event)
        if (browserChromeGestureActive &&
            (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL)
        ) {
            browserChromeGestureActive = false
            presenter.onBrowserChromeGestureMoved(false)
        }
        return handled
    }

    private fun MotionEvent.isInside(view: View): Boolean {
        if (!view.isShown) return false
        val bounds = Rect()
        return view.getGlobalVisibleRect(bounds) && bounds.contains(rawX.toInt(), rawY.toInt())
    }

    override fun onDestroy() {
        if (browserCoreReceiverRegistered) {
            unregisterReceiver(browserCoreSwitchReceiver)
            browserCoreReceiverRegistered = false
        }
        stopContinuousRailHaptic()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        browserMenuPopup?.dismiss()
        dialogDisposables.clear()
        splitPaneController?.destroy()
        splitPaneController = null
        peekSheetController?.destroy()
        peekSheetController = null
        super.onDestroy()
        presenter.onViewDetached()
    }

    override fun onPause() {
        stopContinuousRailHaptic()
        super.onPause()
        splitPaneController?.onPause()
        peekSheetController?.onPause()
        presenter.onViewHidden(persistTabs = !fileChooserInProgress)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (customView != null && !isInPictureInPictureMode &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        ) {
            runCatching {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            }
        }
    }

    private fun updatePipParams(view: View?, active: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val builder = PictureInPictureParams.Builder().setAutoEnterEnabled(active)
        if (active && view != null) {
            val rect = Rect()
            if (view.getGlobalVisibleRect(rect) && !rect.isEmpty) {
                builder.setSourceRectHint(rect)
            }
        }
        runCatching { setPictureInPictureParams(builder.build()) }
    }

    override fun onResume() {
        super.onResume()
        splitPaneController?.onResume()
        peekSheetController?.onResume()
        if (userPreferences.tabAutoSleepMinutes > 0) {
            presenter.hibernateInactiveTabs(userPreferences.tabAutoSleepMinutes * 60_000L)
        }
        presenter.onViewResumed()
        if (::systemBarsController.isInitialized) systemBarsController.apply()
        if (::binding.isInitialized) {
            if (::uiConfiguration.isInitialized &&
                uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS
            ) {
                applyArcturusRailPreferences()
            }
            applyTabDrawerLayoutMode()
        }
        handleUrlIntent(intent)
    }

    /**
     * Routes a VIEW intent exactly once. `onResume` re-fires on every
     * foregrounding and `getIntent()` keeps returning the launch intent, so
     * without this guard each resume spawns a duplicate tab (and the console,
     * like selection, chases a stale tab).
     */
    private var lastHandledIntent: Intent? = null

    private fun handleUrlIntent(intent: Intent) {
        if (intent === lastHandledIntent) return
        lastHandledIntent = intent
        val action = intentExtractor.extractUrlFromIntent(intent) ?: return
        // Spend the launch URL in-memory so rotation/config changes cannot
        // replay it. (Process death still redelivers the task's base intent;
        // TabsRepository.initializeTabs dedupes those against restored tabs.)
        intent.data = null
        intent.removeExtra(OnboardingStarterTabs.EXTRA_URLS)
        presenter.onNewAction(action)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::systemBarsController.isInitialized) {
            systemBarsController.applyAfterWindowFocus()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (::uiConfiguration.isInitialized &&
            uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS
        ) {
            return false
        }
        menuInflater.inflate(R.menu.main, menu)
        runCatching {
            menu.javaClass
                .getDeclaredMethod("setOptionalIconsVisible", Boolean::class.javaPrimitiveType)
                .invoke(menu, true)
        }
        menuItemShare = menu.findItem(R.id.action_share)
        menuItemCopyLink = menu.findItem(R.id.action_copy)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        if (::uiConfiguration.isInitialized &&
            uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS
        ) {
            return false
        }
        menuItemShare?.isVisible = presenter.viewState.enableFullMenu
        menuItemCopyLink?.isVisible = presenter.viewState.enableFullMenu
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_new_tab -> presenter.onMenuClick(MenuSelection.NEW_TAB)
            R.id.action_incognito -> presenter.onMenuClick(MenuSelection.NEW_INCOGNITO_TAB)
            R.id.action_share -> presenter.onMenuClick(MenuSelection.SHARE)
            R.id.action_history -> presenter.onMenuClick(MenuSelection.HISTORY)
            R.id.action_downloads -> presenter.onMenuClick(MenuSelection.DOWNLOADS)
            R.id.action_find -> presenter.onMenuClick(MenuSelection.FIND)
            R.id.action_copy -> presenter.onMenuClick(MenuSelection.COPY_LINK)
            R.id.action_bookmarks -> presenter.onMenuClick(MenuSelection.BOOKMARKS)
            R.id.action_settings -> presenter.onMenuClick(MenuSelection.SETTINGS)
            R.id.action_browser_core -> openBrowserCoreChooser()
            R.id.action_add_to_homescreen -> presenter.onMenuClick(MenuSelection.ADD_TO_HOME)
            R.id.action_add_bookmark -> presenter.onMenuClick(MenuSelection.ADD_BOOKMARK)
        }
        return super.onOptionsItemSelected(item)
    }

    private fun configureArcturusOverflowMenu() {
        if (uiConfiguration.tabConfiguration != TabConfiguration.ARCTURUS) {
            return
        }
        binding.toolbar.menu.clear()
        binding.toolbar.navigationIcon = drawable(R.drawable.ic_action_more_vertical).also {
            it.tint(color(R.color.arcturus_rail_text))
        }
        binding.toolbar.setNavigationOnClickListener { showBrowserOverflowMenu() }
        binding.toolbar.setOnClickListener { showBrowserOverflowMenu() }
    }

    private fun showBrowserOverflowMenu() {
        browserMenuPopup?.dismiss()
        presenter.onBrowserMenuMoved(true)
        val menuView = buildBrowserOverflowMenuView()
        val popupWidth = resources.displayMetrics.widthPixels
            .coerceAtMost(BROWSER_MENU_MAX_WIDTH_DP.dp + (BROWSER_MENU_SCREEN_MARGIN_DP * 2).dp) -
            (BROWSER_MENU_SCREEN_MARGIN_DP * 2).dp
        browserMenuPopup = PopupWindow(
            menuView,
            popupWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
            elevation = 18.dp.toFloat()
            isOutsideTouchable = true
            setAnimationStyle(android.R.style.Animation_Dialog)
            setOnDismissListener {
                presenter.onBrowserMenuMoved(false)
                if (browserMenuPopup === this) browserMenuPopup = null
            }
        }

        val location = IntArray(2)
        binding.toolbar.getLocationOnScreen(location)
        val railPosition = activeArcturusRailPosition()
        val x = if (railPosition.isExperimental) {
            ((resources.displayMetrics.widthPixels - popupWidth) / 2).coerceAtLeast(0)
        } else if (railPosition == ArcturusRailPosition.LEFT) {
            BROWSER_MENU_SCREEN_MARGIN_DP.dp
        } else {
            resources.displayMetrics.widthPixels - popupWidth - BROWSER_MENU_SCREEN_MARGIN_DP.dp
        }
        val y = when (railPosition) {
            ArcturusRailPosition.TOP -> (location[1] + binding.toolbarLayout.height + 12.dp)
                .coerceAtMost(resources.displayMetrics.heightPixels - BROWSER_MENU_SCREEN_MARGIN_DP.dp)
            ArcturusRailPosition.BOTTOM -> (location[1] - 12.dp - binding.toolbarLayout.height)
                .coerceAtLeast(BROWSER_MENU_SCREEN_MARGIN_DP.dp)
            else -> (location[1] - 12.dp).coerceAtLeast(BROWSER_MENU_SCREEN_MARGIN_DP.dp)
        }
        browserMenuPopup?.showAtLocation(binding.root, Gravity.TOP or Gravity.START, x, y)
        menuView.alpha = 0f
        menuView.scaleX = 0.96f
        menuView.scaleY = 0.96f
        menuView.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(expressiveSpatialInterpolator)
            .start()
    }

    private fun buildBrowserOverflowMenuView(): View {
        val style = userPreferences.chromeSurfaceStyle
        val radiusPx = userPreferences.chromeCornerRadiusDp.coerceIn(0, 28).dp.toFloat()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (style != ChromeSurfaceStyle.SOLID || userPreferences.chromeCornerRadiusDp != 20) {
                background = createStyledChromeBackground(
                    baseFillColor = themeProvider.color(R.attr.colorSurfaceContainerHigh),
                    baseStrokeColor = themeProvider.color(R.attr.colorOutlineVariant),
                    cornerRadiusPx = radiusPx,
                    surfaceStyle = style,
                    opacityPercent = userPreferences.chromeSurfaceOpacity,
                    accentColor = presenter.activeSpace().accent?.previewColor,
                    strokeWidthPx = 1.dp,
                )
            } else {
                background = drawable(R.drawable.browser_overflow_menu_background)
            }
            clipToOutline = true
            elevation = 18.dp.toFloat()
            setPadding(9.dp, 9.dp, 9.dp, 9.dp)
        }

        val layout = userPreferences.railMenuLayout
        val quickActions = layout.quickActions.filter(::railActionAvailable)
        if (layout.quickActionsEnabled && quickActions.isNotEmpty()) {
            container.addView(LinearLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    42.dp
                ).apply { bottomMargin = 5.dp }
                gravity = Gravity.CENTER
                orientation = LinearLayout.HORIZONTAL
                quickActions.forEach { action -> addView(createQuickActionButton(action)) }
            })
            container.addView(createMenuDivider())
        }

        var browserCoreAdded = false
        layout.visibleOverflowActions
            .filter(::railActionAvailable)
            .forEach { action ->
                if (action == RailActionId.FEELING_LUCKY) {
                    container.addBrowserCoreMenuRow()
                    browserCoreAdded = true
                }
                container.addView(createActionMenuRow(railActionMeta(action).first, railActionContentDescription(action)) {
                    browserMenuPopup?.dismiss()
                    runConfiguredRailAction(action)
                })
            }

        // Feeling Lucky can be moved out of the overflow menu in Rail & Menu Studio. Keep the
        // core chooser available in that case, but otherwise place it exactly above that action.
        if (!browserCoreAdded) {
            container.addView(createMenuDivider())
            container.addBrowserCoreMenuRow()
        }

        return container
    }

    private fun LinearLayout.addBrowserCoreMenuRow() {
        addView(
            createActionMenuRow(
                R.drawable.ic_settings_globe,
                getString(R.string.browser_core_menu_shortcut),
                ::openBrowserCoreChooser
            )
        )
    }

    private fun openBrowserCoreChooser() {
        browserMenuPopup?.dismiss()
        startActivity(
            Intent(this, BrowserCoreChooserActivity::class.java)
                .putExtra(BrowserCoreChooserActivity.EXTRA_MANAGE_ONLY, true)
        )
    }

    /**
     * Verifies a system WebView provider is available before inflating any tab
     * content. Returns false (after showing guidance) when pages cannot render.
     */
    private fun ensureWebViewProvider(): Boolean {
        val providerAvailable = runCatching {
            // getCurrentWebViewPackage() keeps returning the package name after the
            // provider has been uninstalled for the current user, so it cannot be used
            // as a health check. CookieManager.getInstance() forces the provider to
            // initialise and throws MissingWebViewPackageException when it is unusable,
            // which is the same failure that crashed injection at #48.
            CookieManager.getInstance()
            WebViewCompat.getCurrentWebViewPackage(this) != null
        }.getOrDefault(false)
        if (providerAvailable) return true
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.webview_provider_missing_title)
            .setMessage(R.string.webview_provider_missing_message)
            .setCancelable(false)
            .setPositiveButton(R.string.webview_provider_open_settings) { _, _ ->
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                finish()
            }
            .setNegativeButton(R.string.action_cancel) { _, _ -> finish() }
            .show()
        return false
    }

    private fun createQuickActionButton(action: RailActionId): ImageButton =
        ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(40.dp, 40.dp).apply {
                marginStart = 2.dp
                marginEnd = 2.dp
            }
            background = drawable(R.drawable.browser_overflow_quick_button_background)
            contentDescription = railActionContentDescription(action)
            setPadding(8.dp, 8.dp, 8.dp, 8.dp)
            setImageResource(railActionMeta(action).first)
            setColorFilter(themeProvider.color(R.attr.colorOnSurface))
            scaleType = ImageView.ScaleType.CENTER
            isEnabled = railActionAvailable(action)
            setOnClickListener {
                browserMenuPopup?.dismiss()
                runConfiguredRailAction(action)
            }
        }

    private fun createMenuRow(
        icon: Int,
        title: Int,
        selection: MenuSelection
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = drawable(R.drawable.browser_overflow_menu_item_background)
        isClickable = true
        isFocusable = true
        setPadding(4.dp, 3.dp, 6.dp, 3.dp)
        minimumHeight = 38.dp
        addView(ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(30.dp, 30.dp)
            setPadding(6.dp, 6.dp, 6.dp, 6.dp)
            setImageResource(icon)
            setColorFilter(themeProvider.color(R.attr.colorOnSurfaceVariant))
        })
        addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = 7.dp }
            text = getString(title)
            setTextColor(themeProvider.color(R.attr.colorOnSurface))
            textSize = 15f
            maxLines = 1
            includeFontPadding = true
        })
        setOnClickListener {
            browserMenuPopup?.dismiss()
            presenter.onMenuClick(selection)
        }
    }

    private fun createActionMenuRow(icon: Int, title: String, action: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = drawable(R.drawable.browser_overflow_menu_item_background)
            isClickable = true
            isFocusable = true
            setPadding(4.dp, 3.dp, 6.dp, 3.dp)
            minimumHeight = 38.dp
            addView(ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(30.dp, 30.dp)
                setPadding(6.dp, 6.dp, 6.dp, 6.dp)
                setImageResource(icon)
                setColorFilter(themeProvider.color(R.attr.colorOnSurfaceVariant))
            })
            addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = 7.dp }
                text = title
                setTextColor(themeProvider.color(R.attr.colorOnSurface))
                textSize = 15f
                maxLines = 1
            })
            setOnClickListener {
                browserMenuPopup?.dismiss()
                action()
            }
        }

    private fun createMenuDivider(): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
                1.dp
            ).apply {
                setMargins(4.dp, 5.dp, 4.dp, 5.dp)
            }
            setBackgroundColor(themeProvider.color(R.attr.colorOutlineVariant))
            alpha = 0.7f
        }

    /**
     * @see BrowserContract.View.openBookmarkDrawer
     */
    override fun openBookmarkDrawer() {
        binding.drawerLayout.openDrawer(binding.bookmarkDrawer)
    }

    /**
     * @see BrowserContract.View.closeBookmarkDrawer
     */
    override fun closeBookmarkDrawer() {
        binding.drawerLayout.closeDrawer(binding.bookmarkDrawer)
    }

    /**
     * @see BrowserContract.View.openTabDrawer
     */
    override fun openTabDrawer() {
        binding.drawerLayout.openDrawer(binding.tabDrawer)
    }

    /**
     * @see BrowserContract.View.closeTabDrawer
     */
    override fun closeTabDrawer() {
        binding.drawerLayout.closeDrawer(binding.tabDrawer)
    }

    private fun toggleTabDrawerDirectly() {
        if (binding.drawerLayout.isDrawerOpen(binding.tabDrawer)) {
            binding.drawerLayout.closeDrawer(binding.tabDrawer, true)
        } else {
            // Set the persistent chrome state before the opening animation begins. The drawer's
            // own callbacks keep this state in sync from this point, exactly as with an edge swipe.
            presenter.onTabDrawerMoved(true)
            binding.drawerLayout.openDrawer(binding.tabDrawer, true)
        }
    }

    /**
     * @see BrowserContract.View.showToolbar
     */
    override fun showToolbar() {
        if (uiConfiguration.tabConfiguration != TabConfiguration.ARCTURUS) {
            binding.uiLayout.animate().translationY(0f).setDuration(200).start()
        }
    }

    /**
     * @see BrowserContract.View.showToolsDialog
     */
    override fun showToolsDialog(
        areAdsAllowed: Boolean,
        shouldShowAdBlockOption: Boolean,
        shouldShowElementPicker: Boolean
    ) {
        BrowserDialog.showWithIcons(
            this, getString(R.string.dialog_tools_title),
            DialogItem(
                title = R.string.site_shield_title,
                icon = R.drawable.ic_settings_shield,
                isConditionMet = shouldShowElementPicker,
                onClick = presenter::onSiteShieldClick
            ),
            DialogItem(
                title = R.string.reader_mode_action,
                icon = R.drawable.ic_settings_text,
                isConditionMet = shouldShowElementPicker,
                onClick = ::launchReaderModeFromCurrentPage
            ),
            DialogItem(
                title = R.string.offline_save_action,
                icon = R.drawable.ic_settings_download,
                isConditionMet = shouldShowElementPicker,
                onClick = ::saveCurrentPageOffline
            ),
            DialogItem(
                title = R.string.offline_archives_title,
                icon = R.drawable.ic_bookmark,
                onClick = presenter::onOfflineArchivesClick
            ),
            DialogItem(
                title = R.string.dialog_toggle_desktop,
                icon = R.drawable.ic_action_desktop,
                onClick = presenter::onToggleDesktopAgent
            ),
            DialogItem(
                title = if (areAdsAllowed) R.string.dialog_adblock_disable_for_site else R.string.dialog_adblock_enable_for_site,
                icon = R.drawable.ic_block,
                isConditionMet = shouldShowAdBlockOption,
                onClick = presenter::onToggleAdBlocking
            ),
            DialogItem(
                title = R.string.block_element,
                icon = R.drawable.ic_settings_text,
                isConditionMet = shouldShowElementPicker,
                onClick = presenter::onPickElement
            ),
            DialogItem(
                title = R.string.cookie_manager,
                icon = R.drawable.ic_settings_privacy,
                isConditionMet = shouldShowElementPicker,
                onClick = presenter::onCookieManager
            )
        )
    }

    override fun showUserAgentDialog(currentChoice: Int) {
        val choices = resources.getStringArray(R.array.user_agent)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.display_as)
            .setSingleChoiceItems(choices, (currentChoice - 1).coerceIn(0, choices.lastIndex)) { dialog, which ->
                presenter.onUserAgentChoiceSelected(which + 1)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }


    override fun showCustomUserAgentDialog(currentValue: String) {
        BrowserDialog.showEditText(
            this,
            R.string.display_as,
            R.string.agent_custom,
            currentValue,
            R.string.action_ok
        ) { presenter.onCustomUserAgentEntered(it) }
    }

    override fun showCookieManager(url: String) {
        CookieManagerSheet.newInstance(url).show(supportFragmentManager, COOKIE_MANAGER_TAG)
    }

    override fun cookieRepository(): CookieManagerRepository = cookieManagerRepository

    override fun showConsole(tabId: Int) {
        ConsoleBottomSheet.newInstance(tabId).show(supportFragmentManager, CONSOLE_TAG)
    }

    override fun showConsolePlusSheet(tabId: Int) {
        lastConsoleTabId = tabId
        ConsolePlusBottomSheet.newInstance(tabId).show(supportFragmentManager, CONSOLE_PLUS_TAG)
    }

    override fun currentWebView(): android.webkit.WebView? = presenter.currentWebViewForConsole()

    override fun currentUrl(): String = presenter.currentUrlForEditing().ifBlank { FALLBACK_URL }

    override fun elementsHtmlBeautify(): Boolean =
        getSharedPreferences("developer_settings", 0).getBoolean("elementsHtmlBeautify", true)

    override fun startElementInspector() {
        val wv = currentWebView() ?: return
        val tabId = lastConsoleTabId
        elementPickerController.startForInspector(wv, currentUrl()) { inspected ->
            lastInspectedElement = inspected
            if (tabId != -1) {
                ConsolePlusBottomSheet.newInstance(tabId, initialTab = 1)
                    .show(supportFragmentManager, CONSOLE_PLUS_TAG)
            }
        }
    }

    override fun lastInspectedElement(): ElementPickerController.InspectedElement? = lastInspectedElement

    override fun hideInspectedElement(url: String, selector: String): Boolean {
        val origin = SitePermissionStore.normalizeOrigin(url) ?: url
        val host = runCatching { origin.toUri().host }.getOrNull().orEmpty()
        if (host.isBlank() || selector.isBlank()) return false
        return runCatching {
            customFilterRepository.add("$host##$selector", CustomFilterSource.PICKER)
        }.isSuccess
    }

    override fun matchingUserScripts(url: String): List<UserScript> = presenter.matchingUserScripts(url)

    override fun runUserScriptNow(script: UserScript) {
        val wv = currentWebView() ?: return
        val combined = buildString {
            append("(function(){'use strict';try{\n")
            script.dependencies.forEach { append(it).append('\n') }
            append(script.source)
            append("\n}catch(e){console.error(e);}})();")
        }
        wv.evaluateJavascript(combined, null)
    }

    override fun editUserScript(scriptId: String) {
        startActivity(UserScriptEditorActivity.editIntent(this, scriptId))
    }

    override fun consoleTabs(): List<ConsoleBottomSheet.ConsoleHost.TabRef> =
        presenter.consoleTabs()

    override fun consoleStore(tabId: Int): ConsoleStore? =
        presenter.consoleStoreFor(tabId)

    override fun evaluateConsole(tabId: Int, code: String): Boolean =
        presenter.evaluateConsole(tabId, code)

    override fun showScreenshot(bitmap: Bitmap) {
        showScreenshotAnimation(bitmap)
        lifecycleScope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    File(cacheDir, "shared/screenshot-studio-source.png").also { it.parentFile?.mkdirs() }.apply {
                        FileOutputStream(this).use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) }
                    }
                }
                delay(SCREENSHOT_ANIMATION_DURATION_MS)
                startActivity(Intent(this@BrowserActivity, ScreenshotStudioActivity::class.java).apply {
                    putExtra(ScreenshotStudioActivity.EXTRA_PATH, file.absolutePath)
                })
            }
                .onFailure { snackbar(R.string.screenshot_failed) }
        }
    }

    override fun showScreenshotCaptureFailed() {
        snackbar(R.string.screenshot_failed)
    }

    override fun showBrowserCoreSwitchFailed() {
        snackbar(R.string.antares_switch_failed)
    }

    override fun showAntaresCrashFallback() {
        snackbar(R.string.antares_crash_fallback)
    }

    override fun openVault() {
        startActivity(Intent(this, VaultActivity::class.java))
    }

    override fun showVaultSaved() {
        snackbar(R.string.vault_saved)
    }

    override fun showVaultSaveFailed() {
        snackbar(R.string.vault_save_failed)
    }

    private fun showScreenshotAnimation(bitmap: Bitmap) {
        val contentFrame = binding.contentFrame
        if (contentFrame.width <= 0 || contentFrame.height <= 0) return

        val radius = 24.dp.toFloat()
        val outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        fun View.applyScreenshotShape() {
            this.outlineProvider = outlineProvider
            this.clipToOutline = true
            this.pivotX = contentFrame.width / 2f
            this.pivotY = contentFrame.height / 2f
        }

        val snapshot = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_XY
            applyScreenshotShape()
        }
        val whiteFilter = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.WHITE)
            alpha = 0.5f
            applyScreenshotShape()
        }

        contentFrame.addView(snapshot)
        contentFrame.addView(whiteFilter)
        if (userPreferences.hapticsEnabled && userPreferences.screenshotHapticsEnabled) {
            vibrator?.takeIf { it.hasVibrator() }?.vibrate(
                    VibrationEffect.createOneShot(
                        userPreferences.screenshotHapticDurationMs.coerceIn(50, 1000).toLong(),
                        ((255 * userPreferences.screenshotHapticIntensity.coerceIn(0, 100)) / 100)
                            .coerceIn(1, 255)
                )
            )
        }

        snapshot.animate()
            .scaleX(SCREENSHOT_SHRINK_SCALE)
            .scaleY(SCREENSHOT_SHRINK_SCALE)
            .setDuration(SCREENSHOT_ANIMATION_DURATION_MS / 2)
            .setInterpolator(expressiveEffectsInterpolator)
            .withEndAction {
                snapshot.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(SCREENSHOT_ANIMATION_DURATION_MS / 2)
                    .setInterpolator(expressiveSpatialInterpolator)
                    .withEndAction {
                        contentFrame.removeView(whiteFilter)
                        contentFrame.removeView(snapshot)
                    }
                    .start()
            }
            .start()
        whiteFilter.animate()
            .alpha(0f)
            .setDuration(SCREENSHOT_ANIMATION_DURATION_MS)
            .setInterpolator(expressiveEffectsInterpolator)
            .start()
    }

    private fun saveScreenshot(bitmap: Bitmap) {
        val fileName = "Arcturus_${System.currentTimeMillis()}.png"
        val values = android.content.ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Arcturus")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Unable to create screenshot media entry")
        try {
            contentResolver.openOutputStream(uri)?.use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            } ?: error("Unable to open screenshot output")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
        } catch (error: Throwable) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    /**
     * @see BrowserContract.View.showLocalFileBlockedDialog
     */
    override fun showLocalFileBlockedDialog() {
        BrowserDialog.showPositiveNegativeDialog(
            this,
            R.string.title_warning,
            R.string.message_blocked_local,
            positiveButton = DialogItem(title = R.string.action_allow) { presenter.onConfirmOpenLocalFile(true) },
            negativeButton = DialogItem(title = R.string.action_dont_allow) { presenter.onConfirmOpenLocalFile(false) },
            onCancel = { presenter.onConfirmOpenLocalFile(false) }
        )
    }

    /**
     * @see BrowserContract.View.showFileChooser
     */
    override fun showFileChooser(intent: Intent) {
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        fileChooserInProgress = true
        runCatching {
            fileChooserLauncher.launch(
                Intent.createChooser(intent, getString(R.string.title_file_chooser))
            )
        }.onFailure {
            fileChooserInProgress = false
            presenter.onFileChooserResult(
                androidx.activity.result.ActivityResult(RESULT_CANCELED, null)
            )
        }
    }

    /**
     * @see BrowserContract.View.showCustomView
     */
    @OptIn(markerClass = [UnstableApi::class])
    override fun showCustomView(view: View) {
        customView?.let(binding.root::removeView)
        customView = view
        customViewOriginalOrientation = requestedOrientation
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        view.setBackgroundColor(color(android.R.color.black))
        binding.root.addView(
            view,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        binding.root.bringChildToFront(view)
        binding.uiLayout.isVisible = false
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        view.requestLayout()
        view.post { updatePipParams(view, active = true) }
        if (view is AntaresMediaPlayerView) {
            // Media3 starts with controls visible. Once playback actually begins the player asks
            // us to enter immersive mode; pausing restores the title and system bars.
            view.onPlaybackActiveChanged = ::setCustomViewPlaybackActive
            setCustomViewPlaybackActive(false)
        } else {
            setCustomViewPlaybackActive(true)
        }
    }

    /**
     * @see BrowserContract.View.hideCustomView
     */
    @OptIn(markerClass = [UnstableApi::class])
    override fun hideCustomView() {
        updatePipParams(null, active = false)
        (customView as? AntaresMediaPlayerView)?.onPlaybackActiveChanged = null
        setCustomViewPlaybackActive(false)
        customView?.let(binding.root::removeView)
        customView = null
        binding.uiLayout.isVisible = true
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
        requestedOrientation = customViewOriginalOrientation
    }

    private fun setCustomViewPlaybackActive(active: Boolean) {
        customViewHidSystemUi = active
        if (::systemBarsController.isInitialized) {
            systemBarsController.setImmersiveHidden(immersiveFullscreen || active)
        }
    }

    /**
     * @see BrowserContract.View.clearSearchFocus
     */
    override fun clearSearchFocus() {
        binding.search.clearFocus()
    }

    /** Opens the address overlay and transfers focus to its editor. */
    override fun focusAddressBar() {
        showAddressOverlay()
    }

    override fun launchQrScanner() {
        qrScannerLauncher.launch(Intent(this, QrScannerActivity::class.java))
    }

    private fun installUrlRailGestures() {
        val rail = binding.verticalUrlText?.parent as? View ?: return
        var downY = 0f
        var downX = 0f
        var dragProgress = 0f
        var gestureMoved = false
        var pendingTapView: View? = null
        var fallbackPerformedClick = false
        val doubleTapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val action = userPreferences.railDoubleTapAction
                    if (action != GestureAction.NONE) {
                        executeGestureAction(action)
                        return true
                    }
                    return false
                }
            },
        )
        val interruptedTapFallback = Runnable {
            val target = pendingTapView ?: return@Runnable
            pendingTapView = null
            fallbackPerformedClick = true
            target.performClick()
        }
        fun cancelInterruptedTapFallback() {
            mainHandler.removeCallbacks(interruptedTapFallback)
            pendingTapView = null
        }
        val listener = View.OnTouchListener { view, event ->
            if (doubleTapDetector.onTouchEvent(event)) {
                cancelInterruptedTapFallback()
                return@OnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelInterruptedTapFallback()
                    downY = event.rawY
                    downX = event.rawX
                    dragProgress = 0f
                    gestureMoved = false
                    fallbackPerformedClick = false
                    pendingTapView = view
                    mainHandler.postDelayed(
                        interruptedTapFallback,
                        URL_RAIL_INTERRUPTED_TAP_FALLBACK_MS,
                    )
                    urlRailTransition = null
                    tabPager.cancelVerticalTabSwitch()
                    rail.animate().cancel()
                    rail.animate()
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .setDuration(120L)
                        .setInterpolator(expressiveEffectsInterpolator)
                        .start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - downY
                    val dx = event.rawX - downX
                    val direction = if (dy < 0f) 1 else -1
                    val boundSwipeAction = if (direction > 0) {
                        userPreferences.railSwipeUpAction
                    } else {
                        userPreferences.railSwipeDownAction
                    }
                    if (boundSwipeAction == GestureAction.SWITCH_TAB &&
                        abs(dy) > URL_RAIL_DRAG_START_DP.dp &&
                        abs(dy) > abs(dx) * 1.15f
                    ) {
                        gestureMoved = true
                        cancelInterruptedTapFallback()
                        val transition = urlRailTransition
                            ?.takeIf { it.direction == direction }
                            ?: presenter.previewUrlBarSwipeTab(direction)
                        if (transition != null) {
                            urlRailTransition = transition
                            dragProgress = (abs(dy) / URL_RAIL_SWIPE_THRESHOLD_DP.dp.toFloat())
                                .coerceIn(0f, 0.98f)
                            tabPager.previewVerticalTabSwitch(
                                currentId = transition.currentId,
                                targetId = transition.targetId,
                                direction = direction,
                                progress = dragProgress
                            )
                            continueRailHaptic(dragProgress)
                        }
                    } else if (boundSwipeAction != GestureAction.SWITCH_TAB &&
                        abs(dy) > URL_RAIL_SWIPE_THRESHOLD_DP.dp &&
                        abs(dy) > abs(dx) * 1.2f
                    ) {
                        gestureMoved = true
                        cancelInterruptedTapFallback()
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val dy = event.rawY - downY
                    val dx = event.rawX - downX
                    cancelInterruptedTapFallback()
                    rail.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(expressiveSpatialInterpolator)
                        .start()
                    val upDirection = if (dy < 0f) 1 else -1
                    val boundUpAction = if (upDirection > 0) {
                        userPreferences.railSwipeUpAction
                    } else {
                        userPreferences.railSwipeDownAction
                    }
                    if (boundUpAction != GestureAction.SWITCH_TAB &&
                        abs(dy) > URL_RAIL_SWIPE_THRESHOLD_DP.dp &&
                        abs(dy) > abs(dx) * 1.2f
                    ) {
                        tabPager.cancelVerticalTabSwitch()
                        urlRailTransition = null
                        executeGestureAction(boundUpAction, upDirection)
                        return@OnTouchListener true
                    }
                    val transition = urlRailTransition
                    if (transition != null && dragProgress >= URL_RAIL_COMMIT_PROGRESS) {
                        stopContinuousRailHaptic()
                        animateUrlRailTabSwitch(rail, transition.direction)
                        fadePixelHaptic()
                        tabPager.commitVerticalTabSwitch(
                            targetId = transition.targetId,
                            direction = transition.direction
                        ) {
                            presenter.commitUrlBarSwipeTab(transition.targetId)
                        }
                    } else if (abs(dy) > URL_RAIL_SWIPE_THRESHOLD_DP.dp &&
                        abs(dy) > abs(dx) * 1.2f
                    ) {
                        val direction = if (dy < 0f) 1 else -1
                        val quickTransition = presenter.previewUrlBarSwipeTab(direction)
                        if (quickTransition != null) {
                            stopContinuousRailHaptic()
                            animateUrlRailTabSwitch(rail, direction)
                            fadePixelHaptic()
                            tabPager.previewVerticalTabSwitch(
                                currentId = quickTransition.currentId,
                                targetId = quickTransition.targetId,
                                direction = direction,
                                progress = 0.2f
                            )
                            tabPager.commitVerticalTabSwitch(
                                targetId = quickTransition.targetId,
                                direction = direction
                            ) {
                                presenter.commitUrlBarSwipeTab(quickTransition.targetId)
                            }
                        }
                    } else {
                        tabPager.cancelVerticalTabSwitch()
                        urlRailTransition = null
                        if (view is com.arcturus.browser.browser.ui.UrlRailTextView) {
                            return@OnTouchListener fallbackPerformedClick
                        }
                        if (!fallbackPerformedClick) view.performClick()
                        return@OnTouchListener true
                    }
                    urlRailTransition = null
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    stopContinuousRailHaptic()
                    // A remote SurfaceControl input transfer can cancel a stationary host tap.
                    // Leave its short fallback armed. A genuine drag already cancelled it above.
                    if (gestureMoved) cancelInterruptedTapFallback()
                    tabPager.cancelVerticalTabSwitch()
                    urlRailTransition = null
                    rail.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(expressiveSpatialInterpolator)
                        .start()
                    true
                }

                else -> true
            }
        }
        rail.setOnTouchListener(listener)
        (binding.verticalUrlText as? com.arcturus.browser.browser.ui.UrlRailTextView)
            ?.setAccessibleTouchDelegate { view, event -> listener.onTouch(view, event) }
    }

    private fun animateUrlRailTabSwitch(view: View, direction: Int) {
        val distance = 10.dp.toFloat() * direction
        view.animate().cancel()
        view.translationY = -distance
        view.alpha = 0.72f
        view.animate()
            .translationY(0f)
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(expressiveSpatialInterpolator)
            .start()
    }

    private fun continueRailHaptic(progress: Float) {
        if (!userPreferences.hapticsEnabled || !userPreferences.railHapticsEnabled) return
        railHapticLastMovementAt = System.currentTimeMillis()
        if (!railHapticActive) {
            val progressCurve = if (userPreferences.railHapticCurve == 1) {
                val eased = progress.coerceIn(0f, 1f)
                eased * eased * (3f - 2f * eased)
            } else {
                progress.coerceIn(0f, 1f)
            }
            val intensity = userPreferences.railHapticsIntensity.coerceIn(0, 100) / 100f
            val amplitude = ((32 + (progressCurve * 112f)) * intensity)
                .roundToInt().coerceIn(1, 180)
            vibrator?.takeIf { it.hasVibrator() }?.vibrate(
                VibrationEffect.createOneShot(RAIL_HAPTIC_MAX_DURATION_MS, amplitude)
            )
            railHapticActive = true
        }
        mainHandler.removeCallbacks(railHapticStopRunnable)
        mainHandler.postDelayed(railHapticStopRunnable, RAIL_HAPTIC_IDLE_TIMEOUT_MS)
    }

    private fun stopContinuousRailHaptic() {
        mainHandler.removeCallbacks(railHapticStopRunnable)
        if (railHapticActive) {
            vibrator?.cancel()
            railHapticActive = false
        }
    }

    private fun fadePixelHaptic() {
        if (!userPreferences.hapticsEnabled ||
            !userPreferences.railHapticsEnabled ||
            !userPreferences.railCompletionHapticsEnabled
        ) return
        val intensity = userPreferences.railCompletionHapticsIntensity.coerceIn(0, 100) / 100f
        vibrator?.vibrate(
            VibrationEffect.createWaveform(
                longArrayOf(0L, 18L, 32L, 14L, 38L, 8L),
                intArrayOf(
                    (145 * intensity).roundToInt(),
                    0,
                    (88 * intensity).roundToInt(),
                    0,
                    (34 * intensity).roundToInt(),
                    0
                ),
                -1
            )
        )
    }

    override fun renderState(viewState: BrowserViewState) {
        renderState(viewState.asPartial())
    }

    fun renderState(viewState: PartialBrowserViewState) {
        viewState.displayUrl?.let { displayUrl ->
            if (!binding.search.hasFocus()) {
                binding.search.setText(displayUrl)
            }
            binding.verticalUrlText?.text = displayUrl
        }
        viewState.progress?.let {
            binding.progressView.progress = it
            binding.progressView.isVisible = it in 1..99
        }
        viewState.isRefresh?.let {
            binding.settingsButton?.setImageResource(
                if (it) R.drawable.ic_action_refresh else R.drawable.ic_action_delete
            )
            if (uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
                configureSearchRefreshOrUtilityButton()
            } else {
                binding.searchRefresh.setImageResource(
                    if (it) R.drawable.ic_action_refresh else R.drawable.ic_action_delete
                )
            }
        }
        viewState.isBackEnabled?.let { binding.actionBack.isEnabled = it }
        viewState.isForwardEnabled?.let { binding.actionForward.isEnabled = it }
        viewState.isBookmarked?.let {
            binding.actionAddBookmark.isSelected = it
        }
        viewState.sslState?.let {
            binding.searchSslStatus.setImageDrawable(createSslDrawableForState(it))
            binding.searchSslStatus.isVisible = binding.searchSslStatus.drawable != null
        }
        viewState.bookmarks?.let(::updateBookmarkList)
        viewState.findInPage?.let { query ->
            val shouldShowFind = query.isNotEmpty() || binding.findBar.isVisible && binding.findQuery.hasFocus()
            binding.findBar.isVisible = shouldShowFind
            if (binding.findQuery.text.toString() != query) {
                binding.findQuery.setText(query)
            }
            if (!shouldShowFind) {
                binding.findQuery.clearFocus()
                inputMethodManager.hideSoftInputFromWindow(binding.findQuery.windowToken, 0)
            }
        }
        val suggestionsAdapter = binding.search.adapter as? SuggestionsAdapter
        suggestionsAdapter?.refreshBookmarks()
    }

    private fun updateBookmarkList(bookmarks: List<Bookmark>) {
        currentBookmarks = bookmarks
        val query = bookmarkQuery.trim().lowercase()
        bookmarksAdapter.manualReorderEnabled = isManualBookmarkOrder()
        bookmarksAdapter.submitList(
            if (query.isBlank()) bookmarks else bookmarks.filter {
                it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
            }
        )
    }

    private fun isManualBookmarkOrder(): Boolean =
        userPreferences.bookmarkSortOrder == BookmarkSortOrder.MANUAL &&
            bookmarkQuery.trim().isBlank()

    private fun attachBookmarkReorderHelper() {
        bookmarkTouchHelper?.attachToRecyclerView(null)
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun isLongPressDragEnabled(): Boolean = false

            override fun isItemViewSwipeEnabled(): Boolean = false

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                if (!isManualBookmarkOrder()) return 0
                val item = bookmarksAdapter.currentList.getOrNull(viewHolder.bindingAdapterPosition)
                if (item !is Bookmark.Entry) return 0
                return super.getMovementFlags(recyclerView, viewHolder)
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                val fromItem = bookmarksAdapter.currentList.getOrNull(from)
                val toItem = bookmarksAdapter.currentList.getOrNull(to)
                // Only reorder entries amongst themselves, keep folders in place.
                if (fromItem !is Bookmark.Entry || toItem !is Bookmark.Entry) return false
                bookmarkDragOrderedList = bookmarksAdapter.moveItem(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                bookmarkDragOrderedList?.let { ordered ->
                    bookmarkDragOrderedList = null
                    presenter.onBookmarksReordered(ordered)
                }
            }
        }
        bookmarkTouchHelper = ItemTouchHelper(callback)
        bookmarkTouchHelper?.attachToRecyclerView(binding.bookmarkListView)
    }

    override fun renderTabs(tabs: List<TabViewState>) {
        tabsAdapter.submitList(tabs)
        updateSpaceChip()
        if (::railAutoHideController.isInitialized) {
            railAutoHideController.resetForNewPage()
        }
        if (uiConfiguration.tabConfiguration == TabConfiguration.DRAWER_BOTTOM ||
            uiConfiguration.tabConfiguration == TabConfiguration.ARCTURUS) {
            binding.tabCountView.updateTabCount(tabs.size)
        }
    }

    override fun showAddBookmarkDialog(title: String, url: String, folders: List<String>) {
        withBookmarkFavicon(title, url) { icon, showReset, onPickIcon ->
            arcturusDialogBuilder.showAddBookmarkDialog(
                activity = this,
                currentTitle = title,
                currentUrl = url,
                folders = folders,
                initialIcon = icon,
                showReset = showReset,
                onPickIcon = onPickIcon,
                onSave = { dialogTitle, dialogUrl, folder, iconBitmap, clearIcon ->
                    presenter.onBookmarkConfirmed(dialogTitle, dialogUrl, folder, iconBitmap, clearIcon)
                }
            )
        }
    }

    private fun withBookmarkFavicon(
        title: String,
        url: String,
        onReady: (icon: Bitmap, showReset: Boolean, onPickIcon: ((Bitmap?) -> Unit) -> Unit) -> Unit
    ) {
        dialogDisposables.add(
            faviconModel.faviconForUrl(url, title.ifBlank { url })
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe { icon ->
                    onReady(icon, faviconModel.hasCustomIcon(url)) { setter ->
                        bookmarkIconSetter = setter
                        bookmarkIconPickerLauncher.launch("image/*")
                    }
                }
        )
    }

    private fun <E> linkActionItems(
        newTab: E,
        backgroundTab: E,
        incognitoTab: E,
        share: E,
        copyLink: E,
        @StringRes copyTitle: Int = R.string.action_copy,
        onSelect: (E) -> Unit
    ): Array<DialogItem> = arrayOf(
        DialogItem(title = R.string.dialog_open_new_tab) { onSelect(newTab) },
        DialogItem(title = R.string.dialog_open_background_tab) { onSelect(backgroundTab) },
        DialogItem(title = R.string.dialog_open_incognito_tab, isConditionMet = !isIncognito()) { onSelect(incognitoTab) },
        DialogItem(title = R.string.action_share) { onSelect(share) },
        DialogItem(title = copyTitle) { onSelect(copyLink) }
    )

    override fun showBookmarkOptionsDialog(bookmark: Bookmark.Entry) {
        val manualMode = userPreferences.bookmarkSortOrder == BookmarkSortOrder.MANUAL
        BrowserDialog.show(
            this, R.string.dialog_bookmark,
            *linkActionItems(
                BrowserContract.BookmarkOptionEvent.NEW_TAB,
                BrowserContract.BookmarkOptionEvent.BACKGROUND_TAB,
                BrowserContract.BookmarkOptionEvent.INCOGNITO_TAB,
                BrowserContract.BookmarkOptionEvent.SHARE,
                BrowserContract.BookmarkOptionEvent.COPY_LINK
            ) { presenter.onBookmarkOptionClick(bookmark, it) },
            DialogItem(title = R.string.dialog_remove_bookmark) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.REMOVE)
            },
            DialogItem(title = R.string.action_edit) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.EDIT)
            },
            DialogItem(title = R.string.bookmark_move_up, isConditionMet = manualMode) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.MOVE_UP)
            },
            DialogItem(title = R.string.bookmark_move_down, isConditionMet = manualMode) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.MOVE_DOWN)
            },
            DialogItem(title = R.string.bookmark_move_to_top, isConditionMet = manualMode) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.MOVE_TO_TOP)
            },
            DialogItem(title = R.string.bookmark_move_to_bottom, isConditionMet = manualMode) {
                presenter.onBookmarkOptionClick(bookmark, BrowserContract.BookmarkOptionEvent.MOVE_TO_BOTTOM)
            }
        )
    }

    override fun showEditBookmarkDialog(title: String, url: String, folder: String, folders: List<String>) {
        withBookmarkFavicon(title, url) { icon, showReset, onPickIcon ->
            arcturusDialogBuilder.showEditBookmarkDialog(
                activity = this,
                currentTitle = title,
                currentUrl = url,
                currentFolder = folder,
                folders = folders,
                initialIcon = icon,
                showReset = showReset,
                onPickIcon = onPickIcon,
                onSave = { dialogTitle, dialogUrl, dialogFolder, iconBitmap, clearIcon ->
                    presenter.onBookmarkEditConfirmed(dialogTitle, dialogUrl, dialogFolder, iconBitmap, clearIcon)
                }
            )
        }
    }

    override fun showFolderOptionsDialog(folder: Bookmark.Folder) {
        BrowserDialog.show(
            this, R.string.dialog_folder,
            DialogItem(title = R.string.action_rename) {
                presenter.onFolderOptionClick(folder, BrowserContract.FolderOptionEvent.RENAME)
            },
            DialogItem(title = R.string.dialog_remove_folder) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.bookmark_delete_folder_confirm_title)
                    .setMessage(getString(R.string.bookmark_delete_folder_confirm_message, folder.title))
                    .setPositiveButton(R.string.action_delete) { _, _ ->
                        presenter.onFolderOptionClick(folder, BrowserContract.FolderOptionEvent.REMOVE)
                    }
                    .setNegativeButton(R.string.action_cancel, null)
                    .resizeAndShow()
            }
        )
    }

    override fun showEditFolderDialog(title: String) {
        BrowserDialog.showEditText(
            this, R.string.title_rename_folder, R.string.hint_title, title, R.string.action_ok
        ) { presenter.onBookmarkFolderRenameConfirmed(title, it) }
    }

    override fun showDownloadOptionsDialog(download: DownloadEntry) {
        BrowserDialog.show(
            this, download.title,
            DialogItem(title = R.string.download_inspect_verify) {
                inspectDownload(download)
            },
            DialogItem(title = R.string.dialog_delete_download) {
                presenter.onDownloadOptionClick(download, BrowserContract.DownloadOptionEvent.DELETE)
            },
            DialogItem(title = R.string.dialog_delete_all_downloads) {
                presenter.onDownloadOptionClick(download, BrowserContract.DownloadOptionEvent.DELETE_ALL)
            }
        )
    }

    private fun inspectDownload(download: DownloadEntry) {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                val dir = java.io.File(userPreferences.downloadDirectory)
                val file = java.io.File(dir, download.title).takeIf { it.isFile }
                com.arcturus.browser.download.DownloadInspector.inspectLocalFile(
                    file = file,
                    url = download.url,
                    fileName = download.title,
                    mimeType = null,
                    malwareDatabase = localMalwareDatabase,
                )
            }
            val verdictText = when (report.malwareStatus) {
                com.arcturus.browser.download.LocalMalwareStatus.CLEAN -> getString(R.string.download_guard_clean)
                com.arcturus.browser.download.LocalMalwareStatus.FLAGGED -> getString(R.string.download_guard_flagged)
                com.arcturus.browser.download.LocalMalwareStatus.DEFINITIONS_MISSING -> getString(R.string.download_guard_no_defs)
                com.arcturus.browser.download.LocalMalwareStatus.FILE_MISSING -> getString(R.string.download_guard_file_missing)
            }
            val details = buildString {
                appendLine(getString(R.string.download_guard_origin, report.originHost))
                appendLine(getString(R.string.download_guard_verdict, verdictText))
                report.sha256?.let { appendLine("SHA-256: $it") }
                if (report.riskFlags.isNotEmpty()) {
                    appendLine()
                    report.riskFlags.forEach { appendLine("• $it") }
                }
            }
            MaterialAlertDialogBuilder(this@BrowserActivity)
                .setTitle(report.fileName)
                .setMessage(details)
                .setPositiveButton(R.string.action_ok, null)
                .setNegativeButton(R.string.download_guard_quarantine) { _, _ ->
                    val dir = java.io.File(userPreferences.downloadDirectory)
                    java.io.File(dir, download.title).delete()
                    presenter.onDownloadOptionClick(download, BrowserContract.DownloadOptionEvent.DELETE)
                    snackbar(R.string.download_guard_quarantined)
                }
                .resizeAndShow()
        }
    }

    private fun maybeShowFirstRunDonationDialog() {
        val preferences = getSharedPreferences(DonationPromptPreferences.FILE_NAME, MODE_PRIVATE)
        if (preferences.getBoolean(DonationPromptPreferences.KEY_SHOWN, false) || isIncognito()) {
            return
        }

        preferences.edit { putBoolean(DonationPromptPreferences.KEY_SHOWN, true) }
        mainHandler.post {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.donation_prompt_title)
                .setMessage(R.string.donation_prompt_message)
                .setPositiveButton(R.string.action_donate) { _, _ -> openUrlInOwnBrowser(KO_FI_URL) }
                .setNegativeButton(R.string.action_not_now, null)
                .resizeAndShow()
        }
    }

    override fun showHistoryOptionsDialog(historyEntry: HistoryEntry) {
        BrowserDialog.show(
            this, R.string.dialog_history_long_press,
            *linkActionItems(
                BrowserContract.HistoryOptionEvent.NEW_TAB,
                BrowserContract.HistoryOptionEvent.BACKGROUND_TAB,
                BrowserContract.HistoryOptionEvent.INCOGNITO_TAB,
                BrowserContract.HistoryOptionEvent.SHARE,
                BrowserContract.HistoryOptionEvent.COPY_LINK
            ) { presenter.onHistoryOptionClick(historyEntry, it) },
            DialogItem(title = R.string.dialog_remove_from_history) {
                presenter.onHistoryOptionClick(historyEntry, BrowserContract.HistoryOptionEvent.REMOVE)
            }
        )
    }

    override fun showFindInPageDialog() {
        binding.findBar.isVisible = true
        binding.findQuery.requestFocus()
        binding.findQuery.setSelection(binding.findQuery.text.length)
        inputMethodManager.showSoftInput(binding.findQuery, 0)
    }

    override fun speakPageText(text: String) {
        if (text.isBlank()) {
            snackbar(R.string.text_to_speech_no_text)
            return
        }
        if (textToSpeech?.isSpeaking == true) {
            textToSpeech?.stop()
            pendingSpeechText = null
            snackbar(R.string.text_to_speech_stopped)
            return
        }

        pendingSpeechText = text
        if (textToSpeech == null) {
            textToSpeechReady = false
            textToSpeech = TextToSpeech(this) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    textToSpeechReady = true
                    pendingSpeechText?.also {
                        pendingSpeechText = null
                        enqueueSpeech(it)
                    }
                } else {
                    pendingSpeechText = null
                    snackbar(R.string.text_to_speech_unavailable)
                }
            }
        } else if (textToSpeechReady) {
            pendingSpeechText = null
            enqueueSpeech(text)
        }
    }

    private fun enqueueSpeech(text: String) {
        val engine = textToSpeech ?: return
        val chunks = text
            .split(Regex("(?<=[.!?])\\s+"))
            .fold(mutableListOf<String>()) { result, sentence ->
                var remaining = sentence.trim()
                while (remaining.length > TTS_CHUNK_LENGTH) {
                    result += remaining.take(TTS_CHUNK_LENGTH)
                    remaining = remaining.drop(TTS_CHUNK_LENGTH).trimStart()
                }
                if (remaining.isNotBlank()) {
                    val current = result.lastOrNull().orEmpty()
                    if (current.length + remaining.length + 1 <= TTS_CHUNK_LENGTH) {
                        if (result.isEmpty()) result += remaining
                        else result[result.lastIndex] = "$current $remaining"
                    } else {
                        result += remaining
                    }
                }
                result
            }
        chunks.forEachIndexed { index, chunk ->
            engine.speak(
                chunk,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                "arcturus-read-aloud-$index"
            )
        }
        snackbar(R.string.text_to_speech_started)
    }

    override fun showLinkLongPressDialog(longPress: LongPress) {
        BrowserDialog.show(
            this, longPress.targetUrl,
            *linkActionItems(
                BrowserContract.LinkLongPressEvent.NEW_TAB,
                BrowserContract.LinkLongPressEvent.BACKGROUND_TAB,
                BrowserContract.LinkLongPressEvent.INCOGNITO_TAB,
                BrowserContract.LinkLongPressEvent.SHARE,
                BrowserContract.LinkLongPressEvent.COPY_LINK,
                copyTitle = R.string.dialog_copy_link
            ) { presenter.onLinkLongPressEvent(longPress, it) },
            DialogItem(title = R.string.dialog_copy_clean_link) {
                presenter.onLinkLongPressEvent(longPress, BrowserContract.LinkLongPressEvent.COPY_CLEAN_LINK)
            },
            DialogItem(title = R.string.split_pane_open_link) {
                presenter.onLinkLongPressEvent(longPress, BrowserContract.LinkLongPressEvent.SPLIT_PANE)
            },
            DialogItem(
                title = R.string.peek_link_action,
                isConditionMet = userPreferences.isPeekActive && !longPress.targetUrl.isNullOrBlank(),
            ) {
                longPress.targetUrl?.let(::openPeekSheet)
            }
        )
    }

    override fun showImageLongPressDialog(longPress: LongPress) {
        BrowserDialog.show(
            this, longPress.targetUrl,
            *linkActionItems(
                BrowserContract.ImageLongPressEvent.NEW_TAB,
                BrowserContract.ImageLongPressEvent.BACKGROUND_TAB,
                BrowserContract.ImageLongPressEvent.INCOGNITO_TAB,
                BrowserContract.ImageLongPressEvent.SHARE,
                BrowserContract.ImageLongPressEvent.COPY_LINK,
                copyTitle = R.string.dialog_copy_link
            ) { presenter.onImageLongPressEvent(longPress, it) },
            DialogItem(title = R.string.dialog_download_image) {
                presenter.onImageLongPressEvent(longPress, BrowserContract.ImageLongPressEvent.DOWNLOAD)
            }
        )
    }

    /**
     * @see BrowserContract.View.showCloseBrowserDialog
     */
    override fun showCloseBrowserDialog(id: Int) {
        val density = resources.displayMetrics.density
        val iconColor = MaterialColors.getColor(this, R.attr.iconColor, android.graphics.Color.WHITE)
        val textColor = MaterialColors.getColor(this, R.attr.colorOnSurface, android.graphics.Color.WHITE)

        data class TabManagementAction(
            val titleRes: Int,
            val iconRes: Int,
            val onClick: () -> Unit,
        )

        val closeCurrentTab = TabManagementAction(R.string.close_tab, R.drawable.ic_peek_close) {
            presenter.onCloseBrowserEvent(id, BrowserContract.CloseTabEvent.CLOSE_CURRENT)
        }
        val closeOtherTabs = TabManagementAction(R.string.close_other_tabs, R.drawable.ic_action_close) {
            presenter.onCloseBrowserEvent(id, BrowserContract.CloseTabEvent.CLOSE_OTHERS)
        }
        val closeAllTabs = TabManagementAction(R.string.close_all_tabs, R.drawable.ic_action_delete) {
            presenter.onCloseBrowserEvent(id, BrowserContract.CloseTabEvent.CLOSE_ALL)
        }

        val otherActions = buildList {
            if (presenter.spaces().size > 1) {
                add(
                    TabManagementAction(R.string.tab_move_to_space, R.drawable.ic_action_home) {
                        showMoveTabToSpaceDialog(id)
                    }
                )
            }
            add(
                TabManagementAction(R.string.settings_tab_drawer_layout, R.drawable.ic_action_tab_grid) {
                    val modes = TabDrawerLayoutMode.entries
                    val next = modes[(userPreferences.tabDrawerLayoutMode.ordinal + 1) % modes.size]
                    userPreferences.tabDrawerLayoutMode = next
                    applyTabDrawerLayoutMode()
                }
            )
            add(
                TabManagementAction(
                    if (presenter.isTabMuted(id)) R.string.media_hub_unmute_tab else R.string.media_hub_mute_tab,
                    R.drawable.ic_settings_audio,
                ) {
                    val muted = presenter.toggleTabMute(id)
                    currentWebView()?.evaluateJavascript(
                        com.arcturus.browser.audio.MediaHubScripts.applyTabMediaStateJs(
                            muted = muted,
                            playbackRate = presenter.tabPlaybackRate(id),
                        ),
                        null,
                    )
                }
            )
            add(TabManagementAction(R.string.tab_media_short, R.drawable.ic_music_note) { showMediaHubDialog() })
            add(
                TabManagementAction(
                    R.string.tab_split_short,
                    R.drawable.ic_peek_minimize,
                ) {
                    if (splitPaneController?.isOpen == true) {
                        splitPaneController?.close()
                    } else {
                        openInSplitPane(presenter.viewState.displayUrl.ifBlank { FALLBACK_URL })
                    }
                }
            )
            add(TabManagementAction(R.string.web_clipper_title, R.drawable.ic_action_book) { showWebClipperDialog() })
            add(TabManagementAction(R.string.tab_screenshot_short, R.drawable.ic_action_screenshot) { captureFullPageScreenshot() })
            if (userPreferences.isWatchpinsActive) {
                add(TabManagementAction(R.string.tab_pin_short, R.drawable.ic_action_star) { pinElementToHomepage() })
            }
            if (userPreferences.isCrystallizeActive) {
                add(TabManagementAction(R.string.crystallize_trail_action, R.drawable.ic_rich_card_memory) { crystallizeTrailBranch(id) })
            }
            add(TabManagementAction(R.string.tab_feeds_short, R.drawable.ic_action_compass) { showRssFeedDialog() })
            add(TabManagementAction(R.string.focus_mode_title, R.drawable.ic_action_rocket) { showFocusModeDialog() })
            add(TabManagementAction(R.string.tab_panic_burn_short, R.drawable.ic_block) { panicBurnSession() })
            add(TabManagementAction(R.string.tab_recent_short, R.drawable.ic_history) { showRecentlyClosedTabsDialog() })
            add(
                TabManagementAction(R.string.tab_hibernate_short, R.drawable.ic_frozen) {
                    val count = presenter.hibernateInactiveTabs(0L)
                    snackbar(getString(R.string.tab_hibernate_result, count))
                }
            )
        }

        lateinit var dialog: android.app.Dialog

        fun squareButton(action: TabManagementAction, tall: Boolean): com.google.android.material.card.MaterialCardView =
            com.google.android.material.card.MaterialCardView(this).apply {
                radius = 16 * density
                cardElevation = 0f
                strokeWidth = (1 * density).toInt()
                strokeColor = MaterialColors.getColor(this, R.attr.dividerColor, android.graphics.Color.GRAY)
                setCardBackgroundColor(MaterialColors.getColor(this, R.attr.colorSurfaceContainer, android.graphics.Color.DKGRAY))
                isClickable = true
                isFocusable = true
                foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(android.graphics.Color.argb(48, 255, 255, 255)),
                    null,
                    null,
                )
                setOnClickListener {
                    dialog.dismiss()
                    action.onClick()
                }

                val content = LinearLayout(this@BrowserActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
                }
                val iconSizePx = (24 * density).toInt()
                val iconView = android.widget.ImageView(this@BrowserActivity).apply {
                    setImageResource(action.iconRes)
                    imageTintList = android.content.res.ColorStateList.valueOf(iconColor)
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    contentDescription = null
                }
                content.addView(iconView, LinearLayout.LayoutParams(iconSizePx, iconSizePx))
                val label = TextView(this@BrowserActivity).apply {
                    text = getString(action.titleRes)
                    textSize = 11f
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTextColor(textColor)
                    includeFontPadding = false
                    val gap = (2 * density).toInt()
                    setPadding(0, 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = gap }
                }
                content.addView(label)
                addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }

        fun GridLayout.addSquare(action: TabManagementAction, heightDp: Float) {
            val button = squareButton(action, heightDp > 60f)
            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
            ).apply {
                width = 0
                height = (heightDp * density).toInt()
                val gap = (8 * density).toInt()
                setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
            }
            button.layoutParams = params
            addView(button)
        }

        val closeRow = GridLayout(this).apply {
            columnCount = 3
            rowCount = 1
            addSquare(closeCurrentTab, 56f)
            addSquare(closeOtherTabs, 56f)
            addSquare(closeAllTabs, 56f)
        }

        val grid = GridLayout(this).apply {
            columnCount = 3
            otherActions.forEach { action -> addSquare(action, 92f) }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * density).toInt(), (4 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
            addView(closeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * density).toInt()
            })
        }

        dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(
                getString(
                    R.string.dialog_title_tab_management,
                    tabPager.estimatedMemoryForTab(id)
                )
            )
            .setView(root)
            .setNegativeButton(R.string.action_cancel, null)
            .create()

        dialog.show()
        val screenWidth = resources.displayMetrics.widthPixels
        val sideInset = (8 * density).toInt()
        dialog.window?.setLayout(
            (screenWidth - 2 * sideInset).coerceAtLeast((350 * density).toInt()),
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    override fun showSslDialog(sslCertificateInfo: SslCertificateInfo) {
        val url = presenter.viewState.displayUrl
        val profile = siteShieldStore.profileFor(url)
        val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            currentWebView()?.certificate?.x509Certificate?.encoded
        } else {
            null
        }
        val fingerprint = certBytes?.let(com.arcturus.browser.security.PrivacyUrlGuard::formatCertificateFingerprint)
        if (fingerprint == null) {
            showSslCertificateDialog(sslCertificateInfo)
            return
        }
        val pinStatus = when (profile.pinnedCertSha256) {
            null -> getString(R.string.cert_pin_not_pinned)
            fingerprint -> getString(R.string.cert_pin_verified)
            else -> getString(R.string.cert_pin_mismatch)
        }
        val msg = getString(
            R.string.cert_audit_message,
            sslCertificateInfo.issuedToCommonName,
            sslCertificateInfo.issuedByCommonName,
            fingerprint,
            pinStatus,
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_site_info)
            .setMessage(msg)
            .setPositiveButton(
                if (profile.pinnedCertSha256 == null) R.string.cert_pin_action else R.string.cert_unpin_action,
            ) { _, _ ->
                siteShieldStore.setPinnedCertSha256(url, if (profile.pinnedCertSha256 == null) fingerprint else null)
                snackbar(if (profile.pinnedCertSha256 == null) R.string.cert_pin_saved else R.string.cert_pin_removed)
            }
            .setNeutralButton(R.string.action_ok, null)
            .resizeAndShow()
    }

    override fun showSiteShieldDialog(
        url: String,
        currentEngine: BrowserCore,
        adsAllowed: Boolean,
    ) {
        val sslInfo = presenter.currentSslCertificateInfo()
        SiteShieldDialog.show(
            activity = this,
            url = url,
            defaultCore = presenter.defaultBrowserCore(),
            profile = siteShieldStore.profileFor(url),
            adsAllowed = adsAllowed,
            globalJsEnabled = userPreferences.javaScriptEnabled,
            globalBlockThirdPartyCookies = userPreferences.blockThirdPartyCookiesEnabled,
            activeUserScriptCount = presenter.activeUserScriptCount(url),
            hasSslInfo = sslInfo != null,
            allowEngineSelection = !presenter.forceSameEngine(),
            onSelectEngine = { core -> presenter.onSiteEngineSelected(url, core) },
            onToggleAds = presenter::onToggleAdBlocking,
            onToggleJs = { block -> presenter.onSiteJavaScriptOverride(url, block) },
            onToggleThirdPartyCookies = { block -> presenter.onSiteThirdPartyCookiesOverride(url, block) },
            onResetSite = { presenter.onResetSiteShield(url) },
            onOpenCookies = { showCookieManager(url) },
            onOpenSslDetails = { sslInfo?.let(::showSslDialog) },
        )
    }

    override fun showTabSpacesDialog() {
        val spaces = presenter.spaces()
        val activeId = presenter.activeSpace().id
        val labels = spaces.map { space ->
            val name = if (space.id == TabSpacesStore.DEFAULT_SPACE_ID) {
                getString(R.string.tab_space_default_name)
            } else {
                space.name
            }
            val badge = buildString {
                if (space.icon.isNotBlank()) append(space.icon).append(' ')
                if (space.isVault) append("🔒 ")
            }
            val count = presenter.tabCountInSpace(space.id)
            val active = if (space.id == activeId) " •" else ""
            "$badge$name ($count)$active"
        }.toTypedArray()

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tab_spaces_title)
            .setItems(labels) { _, which ->
                val chosen = spaces[which]
                if (chosen.id != activeId) {
                    switchToSpaceWithOptionalLock(chosen)
                }
            }
            .setPositiveButton(R.string.tab_space_new) { _, _ ->
                showCreateSpaceDialog()
            }
            .setNegativeButton(R.string.action_cancel, null)
        spaces.find { it.id == activeId }?.let { active ->
            builder.setNeutralButton(R.string.tab_space_manage) { _, _ ->
                showManageSpaceDialog(active)
            }
        }
        builder.resizeAndShow()
    }

    private fun switchToSpaceWithOptionalLock(space: TabSpace) {
        if (space.isVault) {
            val km = getSystemService(KeyguardManager::class.java)
            if (km?.isDeviceSecure == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val prompt = BiometricPrompt.Builder(this)
                        .setTitle(getString(R.string.tab_space_unlock_title))
                        .setDescription(getString(R.string.tab_space_unlock_message, space.name))
                        .setAllowedAuthenticators(
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                BiometricManager.Authenticators.DEVICE_CREDENTIAL
                        )
                        .build()
                    prompt.authenticate(
                        CancellationSignal(),
                        mainExecutor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                presenter.onSpaceSelected(space.id)
                                updateSpaceChip()
                            }
                        },
                    )
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.tab_space_unlock_title)
                        .setMessage(getString(R.string.tab_space_unlock_message, space.name))
                        .setPositiveButton(R.string.action_ok) { _, _ ->
                            presenter.onSpaceSelected(space.id)
                            updateSpaceChip()
                        }
                        .setNegativeButton(R.string.action_cancel, null)
                        .resizeAndShow()
                }
                return
            }
        }
        presenter.onSpaceSelected(space.id)
        updateSpaceChip()
    }

    private fun showCreateSpaceDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.tab_space_name_hint)
            setSingleLine(true)
        }
        val iconInput = android.widget.EditText(this).apply {
            hint = getString(R.string.tab_space_icon_hint)
            setSingleLine(true)
        }
        val paletteOptions = listOf<AccentPalette?>(null) + AccentPalette.entries
        val paletteNames = arrayOf(getString(R.string.tab_space_accent_default)) +
            AccentPalette.entries.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }.toTypedArray()
        val accentSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@BrowserActivity, android.R.layout.simple_spinner_dropdown_item, paletteNames)
        }
        val vaultSwitch = SwitchMaterial(this).apply {
            text = getString(R.string.tab_space_vault_lock)
        }
        container.addView(input)
        container.addView(iconInput)
        container.addView(accentSpinner)
        container.addView(vaultSwitch)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tab_space_new)
            .setViewWithDialogMargins(container)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                presenter.onCreateSpace(
                    name = input.text.toString(),
                    isVault = vaultSwitch.isChecked,
                    accent = paletteOptions[accentSpinner.selectedItemPosition],
                    icon = iconInput.text.toString(),
                )
                updateSpaceChip()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }


    private fun showManageSpaceDialog(space: TabSpace) {
        val options = buildList {
            add(getString(R.string.tab_space_customize_style))
            if (space.id != TabSpacesStore.DEFAULT_SPACE_ID) {
                add(getString(R.string.tab_space_rename))
                add(getString(R.string.action_delete))
            }
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(if (space.id == TabSpacesStore.DEFAULT_SPACE_ID) getString(R.string.tab_space_default_name) else space.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showCustomizeSpaceStyleDialog(space)
                    1 -> BrowserDialog.showEditText(
                        this,
                        R.string.tab_space_rename,
                        R.string.tab_space_name_hint,
                        space.name,
                        R.string.action_ok,
                    ) { newName ->
                        presenter.onRenameSpace(space.id, newName)
                        updateSpaceChip()
                    }
                    2 -> {
                        presenter.onDeleteSpace(space.id)
                        updateSpaceChip()
                    }
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }


    private fun showCustomizeSpaceStyleDialog(space: TabSpace) {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val iconInput = android.widget.EditText(this).apply {
            hint = getString(R.string.tab_space_icon_hint)
            setText(space.icon)
            setSingleLine(true)
        }
        val paletteOptions = listOf<AccentPalette?>(null) + AccentPalette.entries
        val paletteNames = arrayOf(getString(R.string.tab_space_accent_default)) +
            AccentPalette.entries.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }.toTypedArray()
        val accentSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@BrowserActivity, android.R.layout.simple_spinner_dropdown_item, paletteNames)
            setSelection(paletteOptions.indexOf(space.accent).coerceAtLeast(0))
        }
        container.addView(iconInput)
        container.addView(accentSpinner)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tab_space_customize_style)
            .setViewWithDialogMargins(container)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                presenter.onUpdateSpaceStyle(
                    spaceId = space.id,
                    accent = paletteOptions[accentSpinner.selectedItemPosition],
                    icon = iconInput.text.toString(),
                )
                updateSpaceChip()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }


    private fun showMoveTabToSpaceDialog(tabId: Int) {
        val spaces = presenter.spaces()
        val names = spaces.map {
            if (it.id == TabSpacesStore.DEFAULT_SPACE_ID) getString(R.string.tab_space_default_name) else it.name
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tab_move_to_space)
            .setItems(names) { _, which ->
                presenter.onMoveTabToSpace(tabId, spaces[which].id)
                updateSpaceChip()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }


    private fun updateSpaceChip() {
        val chip = binding.tabSpaceChip ?: return
        val space = presenter.activeSpace()
        val displayName = if (space.id == TabSpacesStore.DEFAULT_SPACE_ID) {
            getString(R.string.tab_space_default_name)
        } else {
            space.name
        }
        val prefix = buildString {
            if (space.icon.isNotBlank()) append(space.icon).append(' ')
            if (space.isVault) append("🔒 ")
        }
        chip.text = getString(R.string.tab_space_chip_format, prefix, displayName)
        space.accent?.previewColor?.let { accent ->
            chip.background = createStyledChromeBackground(
                baseFillColor = ColorUtils.setAlphaComponent(accent, 42),
                baseStrokeColor = accent,
                cornerRadiusPx = 12.dp.toFloat(),
                surfaceStyle = ChromeSurfaceStyle.SOLID,
                opacityPercent = 100,
                accentColor = accent,
                strokeWidthPx = 1.dp,
            )
        } ?: chip.setBackgroundResource(R.drawable.arcturus_blend_button_background)
        applyChromeSurfaceAppearance()
    }

    private fun executeGestureAction(action: GestureAction, swipeDirection: Int = 1) {
        when (action) {
            GestureAction.SWITCH_TAB -> presenter.previewUrlBarSwipeTab(swipeDirection)?.let {
                presenter.commitUrlBarSwipeTab(it.targetId)
            }
            GestureAction.READER_MODE -> launchReaderModeFromCurrentPage()
            GestureAction.SITE_SHIELD -> presenter.onSiteShieldClick()
            GestureAction.SWITCH_SPACE -> showTabSpacesDialog()
            GestureAction.OPEN_TABS -> toggleTabDrawerDirectly()
            GestureAction.SAVE_OFFLINE -> saveCurrentPageOffline()
            GestureAction.CONSOLE_PLUS -> presenter.onConsoleClick()
            GestureAction.IMMERSIVE_FULLSCREEN -> setImmersiveFullscreen(!immersiveFullscreen)
            GestureAction.SCROLL_TOP -> currentWebView()?.evaluateJavascript(
                "window.scrollTo({top:0,behavior:'smooth'});",
                null,
            )
            GestureAction.NEW_TAB -> presenter.onNewTabClick()
            GestureAction.NONE -> Unit
            GestureAction.COMMAND_PALETTE -> showCommandPalette()
            GestureAction.SPLIT_PANE -> {
                if (splitPaneController?.isOpen == true) {
                    splitPaneController?.close()
                } else {
                    openInSplitPane(presenter.viewState.displayUrl.ifBlank { FALLBACK_URL })
                }
            }
            GestureAction.MEDIA_HUB -> showMediaHubDialog()
            GestureAction.WEB_CLIPPER -> showWebClipperDialog()
            GestureAction.FULL_PAGE_SCREENSHOT -> captureFullPageScreenshot()
            GestureAction.RSS_FEEDS -> showRssFeedDialog()
            GestureAction.PANIC_BURN -> panicBurnSession()
            GestureAction.FOCUS_MODE -> showFocusModeDialog()
        }
    }

    override fun showCommandPalette(initialQuery: String) {
        val itemsProvider: () -> List<com.arcturus.browser.browser.search.PaletteItem> = {
            buildList {
                add(com.arcturus.browser.browser.search.PaletteItem("act_new_tab", getString(R.string.action_new_tab), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_incognito", getString(R.string.action_incognito), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_reader", getString(R.string.reader_mode_action), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_offline", getString(R.string.offline_archives_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_shield", getString(R.string.site_shield_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_console", getString(R.string.action_console), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_spaces", getString(R.string.tab_spaces_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_split", getString(R.string.split_pane_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_media", getString(R.string.media_hub_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_clipper", getString(R.string.web_clipper_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_full_ss", getString(R.string.full_page_screenshot_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_rss", getString(R.string.rss_feeds_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_focus", getString(R.string.focus_mode_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_proxy_rules", getString(R.string.per_domain_proxy_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_panic", getString(R.string.panic_burn_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_recent_tabs", getString(R.string.recently_closed_tabs_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_hibernate", getString(R.string.tab_hibernate_inactive), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_bangs", getString(R.string.search_bangs_title), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("act_find", getString(R.string.action_find), "", com.arcturus.browser.browser.search.PaletteCategory.ACTION))
                add(com.arcturus.browser.browser.search.PaletteItem("set_studio", getString(R.string.userscripts), getString(R.string.settings), com.arcturus.browser.browser.search.PaletteCategory.SETTINGS))
                add(com.arcturus.browser.browser.search.PaletteItem("set_main", getString(R.string.settings), "", com.arcturus.browser.browser.search.PaletteCategory.SETTINGS))

                presenter.allTabsSnapshot().forEach { (tabId, title, url) ->
                    add(
                        com.arcturus.browser.browser.search.PaletteItem(
                            id = "tab_$tabId",
                            title = title.ifBlank { url },
                            subtitle = url,
                            category = com.arcturus.browser.browser.search.PaletteCategory.TAB,
                            payload = tabId.toString(),
                        ),
                    )
                }
                presenter.spaces().forEach { space ->
                    add(
                        com.arcturus.browser.browser.search.PaletteItem(
                            id = "space_${space.id}",
                            title = space.name,
                            subtitle = getString(R.string.tab_spaces_title),
                            category = com.arcturus.browser.browser.search.PaletteCategory.SPACE,
                            payload = space.id,
                        ),
                    )
                }
                offlineArchiveStore.list().take(20).forEach { article ->
                    add(
                        com.arcturus.browser.browser.search.PaletteItem(
                            id = "offline_${article.id}",
                            title = article.title,
                            subtitle = article.sourceUrl,
                            category = com.arcturus.browser.browser.search.PaletteCategory.OFFLINE,
                            payload = article.id,
                        ),
                    )
                }
            }
        }
        com.arcturus.browser.browser.ui.CommandPaletteDialog.show(
            context = this,
            initialQuery = initialQuery,
            itemsProvider = itemsProvider,
        ) { item ->
            when (item.id) {
                "act_new_tab" -> presenter.onNewTabClick()
                "act_incognito" -> presenter.onMenuClick(MenuSelection.NEW_INCOGNITO_TAB)
                "act_reader" -> launchReaderModeFromCurrentPage()
                "act_offline" -> saveCurrentPageOffline()
                "act_shield" -> presenter.onSiteShieldClick()
                "act_console" -> presenter.onConsoleClick()
                "act_spaces" -> showTabSpacesDialog()
                "act_split" -> executeGestureAction(GestureAction.SPLIT_PANE)
                "act_media" -> showMediaHubDialog()
                "act_clipper" -> showWebClipperDialog()
                "act_full_ss" -> captureFullPageScreenshot()
                "act_rss" -> showRssFeedDialog()
                "act_focus" -> showFocusModeDialog()
                "act_proxy_rules" -> showPerDomainProxyDialog()
                "act_panic" -> panicBurnSession()
                "act_recent_tabs" -> showRecentlyClosedTabsDialog()
                "act_hibernate" -> {
                    val count = presenter.hibernateInactiveTabs(0L)
                    snackbar(getString(R.string.tab_hibernate_result, count))
                }
                "act_bangs" -> showSearchBangsReferenceDialog()
                "act_find" -> showFindInPageDialog()
                "set_studio" -> openUserScriptStudio()
                "set_main" -> presenter.onMenuClick(MenuSelection.SETTINGS)
                else -> when (item.category) {
                    com.arcturus.browser.browser.search.PaletteCategory.TAB ->
                        item.payload.toIntOrNull()?.let(presenter::selectTabById)
                    com.arcturus.browser.browser.search.PaletteCategory.SPACE -> {
                        presenter.onSpaceSelected(item.payload)
                        updateSpaceChip()
                    }
                    com.arcturus.browser.browser.search.PaletteCategory.OFFLINE ->
                        openOfflineArticle(item.payload)
                    else -> Unit
                }
            }
        }
    }

    override fun openInSplitPane(url: String) {
        val controller = splitPaneController ?: com.arcturus.browser.browser.ui.SplitPaneController(
            context = this,
            uiLayout = binding.uiLayout,
            contentFrame = binding.contentFrame,
            adBlocker = adBlocker,
            onSwapWithMain = { secondaryUrl ->
                val mainUrl = presenter.viewState.displayUrl
                if (secondaryUrl.isNotBlank()) presenter.onSearch(secondaryUrl)
                mainUrl
            },
            onPromoteToMainTab = { targetUrl ->
                presenter.onOpenUrlInNewTab(targetUrl)
            },
        ).also { splitPaneController = it }
        controller.open(url)
    }

    private fun showMediaHubDialog() {
        val tabId = presenter.currentTabId()
        com.arcturus.browser.audio.MediaHubDialog.show(
            context = this,
            currentUrl = presenter.viewState.displayUrl,
            isMuted = presenter.isTabMuted(tabId),
            playbackRate = presenter.tabPlaybackRate(tabId),
            userPreferences = userPreferences,
            siteShieldStore = siteShieldStore,
            activeWebView = ::currentWebView,
            onToggleMute = { muted ->
                presenter.toggleTabMute(tabId, muted)
                currentWebView()?.evaluateJavascript(
                    com.arcturus.browser.audio.MediaHubScripts.applyTabMediaStateJs(
                        muted = muted,
                        playbackRate = presenter.tabPlaybackRate(tabId),
                    ),
                    null,
                )
            },
            onPlaybackRateChanged = { rate ->
                presenter.setTabPlaybackRate(tabId, rate)
                currentWebView()?.evaluateJavascript(
                    com.arcturus.browser.audio.MediaHubScripts.applyTabMediaStateJs(
                        muted = presenter.isTabMuted(tabId),
                        playbackRate = rate,
                    ),
                    null,
                )
            },
        )
    }

    override fun promoteToUserScriptStudio(initialSource: String) {
        startActivity(com.arcturus.browser.settings.activity.UserScriptEditorActivity.newIntent(this, initialSource))
    }

    override fun openUserScriptStudio() {
        startActivity(
            Intent(this, com.arcturus.browser.settings.activity.SettingsActivity::class.java).putExtra(
                com.arcturus.browser.settings.activity.SettingsActivity.EXTRA_INITIAL_FRAGMENT,
                com.arcturus.browser.settings.fragment.UserScriptsSettingsFragment::class.java.name,
            ),
        )
    }

    private fun showCalculatorResultDialog(expression: String, result: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.calculator_title)
            .setMessage("$expression = $result")
            .setPositiveButton(R.string.action_copy) { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Calculator", result))
                snackbar(R.string.message_link_copied)
            }
            .setNegativeButton(R.string.action_ok, null)
            .resizeAndShow()
    }

    private fun showSearchBangsReferenceDialog() {
        val summary = com.arcturus.browser.search.SearchBangsEngine.BUILT_IN_BANGS
            .joinToString("\n") { "${it.trigger} - ${it.label}" }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_bangs_title)
            .setMessage(summary)
            .setPositiveButton(R.string.action_ok, null)
            .resizeAndShow()
    }

    private fun showWebClipperDialog() {
        com.arcturus.browser.browser.ui.WebClipperDialog.show(
            context = this,
            currentUrl = presenter.viewState.displayUrl,
            currentTitle = presenter.currentTabTitle(),
            pageNotesStore = pageNotesStore,
            activeWebView = ::currentWebView,
            onOpenUrl = { url -> presenter.onSearch(url) },
        )
    }

    private fun showRecentlyClosedTabsDialog() {
        val entries = presenter.recentlyClosedTabs()
        if (entries.isEmpty()) {
            snackbar(R.string.recently_closed_tabs_empty)
            return
        }
        val labels = entries.map { "${it.title}\n${it.url}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.recently_closed_tabs_title)
            .setItems(labels) { _, which ->
                entries.getOrNull(which)?.let { presenter.reopenClosedTab(it.id) }
            }
            .setPositiveButton(R.string.recently_closed_reopen_last) { _, _ ->
                presenter.reopenLastClosedTab()
            }
            .setNeutralButton(R.string.recently_closed_clear) { _, _ ->
                presenter.clearRecentlyClosedTabs()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private fun captureFullPageScreenshot() {
        val wv = currentWebView()
        if (wv == null) {
            snackbar(R.string.screenshot_failed)
            return
        }
        val bitmap = com.arcturus.browser.screenshot.ScreenshotRedactor.captureFullPageWebView(wv)
        if (bitmap == null) {
            snackbar(R.string.screenshot_failed)
            return
        }
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(cacheDir, "screenshots").apply { mkdirs() }
                val out = java.io.File(dir, "full_${System.currentTimeMillis()}.png")
                out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                out
            }
            startActivity(
                Intent(
                    this@BrowserActivity,
                    com.arcturus.browser.screenshot.ScreenshotStudioActivity::class.java,
                ).putExtra(
                    com.arcturus.browser.screenshot.ScreenshotStudioActivity.EXTRA_PATH,
                    file.absolutePath,
                ),
            )
        }
    }

    private fun showRssFeedDialog() {
        com.arcturus.browser.browser.ui.RssFeedDialog.show(
            context = this,
            scope = lifecycleScope,
            rssFeedStore = rssFeedStore,
            httpClient = okhttp3.OkHttpClient(),
            extractPageHtml = ::extractCurrentPageHtml,
            onOpenUrl = { url -> presenter.onSearch(url) },
        )
    }

    private fun showFocusModeDialog() {
        com.arcturus.browser.browser.ui.FocusModeDialog.show(
            context = this,
            currentUrl = presenter.viewState.displayUrl,
            focusModeStore = focusModeStore,
            activeWebView = ::currentWebView,
        )
    }

    private fun showPerDomainProxyDialog() {
        val rules = perDomainProxyStore.all()
        val labels = if (rules.isEmpty()) {
            arrayOf(getString(R.string.per_domain_proxy_empty))
        } else {
            rules.map { "${it.hostPattern} -> ${it.proxyHost}:${it.proxyPort}" }.toTypedArray()
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.per_domain_proxy_title)
            .setItems(labels) { _, which ->
                rules.getOrNull(which)?.let { rule ->
                    perDomainProxyStore.remove(rule.hostPattern)
                    snackbar(R.string.per_domain_proxy_removed)
                }
            }
            .setPositiveButton(R.string.per_domain_proxy_add) { _, _ ->
                val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val hostInput = android.widget.EditText(this).apply { hint = ".onion" }
                val proxyInput = android.widget.EditText(this).apply { hint = "127.0.0.1" }
                val portInput = android.widget.EditText(this).apply {
                    hint = "9050"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                }
                container.addView(hostInput)
                container.addView(proxyInput)
                container.addView(portInput)
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.per_domain_proxy_add)
                    .setViewWithDialogMargins(container)
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.action_save) { _, _ ->
                        val pat = hostInput.text.toString().trim()
                        val pHost = proxyInput.text.toString().trim()
                        val pPort = portInput.text.toString().toIntOrNull() ?: 0
                        if (pat.isNotBlank() && pHost.isNotBlank() && pPort > 0) {
                            perDomainProxyStore.upsert(
                                com.arcturus.browser.browser.proxy.DomainProxyRule(pat, pHost, pPort),
                            )
                            snackbar(R.string.per_domain_proxy_saved)
                        }
                    }
                    .resizeAndShow()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private fun panicBurnSession() {
        splitPaneController?.close()
        presenter.clearRecentlyClosedTabs()
        com.arcturus.browser.utils.WebUtils.clearCookies()
        com.arcturus.browser.utils.WebUtils.clearWebStorage()
        com.arcturus.browser.utils.WebUtils.clearCache(this)
        snackbar(R.string.panic_burn_done)
    }

    fun openPeekSheet(url: String) {
        if (!userPreferences.isPeekActive || !::binding.isInitialized) return
        val controller = peekSheetController ?: com.arcturus.browser.posttab.PeekSheetController(
            context = this,
            uiLayout = binding.uiLayout,
            adBlocker = adBlocker,
            onPromoteToTab = { promotedUrl ->
                presenter.onOpenUrlInNewTab(promotedUrl)
            },
            onOpenInSplitPane = { splitUrl ->
                openInSplitPane(splitUrl)
            },
            buttonOrder = { userPreferences.peekButtonActions },
        ).also { peekSheetController = it }
        controller.open(url)
    }

    /** Skip Peek entirely and open [url] in a full tab. */
    fun openUrlMaximizedBypassPeek(url: String) {
        if (!::binding.isInitialized) return
        peekSheetController?.close()
        presenter.onOpenUrlInNewTab(url)
    }

    fun openUrlFromHomepage(url: String) {
        presenter.onSearch(url)
    }

    private fun pinElementToHomepage() {
        val webView = currentWebView() ?: return
        val url = presenter.viewState.displayUrl
        if (url.isBlank()) return
        toast(R.string.watchpin_pick_hint)
        elementPickerController.startForWatchpin(webView, url) { selector, sampleText ->
            val title = webView.title?.takeIf(String::isNotBlank) ?: url
            watchpinStore.pin(title, url, selector, sampleText)
            toast(R.string.watchpin_saved)
        }
    }

    private fun crystallizeTrailBranch(rootTabId: Int) {
        val allTabs = presenter.currentTabs()
        val branchIds = tabTrailStore.collectBranch(allTabs, rootTabId).toSet()
        val branchTabs = allTabs.filter { it.id in branchIds }
        val title = branchTabs.firstOrNull()?.title?.takeIf(String::isNotBlank) ?: getString(R.string.crystallize_trail_action)
        val saved = trailCrystallizer.crystallize(title, branchTabs) ?: return
        branchIds.forEach { tabId ->
            if (allTabs.size > 1) {
                presenter.onCloseBrowserEvent(tabId, BrowserContract.CloseTabEvent.CLOSE_CURRENT)
            }
        }
        snackbar(R.string.crystallize_trail_saved)
        openOfflineArticle(saved.id)
    }

    fun openOfflineArticle(articleId: String) {
        val article = offlineArchiveStore.list().find { it.id == articleId } ?: return
        val html = offlineArchiveStore.readHtml(article.id) ?: return
        showReaderMode(article.title, html, article.sourceUrl)
    }

    private fun launchReaderModeFromCurrentPage() {
        extractCurrentPageHtml { url, rawHtml ->
            lifecycleScope.launch {
                val theme = userPreferences.useTheme.effective(this@BrowserActivity)
                val extracted = withContext(Dispatchers.Default) {
                    val article = ReaderModeExtractor.extract(rawHtml, url) ?: return@withContext null
                    val rendered = ReaderModeExtractor.renderHtml(
                        article = article,
                        darkTheme = theme == AppTheme.DARK,
                        blackTheme = theme == AppTheme.BLACK,
                    )
                    article to rendered
                }
                if (extracted == null) {
                    snackbar(R.string.reader_mode_unavailable)
                } else {
                    showReaderMode(extracted.first.title, extracted.second, url)
                }
            }
        }
    }

    private fun saveCurrentPageOffline() {
        extractCurrentPageHtml { url, rawHtml ->
            val fallbackTitle = presenter.currentTabTitle().ifBlank { url }
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val article = ReaderModeExtractor.extract(rawHtml, url)
                    val title = article?.title ?: fallbackTitle
                    val htmlToSave = if (article != null) {
                        ReaderModeExtractor.renderHtml(article, darkTheme = false, blackTheme = false)
                    } else {
                        rawHtml
                    }
                    offlineArchiveStore.save(title, url, htmlToSave)
                }
                snackbar(getString(R.string.offline_saved_confirmation, saved.title))
            }
        }
    }

    private fun extractCurrentPageHtml(onExtracted: (url: String, html: String) -> Unit) {
        val wv = currentWebView()
        val url = currentUrl()
        if (wv == null) {
            snackbar(R.string.reader_mode_unavailable)
            return
        }
        wv.evaluateJavascript(
            "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();"
        ) { rawJson ->
            val html = runCatching { JSONTokener(rawJson).nextValue() as? String }.getOrNull().orEmpty()
            onExtracted(url, html)
        }
    }

    override fun showReaderMode(title: String, htmlContent: String, url: String) {
        val readerWebView = android.webkit.WebView(this).apply {
            settings.allowFileAccess = false
            loadDataWithBaseURL(url, htmlContent, "text/html", "utf-8", null)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(readerWebView)
            .setNeutralButton(R.string.bilingual_reader_translate) { _, _ ->
                extractCurrentPageHtml { pageUrl, rawHtml ->
                    lifecycleScope.launch {
                        val theme = userPreferences.useTheme.effective(this@BrowserActivity)
                        val bilingualHtml = withContext(Dispatchers.Default) {
                            val article = com.arcturus.browser.reader.ReaderModeExtractor.extract(rawHtml, pageUrl)
                                ?: return@withContext null
                            val paras = com.arcturus.browser.reader.BilingualReaderEngine.extractParagraphs(article.bodyHtml)
                            val translated = withContext(Dispatchers.IO) {
                                com.arcturus.browser.reader.BilingualReaderEngine.translateParagraphs(
                                    paragraphs = paras,
                                    targetLang = userPreferences.translationTargetLang,
                                    endpointUrl = userPreferences.translationEndpointUrl,
                                    client = okhttp3.OkHttpClient(),
                                )
                            }
                            com.arcturus.browser.reader.BilingualReaderEngine.buildBilingualHtml(
                                article = article,
                                originalParagraphs = paras,
                                translatedParagraphs = translated,
                                darkTheme = theme == AppTheme.DARK,
                                blackTheme = theme == AppTheme.BLACK,
                            )
                        }
                        if (bilingualHtml != null) {
                            showReaderMode(title, bilingualHtml, pageUrl)
                        } else {
                            snackbar(R.string.reader_mode_unavailable)
                        }
                    }
                }
            }
            .setPositiveButton(R.string.action_done, null)
            .setNeutralButton(R.string.action_read_aloud) { _, _ ->
                speakPageText(ReaderModeExtractor.extractPlainText(htmlContent, url))
            }
            .setNegativeButton(R.string.offline_save_action) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    offlineArchiveStore.save(title, url, htmlContent)
                }
                snackbar(getString(R.string.offline_saved_confirmation, title))
            }
            .resizeAndShow()
    }

    override fun showOfflineArchivesDialog() {
        val items = offlineArchiveStore.list()
        if (items.isEmpty()) {
            snackbar(R.string.offline_archives_empty)
            return
        }
        val labels = items.map { "${it.title}\n${it.sourceUrl}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.offline_archives_title)
            .setItems(labels) { _, which ->
                val selected = items[which]
                val html = offlineArchiveStore.readHtml(selected.id)
                if (html != null) {
                    showReaderMode(selected.title, html, selected.sourceUrl)
                }
            }
            .setNeutralButton(R.string.action_delete) { _, _ ->
                val names = items.map { it.title }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.offline_archive_delete_title)
                    .setItems(names) { _, idx ->
                        offlineArchiveStore.delete(items[idx].id)
                    }
                    .setNegativeButton(R.string.action_cancel, null)
                    .resizeAndShow()
            }
            .setNegativeButton(R.string.action_done, null)
            .resizeAndShow()
    }

    fun clearAllHistoryFromHistoryPage() {
        presenter.onClearAllHistoryClick()
    }

    fun removeHistoryEntryFromHistoryPage(url: String) {
        presenter.onHistoryEntryRemove(url)
    }

    fun clearAllDownloadsFromDownloadsPage() {
        presenter.onClearAllDownloadsClick()
        snackbar(R.string.downloads_history_cleared)
    }

    fun showDownloadDecoyModePrompt() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_decoy_mode_title)
            .setMessage(R.string.download_decoy_mode_message)
            .setPositiveButton(R.string.download_decoy_mode_start) { _, _ ->
                presenter.onDownloadDecoyModeConfirmed()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    fun showHistoryDecoyModePrompt() {
        val options = arrayOf(
            getString(R.string.history_decoy_mode_4_hours),
            getString(R.string.history_decoy_mode_48_hours),
            getString(R.string.history_decoy_mode_all_time)
        )
        var selectedIndex = 0
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history_decoy_mode_title)
            // AlertDialog uses the single-choice list as its content. Do not
            // also set a message here, otherwise the message panel can take
            // precedence over the list on some Material dialog themes.
            .setSingleChoiceItems(options, selectedIndex) { _, which ->
                selectedIndex = which
            }
            .setPositiveButton(R.string.history_decoy_mode_start) { _, _ ->
                val timeframe = when (selectedIndex) {
                    1 -> DecoyTimeframe.FORTY_EIGHT_HOURS
                    2 -> DecoyTimeframe.ALL_TIME
                    else -> DecoyTimeframe.FOUR_HOURS
                }
                presenter.onHistoryDecoyModeConfirmed(timeframe)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showAddressOverlay() {
        val overlay = binding.addressOverlay ?: return
        if (addressOverlayOpen && overlay.isVisible) {
            val generation = ++addressOverlayGeneration
            presenter.onAddressOverlayMoved(true) {
                requestAddressEditorFocus(generation, overlay)
            }
            return
        }
        addressOverlayOpen = true
        val generation = ++addressOverlayGeneration
        val searchContainer = binding.searchContainer
        val editUrl = presenter.currentUrlForEditing()
        binding.searchCopyUrl?.isVisible = editUrl.isNotBlank()
        overlay.animate().cancel()
        searchContainer.animate().cancel()
        if (!overlay.isVisible) {
            overlay.alpha = 0f
            overlay.translationY = -overlay.height.coerceAtLeast(72.dp).toFloat()
            overlay.scaleX = 0.98f
            overlay.scaleY = 0.98f
            searchContainer.elevation = 0f
            searchContainer.translationZ = 0f
            overlay.isVisible = true
        }
        if (binding.search.text.toString() != editUrl) {
            binding.search.setText(editUrl)
            binding.search.setSelection(editUrl.length)
        }
        overlay.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(ADDRESS_OVERLAY_ENTER_DURATION_MS)
            .setInterpolator(expressiveSpatialInterpolator)
            .start()
        searchContainer.animate()
            .translationZ(18.dp.toFloat())
            .setStartDelay(ADDRESS_OVERLAY_SHADOW_DELAY_MS)
            .setDuration(ADDRESS_OVERLAY_SHADOW_DURATION_MS)
            .setInterpolator(expressiveSpatialInterpolator)
            .withEndAction {
                searchContainer.elevation = 18.dp.toFloat()
            }
            .start()
        // Antares acknowledges that its remote main thread has relinquished input before the
        // local editor becomes the IME client. WebView tabs acknowledge immediately.
        presenter.onAddressOverlayMoved(true) {
            requestAddressEditorFocus(generation, overlay)
        }
    }

    private fun requestAddressEditorFocus(generation: Int, overlay: View, attempt: Int = 0) {
        binding.search.post {
            if (!addressOverlayOpen || generation != addressOverlayGeneration ||
                !overlay.isVisible
            ) {
                return@post
            }
            val search = binding.search
            if (!search.hasFocus() && !search.requestFocus()) {
                scheduleAddressEditorImeRetry(generation, overlay, attempt)
                return@post
            }
            if (!search.isAttachedToWindow || !search.hasWindowFocus()) {
                scheduleAddressEditorImeRetry(generation, overlay, attempt)
                return@post
            }

            // The editor can gain View focus before Android finishes moving the active input
            // connection away from Antares' remote SurfaceControl hierarchy. Request through both
            // supported APIs, then verify the IME inset and retry briefly if system_server has not
            // accepted the new editor yet. Flags are deliberately zero: SHOW_IMPLICIT is deprecated
            // on Android 17 and is weaker than this explicit user-initiated request.
            WindowCompat.getInsetsController(window, search)
                .show(WindowInsetsCompat.Type.ime())
            inputMethodManager.showSoftInput(search, 0)
            val imeVisible = ViewCompat.getRootWindowInsets(search)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (!imeVisible) {
                scheduleAddressEditorImeRetry(generation, overlay, attempt)
            }
        }
    }

    private fun insertSuggestionText(page: WebPage) {
        val text = if (page is SearchSuggestion) page.title else page.url
        binding.search.setText(text)
        binding.search.setSelection(text.length)
    }

    private fun selectSearchSuggestion(page: WebPage) {
        binding.search.clearFocus()
        hideAddressOverlay()
        presenter.onSearchSuggestionClicked(page)
        inputMethodManager.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    /**
     * Renders filtered rows in the inline list that is part of the search
     * card. The card grows downward with an animated height change while its
     * top/left/right margins stay fixed.
     */
    private fun updateInlineSuggestions(pages: List<WebPage>) {
        val listView = inlineSuggestionsView ?: return
        val adapter = listView.adapter as? SearchSuggestionsRecyclerAdapter
        if (pages.isEmpty()) {
            // Collapse back to the pre-expanded pill.
            adapter?.playEnterAnimation = false
            if (listView.isVisible) {
                animateSuggestionsHeight(listView, 0) { listView.isVisible = false }
            } else {
                listView.isVisible = false
            }
        } else {
            adapter?.items = pages
            if (!listView.isVisible) {
                expandInlineSuggestions(listView, adapter)
            }
        }
    }

    private fun expandInlineSuggestions(
        listView: RecyclerView,
        adapter: SearchSuggestionsRecyclerAdapter?
    ) {
        // Expand once; content swaps while open reflow without animation so
        // rapid emissions don't restart (and hide) the animation.
        // Start from an explicit zero height: if the view became visible
        // first it would already lay out full-size and the animation
        // would have nowhere to go.
        adapter?.playEnterAnimation = true
        listView.layoutParams = listView.layoutParams.apply { height = 0 }
        listView.isVisible = true
        // Measure after layout so the new rows are included; measuring
        // synchronously here would use the pre-update (stale) height.
        listView.post {
            listView.measure(
                View.MeasureSpec.makeMeasureSpec(
                    (listView.parent as View).width,
                    View.MeasureSpec.EXACTLY
                ),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            animateSuggestionsHeight(listView, minOf(listView.measuredHeight, 330.dp)) {
                listView.layoutParams = listView.layoutParams.apply {
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                }
            }
            // Stop replaying the enter stagger once the opening wave is done;
            // later rebinds (scroll, refresh) must not re-animate.
            listView.postDelayed({ adapter?.playEnterAnimation = false }, 700)
        }
    }

    private fun animateSuggestionsHeight(
        listView: RecyclerView,
        toHeight: Int,
        onEnd: (() -> Unit)? = null
    ) {
        suggestionsHeightAnimator?.cancel()
        val fromHeight = if (listView.isVisible) listView.height else 0
        suggestionsHeightAnimator = ValueAnimator.ofInt(fromHeight, toHeight).apply {
            duration = 360
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                listView.layoutParams = listView.layoutParams.apply {
                    height = it.animatedValue as Int
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    onEnd?.invoke()
                }
            })
            start()
        }
    }

    private fun scheduleAddressEditorImeRetry(generation: Int, overlay: View, attempt: Int) {        if (attempt >= ADDRESS_EDITOR_IME_MAX_RETRIES) return
        mainHandler.postDelayed(
            {
                requestAddressEditorFocus(
                    generation = generation,
                    overlay = overlay,
                    attempt = attempt + 1,
                )
            },
            ADDRESS_EDITOR_IME_RETRY_DELAY_MS,
        )
    }

    private fun hideAddressOverlay() {
        inlineSuggestionsView?.let {
            suggestionsHeightAnimator?.cancel()
            it.visibility = View.GONE
        }
        val overlay = binding.addressOverlay ?: return
        if (!addressOverlayOpen && !overlay.isVisible) return
        addressOverlayOpen = false
        val generation = ++addressOverlayGeneration
        val searchContainer = binding.searchContainer
        binding.search.clearFocus()
        WindowCompat.getInsetsController(window, binding.search)
            .hide(WindowInsetsCompat.Type.ime())
        overlay.animate().cancel()
        searchContainer.animate().cancel()
        searchContainer.animate()
            .translationZ(0f)
            .setDuration(ADDRESS_OVERLAY_EXIT_DURATION_MS)
            .setInterpolator(expressiveEffectsInterpolator)
            .withEndAction {
                searchContainer.elevation = 0f
            }
            .start()
        overlay.animate()
            .alpha(0f)
            .translationY(-overlay.height.coerceAtLeast(72.dp).toFloat() * 0.35f)
            .scaleX(0.98f)
            .scaleY(0.98f)
            .setDuration(ADDRESS_OVERLAY_EXIT_DURATION_MS)
            .setInterpolator(expressiveEffectsInterpolator)
            .withEndAction {
                finishAddressOverlayHide(generation)
            }
            .start()
        // ViewPropertyAnimator end actions are skipped when an animation is cancelled. Keep the
        // input state correct even if a lifecycle or a second chrome action interrupts the fade.
        mainHandler.postDelayed(
            { finishAddressOverlayHide(generation) },
            ADDRESS_OVERLAY_EXIT_DURATION_MS + ADDRESS_OVERLAY_HIDE_FALLBACK_DELAY_MS,
        )
    }

    private fun finishAddressOverlayHide(generation: Int) {
        if (addressOverlayOpen || generation != addressOverlayGeneration) return
        val overlay = binding.addressOverlay ?: return
        overlay.animate().cancel()
        overlay.isVisible = false
        overlay.translationY = 0f
        overlay.scaleX = 1f
        overlay.scaleY = 1f
        binding.searchContainer.translationZ = 0f
        binding.searchContainer.elevation = 0f
        presenter.onAddressOverlayMoved(false)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) {
            downloadPermissionsHelper.onRequestPermissionsResult(this, grantResults)
        }
    }
}

private const val SUPER_COMPACT_RAIL_WIDTH_DP = 30
private const val MIN_ARCTURUS_RAIL_WIDTH_DP = SUPER_COMPACT_RAIL_WIDTH_DP
private const val MAX_ARCTURUS_RAIL_WIDTH_DP = 96
private const val ADDRESS_OVERLAY_RAIL_GAP_DP = 14
private const val FIND_BAR_RAIL_GAP_DP = 14
private const val URL_RAIL_DRAG_START_DP = 8
private const val URL_RAIL_SWIPE_THRESHOLD_DP = 34
private const val URL_RAIL_COMMIT_PROGRESS = 0.42f
private const val URL_RAIL_INTERRUPTED_TAP_FALLBACK_MS = 220L
private const val RAIL_HAPTIC_MAX_DURATION_MS = 10_000L
private const val RAIL_HAPTIC_IDLE_TIMEOUT_MS = 140L
private const val SCREENSHOT_ANIMATION_DURATION_MS = 650L
private const val SCREENSHOT_SHRINK_SCALE = 0.70f
private const val BROWSER_MENU_MAX_WIDTH_DP = 258
private const val BROWSER_MENU_SCREEN_MARGIN_DP = 14
private const val ADDRESS_OVERLAY_ENTER_DURATION_MS = 360L
private const val ADDRESS_OVERLAY_EXIT_DURATION_MS = 180L
private const val RAIL_AUTO_HIDE_DURATION_MS = 250L
private const val ADDRESS_OVERLAY_HIDE_FALLBACK_DELAY_MS = 50L
private const val ADDRESS_OVERLAY_SHADOW_DELAY_MS = 90L
private const val ADDRESS_OVERLAY_SHADOW_DURATION_MS = 320L
private const val ADDRESS_EDITOR_IME_RETRY_DELAY_MS = 120L
private const val ADDRESS_EDITOR_IME_MAX_RETRIES = 6
private const val TTS_CHUNK_LENGTH = 3500
private const val CONSOLE_TAG = "browser_console"
private const val CONSOLE_PLUS_TAG = "console_plus"
private const val COOKIE_MANAGER_TAG = "cookie_manager"
