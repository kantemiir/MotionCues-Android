package app.motioncues.engine

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import app.motioncues.settings.SettingsRepository
import kotlin.math.min

/**
 * Owns the single overlay window with the dots. Lives in the app process so that a tile
 * click can show the window before the foreground service starts (Android 15 requires a
 * visible overlay window for that).
 *
 * The whole window's alpha stays at or below the system maximum obscuring opacity
 * (0.8), so touches pass through to the app underneath.
 */
object OverlayController {
    private val main = Handler(Looper.getMainLooper())
    private var view: DotsOverlayView? = null
    private var params: WindowManager.LayoutParams? = null
    private var windowManager: WindowManager? = null
    private var visible = false
    private val pending = mutableListOf<() -> Unit>()
    private val pendingFail = mutableListOf<() -> Unit>()

    val isShown: Boolean get() = view != null

    /** Shows the overlay (if not shown yet) and calls [onVisible] once the window is visible. Main thread only. */
    fun show(context: Context, onVisible: (() -> Unit)? = null, onFailure: (() -> Unit)? = null) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(context, onVisible, onFailure) }
            return
        }
        if (view != null) {
            if (onVisible != null) { if (visible) onVisible() else pending += onVisible }
            if (onFailure != null && !visible) pendingFail += onFailure
            return
        }
        if (onVisible != null) pending += onVisible
        if (onFailure != null) pendingFail += onFailure

        try {
            attach(context.applicationContext)
        } catch (e: RuntimeException) {
            AppLog.e("OVERLAY", "не удалось показать оверлей", e)
            val failures = pendingFail.toList()
            pending.clear()
            pendingFail.clear()
            hide()
            failures.forEach { it() }
        }
    }

    private fun attach(app: Context) {
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val windowContext = app.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = windowContext.getSystemService(WindowManager::class.java)
        val maxObscuring = windowContext.getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch ?: 0.8f
        DebugStats.maxObscuring = maxObscuring

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "MotionCues dots"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            alpha = safeAlpha(SettingsRepository.dots.value.cue.windowAlpha, maxObscuring)
        }

        lateinit var v: DotsOverlayView
        v = DotsOverlayView(
            windowContext,
            onFirstVisible = { if (view === v) markVisible() },
            onOpacityChanged = { opacity -> setOpacity(opacity) },
        )
        view = v
        params = lp
        windowManager = wm
        visible = false
        wm.addView(v, lp)
        // Activity transitions also permit background starts if the display is asleep.
        main.postDelayed({ if (view === v && !visible) markVisible() }, VISIBLE_TIMEOUT_MS)
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { hide() }
            return
        }
        val v = view ?: return
        runCatching { windowManager?.removeView(v) }
        view = null
        params = null
        windowManager = null
        visible = false
        highRefresh = false
        DebugStats.highRefresh = false
        pending.clear()
        pendingFail.clear()
    }

    private var highRefresh = false

    /**
     * Asks for the display's top refresh rate only while the dots move, and gives the choice back to
     * the system when they rest. Holding 120–144 Hz all the time stops the screen from lowering its
     * rate on still content and costs battery and heat. Main thread.
     */
    fun setHighRefresh(on: Boolean) {
        if (on == highRefresh) return
        val v = view ?: return
        val lp = params ?: return
        highRefresh = on
        lp.preferredRefreshRate = if (on) v.maxRefreshRate() else 0f
        runCatching { windowManager?.updateViewLayout(v, lp) }
        DebugStats.highRefresh = on
    }

    /** A module wants to draw (a reminder, a pause, breathing): wakes the resting frame loop. Any thread. */
    fun wakeView() {
        main.post { view?.poke() }
    }

    /** Pauses the frame loop and 10 Hz idle checks while the display is off. Any thread. */
    fun setScreenOn(on: Boolean) {
        main.post {
            if (!on) setHighRefresh(false)
            view?.setScreenOn(on)
        }
    }

    private fun markVisible() {
        if (visible) return
        visible = true
        pendingFail.clear()
        val callbacks = pending.toList()
        pending.clear()
        callbacks.forEach { it() }
    }

    private const val VISIBLE_TIMEOUT_MS = 1500L

    private fun setOpacity(opacity: Float) {
        val lp = params ?: return
        val v = view ?: return
        val a = safeAlpha(opacity, DebugStats.maxObscuring.takeIf { it > 0f } ?: 0.8f)
        if (lp.alpha != a) {
            lp.alpha = a
            runCatching { windowManager?.updateViewLayout(v, lp) }
        }
        DebugStats.windowAlpha = a
    }

    private fun safeAlpha(requested: Float, maxObscuring: Float): Float =
        min(requested.coerceIn(0.1f, 1f), maxObscuring).also { DebugStats.windowAlpha = it }
}
