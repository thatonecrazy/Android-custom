package app.veneer.system

import android.content.Context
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

/** The island window's flags: never steals taps meant for other apps, and hears about taps outside it. */
internal fun islandWindowFlags(panelOpen: Boolean): Int {
    var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    // Only while the drop-down is open does the window take focus, so Back can close it.
    if (!panelOpen) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    return flags
}

/**
 * Holds the island's Compose view. Catches the two things Compose can't see on its own: a tap
 * outside the window (ACTION_OUTSIDE, from FLAG_WATCH_OUTSIDE_TOUCH) and the Back key.
 */
internal class IslandFrame(context: Context) : FrameLayout(context) {
    var onOutside: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null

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

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutside?.invoke()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && onBack != null) {
            if (event.action == KeyEvent.ACTION_UP) onBack?.invoke()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

object IslandEvents {
    private val _events = MutableSharedFlow<IslandEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<IslandEvent> = _events.asSharedFlow()
    fun post(event: IslandEvent) {
        _events.tryEmit(event)
    }
}
