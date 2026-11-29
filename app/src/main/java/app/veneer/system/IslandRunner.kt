package app.veneer.system

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.veneer.VeneerApp
import app.veneer.data.IslandConfig
import app.veneer.ui.island.IslandHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** How the island gets onto the screen. */
enum class IslandMode(val label: String) {
    /** Through Veneer's accessibility service: above the status bar and the lock screen. */
    AboveStatusBar("over the status bar"),

    /** As an "Appear on top" window: over every app and the home screen, under the status bar's own icons. */
    AppOverlay("over your apps"),
}

/** The screen edge the front camera is on: the top when the phone is upright, a side when it's turned. */
enum class IslandEdge { Top, Left, Right, Bottom }

/** The front camera: which edge it's on, its middle along that edge, and how far its middle is from the edge, in pixels. */
data class CameraSpot(val edge: IslandEdge, val along: Int, val depth: Int)

/** Where the island's window goes: a WindowManager gravity and offsets. */
data class IslandPlacement(val gravity: Int, val x: Int, val y: Int)

/** How the island inside the window should lay itself out. */
data class IslandLayout(
    val edge: IslandEdge = IslandEdge.Top,
    /** Room to leave at the top of a card so its text clears the status bar's own icons, in dp. */
    val cardTopGapDp: Int = 0,
)

/**
 * Puts the island's resting pill on the middle of the camera. [nudgeX] and [nudgeY] are the user's
 * nudges as seen with the phone upright, so they turn with the phone and stay on the camera.
 * [pillShort] is the pill's thickness; the window grows away from the edge as the island opens.
 */
@SuppressLint("RtlHardcoded") // the camera is on the screen's own left or right, whatever the language
internal fun placeIsland(spot: CameraSpot, screenW: Int, screenH: Int, pillShort: Int, nudgeX: Int, nudgeY: Int): IslandPlacement {
    val fromEdge = max(0, spot.depth - pillShort / 2 + nudgeY)
    return when (spot.edge) {
        IslandEdge.Top -> IslandPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, spot.along - screenW / 2 + nudgeX, fromEdge)
        IslandEdge.Bottom -> IslandPlacement(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, spot.along - screenW / 2 - nudgeX, fromEdge)
        IslandEdge.Left -> IslandPlacement(Gravity.LEFT or Gravity.CENTER_VERTICAL, fromEdge, spot.along - screenH / 2 - nudgeX)
        IslandEdge.Right -> IslandPlacement(Gravity.RIGHT or Gravity.CENTER_VERTICAL, fromEdge, spot.along - screenH / 2 + nudgeX)
    }
}

/**
 * Finds the front camera from the display cutout, or guesses the middle of the edge the top of the
 * phone is on. [statusBar] is the status bar's height, for phones without a cutout.
 */
internal fun findCamera(cutout: List<Rect>, rotation: Int, screenW: Int, screenH: Int, statusBar: Int, edgeGap: Int): CameraSpot {
    // The cutout closest to an edge's middle is the camera; a notch or hole on the top edge is the common case.
    val hole = cutout.filter { !it.isEmpty }.minByOrNull { r ->
        minOf(r.top, r.left, screenW - r.right, screenH - r.bottom)
    }
    if (hole != null) {
        val distances = listOf(
            IslandEdge.Top to hole.top,
            IslandEdge.Left to hole.left,
            IslandEdge.Right to screenW - hole.right,
            IslandEdge.Bottom to screenH - hole.bottom,
        )
        return when (distances.minByOrNull { it.second }!!.first) {
            IslandEdge.Top -> CameraSpot(IslandEdge.Top, hole.centerX(), hole.centerY())
            IslandEdge.Left -> CameraSpot(IslandEdge.Left, hole.centerY(), hole.centerX())
            IslandEdge.Right -> CameraSpot(IslandEdge.Right, hole.centerY(), screenW - hole.centerX())
            IslandEdge.Bottom -> CameraSpot(IslandEdge.Bottom, hole.centerX(), screenH - hole.centerY())
        }
    }
    return when (rotation) {
        Surface.ROTATION_90 -> CameraSpot(IslandEdge.Left, screenH / 2, edgeGap)
        Surface.ROTATION_270 -> CameraSpot(IslandEdge.Right, screenH / 2, edgeGap)
        Surface.ROTATION_180 -> CameraSpot(IslandEdge.Bottom, screenW / 2, edgeGap)
        else -> CameraSpot(IslandEdge.Top, screenW / 2, max(statusBar / 2, edgeGap))
    }
}

