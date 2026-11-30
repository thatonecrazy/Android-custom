package app.veneer.system

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.veneer.LockPlayerActivity
import app.veneer.data.MediaKind
import app.veneer.ui.launcher.NowPlaying
import app.veneer.veneer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * The full-size music player on the lock screen. While music plays it opens as the screen turns
 * off, so it's already there when the screen turns on; if the music started while the screen was
 * off, it opens as the screen turns on. It closes when the phone is unlocked, and when the screen
 * turns off with the music paused or stopped, so the next time the normal lock screen shows.
 */
@SuppressLint("StaticFieldLeak") // only ever the application context
object LockPlayer {
    private val _showing = MutableStateFlow(false)

    /** True while the player is on screen; the island steps aside so the music isn't shown twice. */
    val showing: StateFlow<Boolean> = _showing.asStateFlow()

    private val _locked = MutableStateFlow(false)

    /** True while the phone is locked. The island hides its quick settings then. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private var current: WeakReference<Activity>? = null

    /** For tests: whether music is playing, instead of asking Android. */
    @Volatile
    internal var playingForTest: Boolean? = null

    /** For tests: the song the player shows, instead of the phone's media sessions. */
    @Volatile
    internal var musicForTest: LockMusic? = null

    /** For tests: lyrics for the player, instead of asking LRCLIB. */
    @Volatile
    internal var lyricsForTest: (suspend (LockMusic) -> LyricsResult)? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> screenOff(context)
                Intent.ACTION_SCREEN_ON -> screenOn(context)
                Intent.ACTION_USER_PRESENT -> unlocked()
            }
        }
    }

    /** Starts listening for the screen turning off and on. Safe to call any number of times. */
    fun start(context: Context) {
        val app = context.applicationContext
        if (this.app === app) return
        this.app?.let { old -> runCatching { old.unregisterReceiver(receiver) } }
        this.app = app
        _locked.value = isLocked(app)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
    }

    /** The phone that's waiting for the lock screen, and since when (uptime). */
    private var waitingIn: Context? = null
    private var waitingSince = 0L

    /** When the player was last asked to open (uptime), so the screen turning on doesn't open it twice. */
    @Volatile
    private var openedAt = -1L

    /**
     * After the screen turns off, checks every 50 ms whether the lock screen has engaged (Samsung
     * phones take a moment longer than others) and opens the player as soon as it has: still under
     * the dark screen, so it's the first thing visible when the screen turns on.
     */
    private val waitForLock = object : Runnable {
        override fun run() {
            val context = waitingIn ?: return
            _locked.value = isLocked(context)
            if (_showing.value) return
            if (_locked.value) {
                waitingIn = null
                open(context)
            } else if (SystemClock.uptimeMillis() - waitingSince < LOCK_WAIT_MS) {
                main.postDelayed(this, LOCK_POLL_MS)
            } else {
                waitingIn = null
            }
        }
    }

    internal fun screenOff(context: Context) {
        main.removeCallbacks(waitForLock)
        waitingIn = null
        if (!musicPlaying(context)) {
            // Paused or stopped: the next time the screen turns on, the normal lock screen shows.
            close()
            return
        }
        if (!enabled(context) || inCall(context)) return
        waitingIn = context.applicationContext
        waitingSince = SystemClock.uptimeMillis()
        waitForLock.run()
    }

    internal fun screenOn(context: Context) {
        main.removeCallbacks(waitForLock)
        waitingIn = null
        _locked.value = isLocked(context)
        // Music that started while the screen was off: the player opens now instead. (It's already
        // there when it opened as the screen went off.)
        val justOpened = openedAt >= 0 && SystemClock.uptimeMillis() - openedAt < 1_500
        if (_locked.value && !_showing.value && !justOpened && enabled(context) && !inCall(context) && musicPlaying(context)) open(context)
    }

    internal fun unlocked() {
        _locked.value = false
        close()
    }

    /** Opens the player over the lock screen, with no animation. */
    fun open(context: Context) {
        openedAt = SystemClock.uptimeMillis()
        val intent = Intent(context, LockPlayerActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { context.startActivity(intent) }
            .onFailure { CrashGuard.recordError("The lock screen player couldn't open", it) }
    }

    fun close() {
        openedAt = -1L
        current?.get()?.finish()
    }

    internal fun shown(activity: Activity) {
        current = WeakReference(activity)
        _showing.value = true
    }

    internal fun gone(activity: Activity) {
        if (current?.get() === activity || current?.get() == null) {
            current = null
            _showing.value = false
        }
    }

    private fun enabled(context: Context) = context.veneer.store.current.island.lockPlayer

    /** How long after the screen turns off the player waits for the lock screen to engage. */
    private const val LOCK_WAIT_MS = 4_000L
    private const val LOCK_POLL_MS = 50L

    fun isLocked(context: Context) = context.applicationContext.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** On a call (or one ringing), the lock screen belongs to the call. */
    private fun inCall(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
    }

    /** Whether music (not a video) is playing right now. Needs notification access, like the island's music. */
    fun musicPlaying(context: Context): Boolean {
        playingForTest?.let { return it }
        val sessions = runCatching {
            context.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(NotificationDotsService.component(context))
        }.getOrNull() ?: return false
        return sessions.any { c -> c.playbackState?.state == PlaybackState.STATE_PLAYING && isMusic(context, c) }
    }

    private fun isMusic(context: Context, c: MediaController): Boolean {
        val meta = c.metadata
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        return MediaKinds.decide(context, c.packageName.orEmpty(), meta?.getString(MediaMetadata.METADATA_KEY_ALBUM), meta?.getString(MediaMetadata.METADATA_KEY_ARTIST), duration).kind == MediaKind.Music
    }

    /** Where the sound comes out: a Bluetooth device's name, headphones, or this phone. */
    fun outputName(context: Context, remote: Boolean): String {
        if (remote) return "Another device"
        val devices = runCatching { context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        val bluetooth = devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
        if (bluetooth != null) return bluetooth.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        if (devices.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }) return "Headphones"
        return "This phone"
    }
}

