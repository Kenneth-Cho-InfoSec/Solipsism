/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package org.servo.servoview

import android.content.Context
import android.util.AttributeSet
import android.util.Log
import android.util.Size
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Compatibility host view for embedding hosts written against the pre-Compose ServoView API
 * (Antares' Android engine service). Delegates to the Compose-era internal Servo engine:
 * methods without a new-Servo equivalent are approximated or dropped as noted per method.
 */
class ServoView : SurfaceView, Choreographer.FrameCallback {

    /** Callbacks into the embedding host; mirrors the former Servo.Client surface. */
    interface Client {
        fun onAlert(message: String)
        fun onLoadStarted()
        fun onLoadEnded()
        fun onTitleChanged(title: String)
        fun onUrlChanged(url: String)
        fun onHistoryChanged(canGoBack: Boolean, canGoForward: Boolean) {}
        fun onImeShow()
        fun onImeHide()
        fun onMediaSessionMetadata(title: String, artist: String, album: String) {}
        fun onMediaSessionPlaybackStateChange(state: Int) {}
        fun onMediaSessionSetPositionState(duration: Float, position: Float, playbackRate: Float) {}
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var servo: Servo? = null
    private var client: Client? = null
    private var servoArgs: String? = null
    private var servoLog: String? = null
    private var experimentalMode = false
    private var initialUri: String? = null
    private var navigator: ServoNavigator? = null
    private var userAgent: String = ""
    private var darkTheme = false
    private var blockAds = false
    private var blockGifs = false
    private var contentBlockingPolicy = ""
    private var hostManagedInputMethod = false
    private var paused = false
    private val frameCallbackScheduled = AtomicBoolean(false)

    constructor(context: Context) : this(context, null)

    constructor(
        context: Context,
        client: Client,
        servoArgs: String?,
        servoLog: String?,
        experimentalMode: Boolean,
        initialUri: String?,
        navigator: ServoNavigator,
    ) : this(context) {
        setClient(client)
        setServoArgs(servoArgs, servoLog, experimentalMode)
        this.initialUri = initialUri
        this.navigator = navigator
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        addTouchables(arrayListOf(this))
        holder.addCallback(SurfaceHolderCallback())
    }

    fun setClient(client: Client) {
        this.client = client
    }

    /**
     * Leaves Android editor ownership with a separate embedding view while Servo continues to
     * receive web touch and key events through its explicit bridge.
     */
    fun setHostManagedInputMethod(enabled: Boolean) {
        hostManagedInputMethod = enabled
        if (enabled) clearFocus()
    }

    fun setServoArgs(args: String?, log: String?, experimentalMode: Boolean) {
        servoArgs = args
        servoLog = log
        this.experimentalMode = experimentalMode
        servo?.setExperimentalMode(experimentalMode)
    }

    fun requestVsync() {
        post {
            if (servo != null && frameCallbackScheduled.compareAndSet(false, true)) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) {
            servo?.onKeyDown(keyCode, event)
            return true
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) {
            servo?.onKeyUp(keyCode, event)
            return true
        }
        return false
    }

    fun commitText(text: String) {
        if (text.isNotEmpty()) servo?.imeInsertText(text)
    }

    fun sendKey(keyCode: Int) {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        servo?.onKeyDown(keyCode, down)
        servo?.onKeyUp(keyCode, up)
    }

    fun dismissIme() {
        servo?.imeDismissed()
    }

    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {
        if (!hostManagedInputMethod) requestFocus()

        val action = motionEvent.actionMasked
        val pointerIndex = motionEvent.actionIndex
        val pointerId = motionEvent.getPointerId(pointerIndex)
        val x = motionEvent.getX(pointerIndex)
        val y = motionEvent.getY(pointerIndex)

        when (action) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> servo?.touchDown(x, y, pointerId)
            MotionEvent.ACTION_MOVE -> servo?.touchMove(x, y, pointerId)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> servo?.touchUp(x, y, pointerId)
            MotionEvent.ACTION_CANCEL -> servo?.touchCancel(x, y, pointerId)
        }

        return true
    }

    override fun doFrame(frameTimeNanos: Long) {
        frameCallbackScheduled.set(false)
        servo?.onDoFrame(frameTimeNanos)
    }

    fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        frameCallbackScheduled.set(false)
        servo?.pausePainting()
    }

    fun onResume() {
        val surface = holder.surface
        if (width > 0 && surface != null && surface.isValid) {
            servo?.resumePainting(surface, Size(width, height))
        }
    }

    fun reload() {
        servo?.reload()
    }

    fun goBack() {
        servo?.goBack()
    }

    fun goForward() {
        servo?.goForward()
    }

    fun stop() {
        servo?.stop()
    }

    fun click(x: Float, y: Float) {
        // No click JNI in the new engine; synthesize the equivalent touch pair.
        servo?.touchDown(x, y, 0)
        servo?.touchUp(x, y, 0)
    }

    fun scroll(dx: Int, dy: Int, x: Int, y: Int) {
        // No scroll JNI in the new engine; approximate with a touch drag from (x, y).
        val engine = servo ?: return
        engine.touchDown(x.toFloat(), y.toFloat(), 0)
        engine.touchMove(x - dx.toFloat(), y - dy.toFloat(), 0)
        engine.touchUp(x - dx.toFloat(), y - dy.toFloat(), 0)
    }

    fun loadUri(uri: String) {
        servo?.loadUri(uri)
    }

    fun evaluateJavascript(script: String) {
        servo?.evaluateJavascript(script)
    }

    fun setUserAgent(value: String) {
        userAgent = value
        servo?.setUserAgent(value)
    }

    fun setTheme(dark: Boolean) {
        darkTheme = dark
        servo?.setTheme(dark)
    }

    fun setContentBlocking(blockAds: Boolean, blockGifs: Boolean, policy: String) {
        this.blockAds = blockAds
        this.blockGifs = blockGifs
        contentBlockingPolicy = policy
        servo?.setContentBlocking(blockAds, blockGifs, policy)
    }

    fun mediaSessionAction(action: Int) {
        // Dropped: the new Servo JNI surface has no media-session action entry point.
        Log.w(LOGTAG, "mediaSessionAction($action) dropped: unsupported by current Servo JNI")
    }

    fun setExperimentalMode(enable: Boolean) {
        experimentalMode = enable
        servo?.setExperimentalMode(enable)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(this)
        frameCallbackScheduled.set(false)
        servo?.glDispatcher?.close()
        scope.cancel()
        super.onDetachedFromWindow()
    }

    private inner class SurfaceHolderCallback : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            Log.d(LOGTAG, "surfaceCreated")

            val size = Size(width, height)
            val surface = holder.surface

            if (servo == null && !paused) {
                val engine = Servo(
                    args = servoArgs,
                    url = initialUri,
                    logStr = servoLog,
                    experimentalMode = experimentalMode,
                    userAgent = userAgent,
                    darkTheme = darkTheme,
                    scope = scope,
                    context = context,
                    navigator = navigator ?: ServoNavigator(),
                    onImeShow = { client?.onImeShow() },
                    onImeHide = { client?.onImeHide() },
                    onLoadingStateChange = { state ->
                        when (state) {
                            LoadingState.Loading -> client?.onLoadStarted()
                            LoadingState.Finished -> client?.onLoadEnded()
                        }
                    },
                    onTitleChange = { client?.onTitleChanged(it) },
                    onUrlChange = { client?.onUrlChanged(it) },
                    onAlert = { client?.onAlert(it) },
                )
                servo = engine
                engine.addPlatformWindow(size, resources.displayMetrics.density, surface)
                engine.setContentBlocking(blockAds, blockGifs, contentBlockingPolicy)
            } else {
                paused = false
                servo?.resumePainting(surface, size)
            }

            requestVsync()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            Log.d(LOGTAG, "surfaceChanged")
            servo?.resize(Size(width, height))
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            Log.d(LOGTAG, "surfaceDestroyed")
            paused = true
            Choreographer.getInstance().removeFrameCallback(this@ServoView)
            frameCallbackScheduled.set(false)
            servo?.pausePainting()
        }
    }

    private companion object {
        private const val LOGTAG = "ServoView"
    }
}