/**
 * Keeps the island on screen for as long as it's turned on and Android allows it. It runs in the
 * app's process, which Android keeps alive while the island's window is showing and while Veneer
 * has notification access; it starts again on its own after a reboot or an update.
 */
@SuppressLint("StaticFieldLeak") // the app itself and, while it's connected, Veneer's accessibility service; both let go of in time
object IslandRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: VeneerApp? = null
    private var accessibility: AccessibilityService? = null
    private var window: IslandWindow? = null
    private var watchJob: Job? = null

    private val _mode = MutableStateFlow<IslandMode?>(null)

    /** How the island is showing right now, or null when it isn't. */
    val mode: StateFlow<IslandMode?> = _mode.asStateFlow()

    private val _layout = MutableStateFlow(IslandLayout())
    val layout: StateFlow<IslandLayout> = _layout.asStateFlow()

    /** True while an app is full screen (its status bar hidden), for "Hide in full screen apps". */
    val fullScreen = MutableStateFlow(false)

    /** Goes up whenever something the island depends on may have changed (a permission, the rotation). */
    private val checks = MutableStateFlow(0)

    /** Starts watching the island's settings. Safe to call any number of times. */
    fun start(app: VeneerApp) {
        if (this.app === app) return
        // A new app instance (only ever in tests): drop everything tied to the old one.
        watchJob?.cancel()
        window?.hide()
        window = null
        _mode.value = null
        accessibility = null
        this.app = app
        runCatching {
            app.getSystemService(AppOpsManager::class.java)?.startWatchingMode(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, app.packageName,
            ) { _, _ -> scope.launch { recheck() } }
        }
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = refresh()

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
        watchJob = scope.launch {
            combine(app.store.state.map { it.island }.distinctUntilChanged(), checks) { config, _ -> config }
                .collect { apply(it) }
        }
    }

    /** Looks again at what the island needs, e.g. after coming back from Android's settings. */
    fun recheck() {
        checks.value++
    }

    /** The accessibility service connected: the island moves above the status bar. */
    fun attachAccessibility(service: AccessibilityService) {
        accessibility = service
        (service.applicationContext as? VeneerApp)?.let { start(it) }
        recheck()
    }

    fun detachAccessibility(service: AccessibilityService) {
        if (accessibility !== service) return
        accessibility = null
        // Its window goes with it; show the island the other way if that's allowed.
        if (window?.mode == IslandMode.AboveStatusBar) {
            window?.hide()
            window = null
            _mode.value = null
        }
        recheck()
    }

    /** Re-places the island after the screen turns or its size changes. */
    fun refresh() {
        scope.launch { window?.let { w -> w.update(w.config) } }
    }

    /** Whether the island can be shown at all right now: either way onto the screen is allowed. */
    fun canRun(context: Context): Boolean = accessibility != null || canDrawOverlays(context)

    fun canDrawOverlays(context: Context): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    private fun apply(config: IslandConfig) {
        val app = app ?: return
        val want = when {
            !config.enabled -> null
            accessibility != null -> IslandMode.AboveStatusBar
            canDrawOverlays(app) -> IslandMode.AppOverlay
            else -> null
        }
        val current = window
        if (want == null) {
            current?.hide()
            window = null
            _mode.value = null
            fullScreen.value = false
            return
        }
        if (current != null && current.mode == want) {
            current.update(config)
            return
        }
        current?.hide()
        val next = IslandWindow(if (want == IslandMode.AboveStatusBar) accessibility!! else app, want)
        if (next.show(config)) {
            window = next
            _mode.value = want
        } else {
            window = null
            _mode.value = null
        }
    }

    internal fun publishLayout(layout: IslandLayout) {
        _layout.value = layout
    }
}

/**
 * The island's window. As an accessibility overlay it sits above the status bar; as an "Appear on
 * top" window it sits over every app. It wraps the island tightly, so taps anywhere else go to
 * whatever is underneath.
 */
internal class IslandWindow(base: Context, val mode: IslandMode) {
    private val type = if (mode == IslandMode.AboveStatusBar) {
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    } else {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    }