/** The song the lock screen player shows, and its controls. A test can supply its own. */
interface LockMusic {
    val title: String
    val artist: String
    val album: String
    val art: ImageBitmap?
    val playing: Boolean

    /** Stopped for good (not just paused): the player gives way to the normal lock screen. */
    val stopped: Boolean
    val durationMs: Long
    val canSeek: Boolean

    /** Playing on another device (casting), rather than this phone or its headphones. */
    val remote: Boolean

    /** The music app's own Like and Shuffle buttons, when it has them; null hides the button. */
    val like: LockMusicAction?
    val shuffle: LockMusicAction?
    fun position(): Long
    fun playPause()
    fun previous()
    fun next()
    fun seekTo(ms: Long)
    fun run(action: LockMusicAction)
}

/** One of the music app's own buttons, such as Spotify's heart: its name, its icon, and whether it's on. */
class LockMusicAction(val id: String, val label: String, val icon: ImageBitmap?, val on: Boolean)

/** [LockMusic] for a song playing in another app, through its media session. */
internal class ControllerMusic(private val context: Context, private val np: NowPlaying) : LockMusic {
    private val c = np.controller
    private val state = c.playbackState

    override val title get() = np.title
    override val artist get() = np.artist
    override val album get() = np.album
    override val art get() = np.art
    override val playing get() = np.playing
    override val stopped = state?.state.let { it == PlaybackState.STATE_STOPPED || it == PlaybackState.STATE_NONE || it == PlaybackState.STATE_ERROR }
    override val durationMs get() = np.durationMs
    override val canSeek = (state?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO != 0L
    override val remote = c.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    override val like: LockMusicAction? = custom(LIKE_WORDS) ?: heart()
    override val shuffle: LockMusicAction? = custom(SHUFFLE_WORDS)

    override fun position(): Long {
        val s = c.playbackState ?: return 0L
        var pos = s.position
        if (s.state == PlaybackState.STATE_PLAYING) pos += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        return pos.coerceIn(0L, if (np.durationMs > 0) np.durationMs else Long.MAX_VALUE)
    }

    override fun playPause() = if (np.playing) c.transportControls.pause() else c.transportControls.play()
    override fun previous() = c.transportControls.skipToPrevious()
    override fun next() = c.transportControls.skipToNext()
    override fun seekTo(ms: Long) = c.transportControls.seekTo(ms)

    override fun run(action: LockMusicAction) {
        if (action.id == HEART) {
            c.transportControls.setRating(Rating.newHeartRating(!action.on))
            return
        }
        val custom = c.playbackState?.customActions?.firstOrNull { it.action == action.id } ?: return
        c.transportControls.sendCustomAction(custom.action, custom.extras)
    }

    /** One of the app's own buttons whose name or action mentions one of [words], with the app's icon for it. */
    private fun custom(words: List<String>): LockMusicAction? {
        val a = state?.customActions.orEmpty().firstOrNull { a ->
            words.any { w -> a.action.contains(w, ignoreCase = true) || a.name.toString().contains(w, ignoreCase = true) }
        } ?: return null
        val icon = runCatching {
            context.packageManager.getResourcesForApplication(np.packageName).getDrawable(a.icon, null).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
        val label = a.name.toString()
        val on = ON_WORDS.any { label.contains(it, ignoreCase = true) || a.action.contains(it, ignoreCase = true) }
        return LockMusicAction(a.action, label, icon, on)
    }

    /** Apps that take a heart rating instead of offering their own button. */
    private fun heart(): LockMusicAction? {
        if (c.ratingType != Rating.RATING_HEART) return null
        val on = c.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)?.hasHeart() == true
        return LockMusicAction(HEART, if (on) "Unlike" else "Like", null, on)
    }

    private companion object {
        const val HEART = "veneer.heart"
        val LIKE_WORDS = listOf("like", "heart", "favorite", "favourite", "love", "thumbs_up", "thumbsup", "save", "library", "collection")
        val SHUFFLE_WORDS = listOf("shuffle")

        /** Names that say the button's thing is on now, like "Remove from Liked Songs" or "Turn off shuffle". */
        val ON_WORDS = listOf("remove", "unlike", "liked", "saved", "turn off", "disable")
    }
}
