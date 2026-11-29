package com.arcturus.browser.browser.tab

import com.arcturus.browser.R
import com.arcturus.browser.browser.di.DiskScheduler
import com.arcturus.browser.browser.webrtc.WebRtcPermissionsModel
import com.arcturus.browser.browser.webrtc.WebRtcPermissionsView
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.favicon.FaviconModel
import com.arcturus.browser.haptics.HapticFeedbackController
import com.arcturus.browser.log.Logger
import com.arcturus.browser.browser.console.ConsoleEntry
import com.arcturus.browser.browser.console.ConsoleStoreRepository
import com.arcturus.browser.browser.console.toConsoleLevel
import com.arcturus.browser.browser.engine.BrowserCore
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.preference.SitePermissionDecision
import com.arcturus.browser.preference.SitePermissionKey
import com.arcturus.browser.preference.SitePermissionStore
import com.arcturus.browser.utils.Option
import com.arcturus.browser.utils.ThemeUtils
import com.arcturus.browser.utils.Utils
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import android.webkit.WebView
import androidx.activity.result.ActivityResult
import androidx.fragment.app.FragmentActivity
import androidx.palette.graphics.Palette
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.permissionx.guolindev.PermissionX
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Scheduler
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.PublishSubject

/**
 * A [WebChromeClient] that supports the tab adaptation.
 *
 * One instance is created per tab (see [Factory]): console messages and the
 * other callbacks carry no tab identity in the Android API, so a shared
 * instance could not attribute entries to the right tab's store.
 */