    /**
     * A window context on Android 11+, so the window gets the right screen size and rotation.
     * Android 11 only makes one from a context tied to a screen; if a phone refuses, the app's own
     * context still works.
     */
    private val context: Context = if (mode == IslandMode.AppOverlay && Build.VERSION.SDK_INT >= 30) {
        runCatching {
            val display = base.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            if (Build.VERSION.SDK_INT >= 31) base.createWindowContext(display, type, null)
            else base.createDisplayContext(display).createWindowContext(type, null)
        }.getOrDefault(base)
    } else base

    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: IslandFrame? = null
    private var owner: OverlayOwner? = null
    private var panelJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var config: IslandConfig = IslandConfig()
        private set

    fun show(next: IslandConfig): Boolean {
        config = next
        val o = OverlayOwner().also { it.start() }
        val compose = ComposeView(context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { IslandHost() }
        }
        val frame = IslandFrame(context).apply {
            addView(compose)
            // A tap anywhere else, or Back, closes the drop-down. The tap still reaches the app underneath.
            onOutside = { IslandPanel.tappedOutside() }
            onBack = { IslandPanel.close() }
            onFullScreen = { IslandRunner.fullScreen.value = it }
        }
        val added = runCatching { windows.addView(frame, params(next)) }.isSuccess
        if (!added) {
            o.stop()
            return false
        }
        view = frame
        owner = o
        panelJob = scope.launch { IslandPanel.open.collect { update(config) } }
        return true
    }

    fun update(next: IslandConfig) {
        config = next
        view?.let { runCatching { windows.updateViewLayout(it, params(next)) } }
    }

    fun hide() {
        panelJob?.cancel()
        panelJob = null
        IslandPanel.close()
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        owner?.stop()
        owner = null
    }

    private fun params(c: IslandConfig): WindowManager.LayoutParams {
        val density = context.resources.displayMetrics.density
        val metrics = screen()
        val spot = findCamera(metrics.cutout, metrics.rotation, metrics.width, metrics.height, metrics.statusBar, (6 * density).roundToInt())
        val placement = placeIsland(
            spot, metrics.width, metrics.height,
            pillShort = (c.heightDp.coerceIn(20, 60) * density).roundToInt(),
            nudgeX = (c.nudgeXDp * density).roundToInt(),
            nudgeY = (c.nudgeYDp * density).roundToInt(),
        )
        // Under the status bar's own icons, a card's text starts below them.
        val gap = if (mode == IslandMode.AppOverlay && spot.edge == IslandEdge.Top) {
            ((metrics.statusBar - placement.y) / density).roundToInt().coerceAtLeast(0)
        } else 0
        IslandRunner.publishLayout(IslandLayout(spot.edge, gap))
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            islandWindowFlags(IslandPanel.open.value),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = placement.gravity
            x = placement.x
            y = placement.y
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            title = "Veneer island"
        }
    }

    private class Screen(val width: Int, val height: Int, val rotation: Int, val statusBar: Int, val cutout: List<Rect>)

    private fun screen(): Screen {
        val res = context.resources
        @Suppress("DiscouragedApi", "InternalInsetResource")
        val statusBarRes = res.getIdentifier("status_bar_height", "dimen", "android").takeIf { it != 0 }?.let { res.getDimensionPixelSize(it) } ?: 0
        @Suppress("DEPRECATION")
        val display = windows.defaultDisplay
        val rotation = runCatching { display.rotation }.getOrDefault(Surface.ROTATION_0)
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val m = windows.currentWindowMetrics
                val insets = m.windowInsets
                val bar = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.takeIf { it > 0 } ?: statusBarRes
                return Screen(m.bounds.width(), m.bounds.height(), rotation, bar, insets.displayCutout?.boundingRects.orEmpty())
            }
        }
        val size = android.graphics.Point().also {
            @Suppress("DEPRECATION")
            display.getRealSize(it)
        }
        val cutout = if (Build.VERSION.SDK_INT >= 29) runCatching { display.cutout?.boundingRects.orEmpty() }.getOrDefault(emptyList()) else emptyList()
        return Screen(size.x, size.y, rotation, statusBarRes, cutout)
    }
}

/** Gives the overlay's Compose view the lifecycle an Activity normally provides. */
internal class OverlayOwner : SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start() {
        saved.performAttach()
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
