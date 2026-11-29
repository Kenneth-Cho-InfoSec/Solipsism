package com.arcturus.browser.browser.tab

import com.arcturus.browser.BuildConfig
import com.arcturus.browser.R
import com.arcturus.browser.IncognitoBrowserActivity
import com.arcturus.browser.adblock.lists.AddListResult
import com.arcturus.browser.adblock.lists.FilterListDetector
import com.arcturus.browser.adblock.lists.FilterListKind
import com.arcturus.browser.adblock.lists.RemoteFilterListManager
import com.arcturus.browser.browser.BrowserActivity
import com.arcturus.browser.browser.di.IncognitoMode
import com.arcturus.browser.dialog.BrowserDialog
import com.arcturus.browser.dialog.DialogItem
import com.arcturus.browser.extensions.snackbar
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.log.Logger
import com.arcturus.browser.posttab.CremonaPostTabEngine
import com.arcturus.browser.posttab.PeekLinkDecision
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.security.NavigationThreat
import com.arcturus.browser.security.PrivacyStatsStore
import com.arcturus.browser.security.PrivacyUrlGuard
import com.arcturus.browser.utils.IntentUtils
import com.arcturus.browser.utils.NavigationSecurity
import com.arcturus.browser.utils.Utils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.app.Activity
import android.content.Intent
import android.os.Environment
import android.net.MailTo
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import javax.inject.Inject

/**
 * Handle URLs loaded by the [WebView] and determine if they should be loaded by the browser or
 * another app.
 */
