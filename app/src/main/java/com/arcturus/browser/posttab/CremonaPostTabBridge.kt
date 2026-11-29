package com.arcturus.browser.posttab

/**
 * Low-level JNI bridge to the Cremona 0.6.0 C11 runtime (`libarcturus_cremona.so`).
 */
internal object CremonaPostTabBridge {
    @JvmStatic
    external fun nativeClassifyPeekGesture(
        dxPx: Double,
        dyPx: Double,
        dtMs: Double,
        sheetHPx: Double,
    ): Int

    @JvmStatic
    external fun nativeClassifyLinkAction(
        sourceHost: String,
        targetHost: String,
        targetUrl: String,
        externalOnly: Boolean,
    ): Int

    @JvmStatic
    external fun nativeLayoutTrailGraph(serialized: String): String

    @JvmStatic
    external fun nativeCollectTrailBranch(serialized: String, rootTabId: Long): String

    @JvmStatic
    external fun nativeEvaluateWatchpinDiff(
        prevText: String,
        prevHash: String,
        nextText: String,
    ): String

    @JvmStatic
    external fun nativeCrystallizeTrail(
        trailTitle: String,
        serializedEntries: String,
    ): String
}
