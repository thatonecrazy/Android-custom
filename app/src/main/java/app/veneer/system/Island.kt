package app.veneer.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Region
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import android.app.PendingIntent
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Things that make the island pop open for a few seconds. */
sealed class IslandEvent {
    data class Charging(val percent: Int) : IslandEvent()
    data class Notification(
        val app: String,
        val title: String,
        val text: String,
        val icon: Bitmap?,
        val open: PendingIntent?,
        /** The notification's key, so opening it can also clear it when it asks to be cleared. */
        val key: String? = null,
        val autoCancel: Boolean = false,
    ) : IslandEvent()
}

/** Whether the quick actions drop-down is open. The island and its window both follow this. */
object IslandPanel {
    val open = MutableStateFlow(false)
    private val _outside = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** A tap somewhere off the island: whatever was expanded folds back. */
    val outside: SharedFlow<Unit> = _outside.asSharedFlow()

    fun close() {
        open.value = false
    }

    fun tappedOutside() {
        open.value = false
        _outside.tryEmit(Unit)
    }
}

/**
 * The island window's flags: never steals taps meant for other apps, and hears about taps outside
 * it. While nothing of the island is showing ([touchable] false) no tap stops at its window at all.
 */
internal fun islandWindowFlags(panelOpen: Boolean, touchable: Boolean = true): Int {
    var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    // Only while the drop-down is open does the window take focus, so Back can close it.
    if (!panelOpen) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    return flags
}

/**
 * The root of the island's window, holding its Compose view. Catches the two things Compose can't
 * see on its own: a tap outside the window (ACTION_OUTSIDE, from FLAG_WATCH_OUTSIDE_TOUCH) and the
 * Back key. An error while the island is measured, laid out, drawn or touched goes to [onError],
 * which takes the island down instead of Veneer.
 */
internal class IslandFrame(context: Context) : FrameLayout(context) {
    private companion object {
        /** How soon after a touch on the island a touch elsewhere is still counted as part of it. */
        const val OUTSIDE_GRACE_MS = 250L
    }

    var onOutside: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null
    var onError: ((Throwable) -> Unit)? = null
    private var failed = false

    private fun fail(e: Throwable) {
        if (failed) return
        failed = true
        onError?.invoke(e)
    }

    /** Told whether an app is full screen right now (the status bar hidden), for "Hide in full screen apps". */
    var onFullScreen: ((Boolean) -> Unit)? = null

    init {
        // Never quite zero-sized, so the window keeps hearing about the status bar while the island is hidden.
        minimumWidth = 1
        minimumHeight = 1
        if (Build.VERSION.SDK_INT >= 30) {
            setOnApplyWindowInsetsListener { v, insets ->
                onFullScreen?.invoke(!insets.isVisible(android.view.WindowInsets.Type.statusBars()))
                v.onApplyWindowInsets(insets)
            }
        } else {
            @Suppress("DEPRECATION")
            setOnSystemUiVisibilityChangeListener { flags ->
                onFullScreen?.invoke(flags and android.view.View.SYSTEM_UI_FLAG_FULLSCREEN != 0)
            }
        }
    }

    /** Adds the island's view. Compose builds the island right here, so an error while it does is caught. */
    fun addContent(view: android.view.View) {
        if (failed) return
        try {
            addView(view)
        } catch (e: Throwable) {
            fail(e)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (failed) return setMeasuredDimension(1, 1)
        try {
            // The island always gets the whole screen to measure in. Android first offers a window that
            // wraps its contents only a dialog's width (320 dp), then more; the island would change size
            // between the two over and over, which kept it moving and flickering.
            val screen = resources.displayMetrics
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(screen.widthPixels, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(screen.heightPixels, MeasureSpec.AT_MOST),
            )
        } catch (e: Throwable) {
            fail(e)
            setMeasuredDimension(1, 1)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (failed) return
        try {
            super.onLayout(changed, left, top, right, bottom)
        } catch (e: Throwable) {
            fail(e)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (failed) return
        try {
            super.dispatchDraw(canvas)
        } catch (e: Throwable) {
            fail(e)
        }
    }

    /** The last touch on the island itself: when it went down, and when it ended. */
    private var touchDownAt = -1L
    private var touchEndedAt = -1L

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            // The same touch that just opened the island (Android can report it as "outside" while the
            // window changes size), or one right after it, isn't a tap somewhere else.
            val sameTouch = ev.downTime == touchDownAt
            val justTouched = touchEndedAt >= 0 && ev.eventTime - touchEndedAt in 0..OUTSIDE_GRACE_MS
            if (!sameTouch && !justTouched) onOutside?.invoke()
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> touchDownAt = ev.downTime
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchEndedAt = ev.eventTime
        }
        if (failed) return false
        return try {
            super.dispatchTouchEvent(ev)
        } catch (e: Throwable) {
            fail(e)
            true
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && onBack != null) {
            if (event.action == KeyEvent.ACTION_UP) onBack?.invoke()
            return true
        }
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: Throwable) {
            fail(e)
            false
        }
    }

    /**
     * Only the island, its alarm bubble and the drop-down take taps; the see-through rest of the
     * window (the room for its glow, the space beside the pill) lets them through. Android 14+.
     */
    fun setTouchArea(areas: List<androidx.compose.ui.geometry.Rect>) {
        if (areas.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 34) {
            val region = Region()
            for (r in areas) region.union(android.graphics.Rect(r.left.toInt(), r.top.toInt(), kotlin.math.ceil(r.right).toInt(), kotlin.math.ceil(r.bottom).toInt()))
            runCatching { rootSurfaceControl?.setTouchableRegion(region) }
        }
    }
}

object IslandEvents {
    private val _events = MutableSharedFlow<IslandEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<IslandEvent> = _events.asSharedFlow()
    fun post(event: IslandEvent) {
        _events.tryEmit(event)
    }
}