class TabWebChromeClient @AssistedInject constructor(
    private val activity: FragmentActivity,
    private val faviconModel: FaviconModel,
    @DiskScheduler private val diskScheduler: Scheduler,
    private val userPreferences: UserPreferences,
    private val webRtcPermissionsModel: WebRtcPermissionsModel,
    private val sitePermissionStore: SitePermissionStore,
    private val hapticFeedback: HapticFeedbackController,
    private val logger: Logger,
    private val consoleStores: ConsoleStoreRepository,
    @Assisted private val tabId: Int
) : WebChromeClient(), WebRtcPermissionsView {

    private val defaultColor = ThemeUtils.getPrimaryColor(activity)

    /**
     * Emits changes to the page loading progress.
     */
    val progressObservable: PublishSubject<Int> = PublishSubject.create()

    /**
     * Emits changes to the page title.
     */
    val titleObservable: PublishSubject<String> = PublishSubject.create()

    /**
     * Emits changes to the page favicon. Always emits the last emitted favicon.
     */
    val faviconObservable: BehaviorSubject<Option<Bitmap>> = BehaviorSubject.create()

    /**
     * Emits create window requests.
     */
    val createWindowObservable: PublishSubject<TabInitializer> = PublishSubject.create()

    /**
     * Emits close window requests.
     */
    val closeWindowObservable: PublishSubject<Unit> = PublishSubject.create()

    /**
     * Emits changes to the thematic color of the current page.
     */
    val colorChangeObservable: BehaviorSubject<Int> = BehaviorSubject.createDefault(defaultColor)

    /**
     * Emits requests to open the file chooser for upload.
     */
    val fileChooserObservable: PublishSubject<Intent> = PublishSubject.create()

    /**
     * Emits requests to show a custom view (i.e. full screen video).
     */
    val showCustomViewObservable: PublishSubject<View> = PublishSubject.create()

    /**
     * Emits requests to hide the custom view that was shown prior.
     */
    val hideCustomViewObservable: PublishSubject<Unit> = PublishSubject.create()

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var customViewCallback: CustomViewCallback? = null
    private var paletteDisposable: Disposable? = null


    /**
     * Handle the [activityResult] that was returned by the file chooser.
     */
    fun onResult(activityResult: ActivityResult) {
        val result = parseFileChooserResult(activityResult)
        filePathCallback?.onReceiveValue(result)
        filePathCallback = null
    }

    private fun parseFileChooserResult(activityResult: ActivityResult): Array<Uri>? {
        if (activityResult.resultCode != Activity.RESULT_OK) {
            return null
        }
        val intent = activityResult.data ?: return null
        val clipData = intent.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return (0 until clipData.itemCount)
                .mapNotNull { index -> clipData.getItemAt(index).uri }
                .distinct()
                .takeIf { it.isNotEmpty() }
                ?.toTypedArray()
        }
        return intent.data?.let { arrayOf(it) }
            ?: FileChooserParams.parseResult(activityResult.resultCode, intent)
    }

    /**
     * Notify the client that we have manually hidden the custom view.
     */
    fun hideCustomView() {
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message
    ): Boolean {
        // WebView reports whether the request came from a user gesture. Keep legitimate
        // target="_blank" links working while stopping timer/script-driven pop-ups when the
        // strict popup setting is enabled. Returning false prevents creation of the child window.
        if (userPreferences.blockAutomaticPopups && !isUserGesture) {
            return false
        }
        createWindowObservable.onNext(ResultMessageInitializer(resultMsg))
        return true
    }

    override fun onCloseWindow(window: WebView) {
        closeWindowObservable.onNext(Unit)
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        progressObservable.onNext(newProgress)
    }

    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
        // Parity with Antares engine errors: route page JS console output
        // through the app Logger so DEBUG logcat shows url + line + source.
        // Structured twin goes to this tab's console store (the callback
        // carries no WebView, hence the per-tab instance holding tabId).
        // See https://developer.android.com/reference/android/webkit/WebChromeClient#onConsoleMessage(android.webkit.ConsoleMessage)
        logger.log(
            CONSOLE_TAG,
            "${message.messageLevel()}: ${message.message()} " +
                "-- From line ${message.lineNumber()} of ${message.sourceId()}"
        )
        val source = message.sourceId().takeIf(String::isNotBlank)
        consoleStores.storeFor(tabId, BrowserCore.WEBVIEW).append(
            ConsoleEntry(
                engine = BrowserCore.WEBVIEW,
                tabId = tabId,
                url = source,
                level = message.messageLevel().toConsoleLevel(),
                message = message.message(),
                source = source,
                line = message.lineNumber().takeIf { it >= 0 }
            )
        )
        return true
    }

    override fun onReceivedTitle(view: WebView, title: String) {
        titleObservable.onNext(title)
        faviconObservable.onNext(Option.None)
        generateColorAndPropagate(null)
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap) {
        faviconObservable.onNext(Option.Some(icon))
        val url = view.url ?: return
        faviconModel.cacheFaviconForUrl(icon, url)
            .subscribeOn(diskScheduler)
            .subscribe()
        generateColorAndPropagate(icon)
    }

    private fun generateColorAndPropagate(favicon: Bitmap?) {
        paletteDisposable?.dispose()
        if (favicon == null) {
            colorChangeObservable.onNext(defaultColor)
            return
        }
        paletteDisposable = Single.fromCallable { Palette.from(favicon).generate() }
            .subscribeOn(diskScheduler)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ palette ->
                // OR with opaque black to remove transparency glitches
                val color = Color.BLACK or palette.getDominantColor(defaultColor)

                // Lighten up the dark color if it is too dark
                val finalColor = if (Utils.isColorTooDark(color)) {
                    Utils.mixTwoColors(defaultColor, color, 0.25f)
                } else {
                    color
                }
                colorChangeObservable.onNext(finalColor)
            }, {
                colorChangeObservable.onNext(defaultColor)
            })
    }

    override fun onShowFileChooser(
        webView: WebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams
    ): Boolean {
        // Ensure that previously set callbacks are resolved.
        this.filePathCallback?.onReceiveValue(null)
        this.filePathCallback = filePathCallback
        return runCatching {
            fileChooserParams.createIntent().apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(
                    Intent.EXTRA_ALLOW_MULTIPLE,
                    fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                )
            }.let(fileChooserObservable::onNext)
            true
        }.getOrElse {
            this.filePathCallback?.onReceiveValue(null)
            this.filePathCallback = null
            false
        }
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        customViewCallback = callback
        showCustomViewObservable.onNext(view)
    }

    override fun onHideCustomView() {
        hideCustomViewObservable.onNext(Unit)
        customViewCallback = null
    }

    override fun requestPermissions(permissions: Set<String>, onGrant: (Boolean) -> Unit) {
        val missingPermissions = permissions
            .filter { !PermissionX.isGranted(activity, it) }

        if (missingPermissions.isEmpty()) {
            onGrant(true)
        } else {
            PermissionX.init(activity).permissions(missingPermissions)
                .request { allGranted, _, _ ->
                    onGrant(allGranted)
                }
        }
    }

    override fun requestResources(
        source: String,
        resources: Array<String>,
        onGrant: (Boolean) -> Unit
    ) {
        activity.runOnUiThread {
            val resourcesString = resources.joinToString(separator = "\n")
            BrowserDialog.showPositiveNegativeDialog(
                activity = activity,
                title = R.string.title_permission_request,
                message = R.string.message_permission_request,
                messageArguments = arrayOf(source, resourcesString),
                positiveButton = DialogItem(title = R.string.action_allow) { onGrant(true) },
                negativeButton = DialogItem(title = R.string.action_dont_allow) { onGrant(false) },
                onCancel = { onGrant(false) }
            )
        }
    }

    override fun onPermissionRequest(request: PermissionRequest) {
        if (userPreferences.webRtcEnabled) {
            webRtcPermissionsModel.requestPermission(request, this)
        } else {
            request.deny()
        }
    }

    override fun onGeolocationPermissionsShowPrompt(
        origin: String,
        callback: GeolocationPermissions.Callback
    ) {
        if (!userPreferences.locationEnabled) {
            callback.invoke(origin, false, true)
            return
        }
        when (sitePermissionStore.decision(origin, SitePermissionKey.LOCATION)) {
            SitePermissionDecision.DENY -> callback.invoke(origin, false, true)
            SitePermissionDecision.ALLOW -> {
                requestAndroidLocationPermission(origin, callback, remember = true)
            }
            SitePermissionDecision.DEFAULT,
            SitePermissionDecision.ASK -> {
                requestAndroidLocationPermission(origin, callback, remember = false)
            }
        }
    }

    private fun requestAndroidLocationPermission(
        origin: String,
        callback: GeolocationPermissions.Callback,
        remember: Boolean
    ) {
        PermissionX.init(activity).permissions(Manifest.permission.ACCESS_FINE_LOCATION)
            .request { allGranted, _, _ ->
                if (allGranted) {
                    if (remember) {
                        callback.invoke(origin, true, true)
                        return@request
                    }
                    MaterialAlertDialogBuilder(activity).apply {
                        setTitle(R.string.location)
                        val org = if (origin.length > 50) "${origin.take(50)}..." else origin
                        setMessage(org + activity.getString(R.string.message_location))
                        setCancelable(true)
                        setPositiveButton(R.string.action_allow) { _, _ ->
                            hapticFeedback.success(HapticFeedbackController.Category.PERMISSIONS)
                            sitePermissionStore.setDecision(
                                origin,
                                SitePermissionKey.LOCATION,
                                SitePermissionDecision.ALLOW
                            )
                            callback.invoke(origin, true, remember)
                        }
                        setNegativeButton(R.string.action_dont_allow) { _, _ ->
                            hapticFeedback.warning(HapticFeedbackController.Category.PERMISSIONS)
                            sitePermissionStore.setDecision(
                                origin,
                                SitePermissionKey.LOCATION,
                                SitePermissionDecision.DENY
                            )
                            callback.invoke(origin, false, remember)
                        }
                    }.resizeAndShow()
                } else {
                    // Android denied the runtime permission. Complete the web request explicitly
                    // so Chromium does not leave a pending geolocation callback behind.
                    hapticFeedback.warning(HapticFeedbackController.Category.PERMISSIONS)
                    callback.invoke(origin, false, remember)
                }
            }
    }

    companion object {
        private const val CONSOLE_TAG = "WebViewConsole"
    }

    /**
     * The factory for constructing the per-tab client.
     */
    @AssistedFactory
    interface Factory {

        /**
         * Create the client for the tab.
         */
        fun create(tabId: Int): TabWebChromeClient
    }
}
