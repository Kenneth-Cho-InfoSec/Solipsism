package com.arcturus.browser.browser.tab

import android.webkit.WebView
import com.arcturus.browser.preference.SitePermissionDecision
import com.arcturus.browser.preference.SitePermissionKey
import com.arcturus.browser.preference.SitePermissionStore
import javax.inject.Inject
import javax.inject.Singleton

/** Applies best-effort script-level restrictions for APIs without WebView permission callbacks. */
@Singleton
class SitePermissionRuntime @Inject constructor(
    private val sitePermissionStore: SitePermissionStore
) {

    fun injectAfterPageFinished(view: WebView, url: String) {
        val blockedNames = SCRIPT_BLOCKED_KEYS
            .flatMap { (key, apis) ->
                if (sitePermissionStore.decision(url, key) == SitePermissionDecision.DENY) apis else emptyList()
            }
            .distinct()
        if (blockedNames.isEmpty()) return

        val namesLiteral = blockedNames.joinToString(prefix = "[", postfix = "]") { "'$it'" }
        val script =
            "(function(){const names=$namesLiteral;" +
                "for(const name of names){try{let target=window, key=name;" +
                "if(name.startsWith('navigator.')){target=navigator;key=name.substring(10);}" +
                "Object.defineProperty(target,key,{configurable:true,get:()=>undefined});}catch(e){}}})();"
        view.evaluateJavascript(script, null)
    }

    private companion object {
        val SCRIPT_BLOCKED_KEYS = mapOf(
            SitePermissionKey.NOTIFICATIONS to listOf("Notification"),
            SitePermissionKey.CLIPBOARD to listOf("navigator.clipboard"),
            SitePermissionKey.MOTION_SENSORS to listOf("DeviceMotionEvent", "DeviceOrientationEvent"),
            SitePermissionKey.NFC to listOf("navigator.nfc"),
            SitePermissionKey.USB to listOf("navigator.usb"),
            SitePermissionKey.SERIAL to listOf("navigator.serial"),
            SitePermissionKey.VIRTUAL_REALITY to listOf("navigator.xr"),
            SitePermissionKey.AUGMENTED_REALITY to listOf("navigator.xr"),
            SitePermissionKey.APPS_ON_DEVICE to listOf("navigator.getInstalledRelatedApps"),
            SitePermissionKey.FILE_EDITING to listOf(
                "showOpenFilePicker",
                "showSaveFilePicker",
                "showDirectoryPicker"
            )
        )
    }
}