class UrlHandler @Inject constructor(
    private val activity: Activity,
    private val logger: Logger,
    private val intentUtils: IntentUtils,
    private val filterListManager: RemoteFilterListManager,
    private val userPreferences: UserPreferences,
    private val privacyStatsStore: PrivacyStatsStore,
    @IncognitoMode private val incognitoMode: Boolean
) {

    private val allowedThreatUrls = mutableSetOf<String>()

    /**
     * Return true if the [url] should be loaded by another app or in another way, false if the
     * browser can let the [view] continue loading as it wants.
     */
    private val trustedRoots: List<File> by lazy {
        listOf(
            File(activity.filesDir, "generated-html"),
            File(activity.filesDir, "homepage")
        )
    }

    fun shouldOverrideLoading(
        view: WebView,
        url: String,
        headers: Map<String, String>,
        isMainFrame: Boolean = true
    ): Boolean {
        if (isMainFrame && !NavigationSecurity.isTrustedInternalFileUrl(url, trustedRoots)) {
            // The generated Arcturus pages are the only pages that need file access. Reset this
            // before every other top-level navigation so a local page cannot retain the exception.
            // Skipped for subframes: touching WebSettings 24-48x per page is wasteful and
            // trips StrictMode stacks without benefit.
            view.settings.allowFileAccess = false
        }
        if (url == HISTORY_CLEAR_URL) {
            (activity as? BrowserActivity)?.clearAllHistoryFromHistoryPage()
            return true
        }
        if (url == HISTORY_DECOY_URL) {
            (activity as? BrowserActivity)?.showHistoryDecoyModePrompt()
            return true
        }
        if (url == DOWNLOADS_CLEAR_URL) {
            (activity as? BrowserActivity)?.clearAllDownloadsFromDownloadsPage()
            return true
        }
        if (url == DOWNLOADS_DECOY_URL) {
            (activity as? BrowserActivity)?.showDownloadDecoyModePrompt()
            return true
        }
        if (url.startsWith(DECOY_DOWNLOAD_URL_PREFIX)) return true
        if (incognitoMode) {
            // If we are in incognito, immediately load, we don't want the url to leave the app
            return continueLoadingUrl(view, url, headers, isMainFrame)
        }
        if (URLUtil.isAboutUrl(url)) {
            // If this is an about page, immediately load, we don't need to leave the app
            return continueLoadingUrl(view, url, headers, isMainFrame)
        }
        if (FilterListDetector.isCandidate(url)) {
            // Offer to subscribe to filter-list links instead of rendering them as text.
            showFilterListOffer(url)
            return true
        }

        return if (isMailOrIntent(url, view) || intentUtils.startActivityForUrl(view, url)) {
            // If it was a mailto: link, or an intent, or could be launched elsewhere, do that
            true
        } else {
            // If none of the special conditions was met, continue with loading the url
            continueLoadingUrl(view, url, headers, isMainFrame)
        }
    }

    /**
     * Asks whether a navigated filter-list link should be subscribed to.
     */
    private fun showFilterListOffer(url: String) {
        BrowserDialog.showPositiveNegativeDialog(
            activity,
            R.string.filter_list_detected_title,
            R.string.filter_list_detected_message,
            messageArguments = arrayOf(url),
            positiveButton = DialogItem(title = R.string.filter_list_add_button) {
                filterListManager.addList(url, ::onFilterListAdded)
            },
            negativeButton = DialogItem(title = android.R.string.cancel) {},
            onCancel = {}
        )
    }

    private fun onFilterListAdded(result: AddListResult) {
        val message = when (result) {
            is AddListResult.Added ->
                if (result.kind == FilterListKind.ABP) {
                    R.string.filter_list_added_abp
                } else {
                    R.string.filter_list_added_hosts
                }
            AddListResult.Duplicate -> R.string.filter_list_duplicate
            AddListResult.InvalidUrl,
            AddListResult.DownloadFailed -> R.string.problem_download
            AddListResult.UnrecognizedFormat -> R.string.filter_list_unrecognized
        }
        activity.toast(message)
    }

    private fun continueLoadingUrl(
        webView: WebView,
        url: String,
        headers: Map<String, String>,
        isMainFrame: Boolean = true
    ): Boolean {
        if (!NavigationSecurity.isAllowedTopLevelNavigation(url, trustedRoots)) {
            webView.stopLoading()
            return true
        }
        if (isMainFrame) {
            if (userPreferences.navigationThreatGuardEnabled && url !in allowedThreatUrls) {
                PrivacyUrlGuard.inspectNavigation(url)?.let { threat ->
                    privacyStatsStore.recordThreatBlocked()
                    webView.stopLoading()
                    showThreatInterstitial(webView, url, headers, threat)
                    return true
                }
            }
            if (userPreferences.stripTrackingParamsEnabled) {
                val cleaned = PrivacyUrlGuard.stripTrackingParams(url)
                if (cleaned.strippedCount > 0) {
                    privacyStatsStore.recordParamsStripped(cleaned.strippedCount)
                    webView.loadUrl(cleaned.url, headers)
                    return true
                }
            }
            if (!incognitoMode && userPreferences.isPeekActive && url.startsWith("http")) {
                val currentHost = runCatching { webView.url?.toUri()?.host }.getOrNull().orEmpty()
                val targetHost = runCatching { url.toUri().host }.getOrNull().orEmpty()
                if (currentHost.isNotBlank() && targetHost.isNotBlank()) {
                    val decision = CremonaPostTabEngine.classifyLinkAction(
                        sourceHost = currentHost,
                        targetHost = targetHost,
                        targetUrl = url,
                        peekExternalOnly = userPreferences.postTabPeekExternalOnly,
                    )
                    if (decision == PeekLinkDecision.OPEN_PEEK) {
                        (activity as? BrowserActivity)?.openPeekSheet(url)
                        return true
                    }
                }
            }
        }
        return when {
            // Per WebViewClient docs: do NOT call loadUrl with the same URL then
            // return true; it cancels + restarts the load. Return false instead.
            // Headers only apply to main-frame loadUrl; subframes must not reload.
            headers.isEmpty() || !isMainFrame -> false
            else -> {
                webView.loadUrl(url, headers)
                true
            }
        }
    }

    private fun showThreatInterstitial(
        webView: WebView,
        url: String,
        headers: Map<String, String>,
        threat: NavigationThreat,
    ) {
        val message = when (threat) {
            is NavigationThreat.Homograph -> activity.getString(
                R.string.threat_guard_message_homograph,
                threat.unicodeHost,
                threat.asciiHost,
            )
            is NavigationThreat.MalwareHost -> activity.getString(
                R.string.threat_guard_message_malware,
                threat.host,
            )
            is NavigationThreat.CleartextExecutable -> activity.getString(
                R.string.threat_guard_message_cleartext_exe,
                threat.extension,
            )
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.threat_guard_title)
            .setMessage(message)
            .setNegativeButton(R.string.threat_guard_go_back, null)
            .setNeutralButton(R.string.threat_guard_open_incognito) { _, _ ->
                IncognitoBrowserActivity.launch(activity, url)
            }
            .setPositiveButton(R.string.threat_guard_continue) { _, _ ->
                allowedThreatUrls += url
                webView.loadUrl(url, headers)
            }
            .show()
    }

    private fun isMailOrIntent(url: String, view: WebView): Boolean {
        if (url.startsWith("mailto:")) {
            val mailTo = MailTo.parse(url)
            val i = Utils.newEmailIntent(mailTo.to, mailTo.subject, mailTo.body, mailTo.cc)
            activity.startActivity(i)
            view.reload()
            return true
        } else if (url.startsWith("intent://")) {
            // All intent:// URLs must go through IntentUtils, which rejects unsafe data schemes.
            return intentUtils.startActivityForUrl(view, url)
        } else if (URLUtil.isFileUrl(url)) {
            if (NavigationSecurity.isTrustedInternalFileUrl(url, trustedRoots)) {
                return false
            }
            val path = runCatching { url.toUri().path }.getOrNull()
            val file = path?.let(::File)

            if (file?.isFile == true) {
                val downloadsRoot = runCatching {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        .canonicalFile
                }.getOrNull()
                val canonicalFile = runCatching { file.canonicalFile }.getOrNull()
                val isDownload = downloadsRoot != null && canonicalFile != null &&
                    (canonicalFile == downloadsRoot ||
                        canonicalFile.path.startsWith(downloadsRoot.path + File.separator))
                if (!isDownload) return true

                try {
                    val newMimeType = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(Utils.guessFileExtension(file.toString()))
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    val contentUri = FileProvider.getUriForFile(
                        activity,
                        BuildConfig.APPLICATION_ID + ".fileprovider",
                        canonicalFile
                    )
                    intent.setDataAndType(contentUri, newMimeType)

                    activity.startActivity(intent)
                } catch (e: Exception) {
                    logger.log(TAG, "Unable to open downloaded file", e)
                }

            } else {
                activity.snackbar(R.string.message_open_download_fail)
            }
            return true
        }
        return false
    }

    companion object {
        private const val TAG = "UrlHandler"
        private const val HISTORY_CLEAR_URL = "arcturus://clear-history"
        private const val HISTORY_DECOY_URL = "arcturus://decoy-mode"
        private const val DOWNLOADS_CLEAR_URL = "arcturus://clear-download-history"
        private const val DOWNLOADS_DECOY_URL = "arcturus://download-decoy-mode"
        private const val DECOY_DOWNLOAD_URL_PREFIX = "arcturus://decoy-download/"
    }
}
