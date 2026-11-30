package app.veneer

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.media.MediaRouter2
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.veneer.data.LockBackground
import app.veneer.ui.lock.LockBackdrop
import app.veneer.ui.lock.LockBackdrops
import app.veneer.system.ControllerMusic
import app.veneer.system.LockMusic
import app.veneer.system.LockPlayer
import app.veneer.system.LyricsResult
import app.veneer.ui.island.LyricsState
import app.veneer.ui.launcher.rememberNowPlaying
import app.veneer.ui.lock.LockPlayerScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * The full-size music player on the lock screen (see [LockPlayer] for when it opens). It shows
 * over the lock screen without unlocking it, and closes as soon as the phone is unlocked.
 */
class LockPlayerActivity : ComponentActivity() {

    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // It appears and goes with no animation: it's put in place while the screen is off.
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        // Over the lock screen, without unlocking it and without turning the screen on by itself.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        LockPlayer.shown(this)
        ContextCompat.registerReceiver(this, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        // The background is set before the first frame, so it never shows unblurred for a moment.
        veneer.store.current.island.let { showBehind(picture = it.lockBackground == LockBackground.Picture && it.lockPicture != null, blur = it.lockBlur) }
        setContent {
            val island = veneer.store.state.collectAsStateWithLifecycle().value.island
            val usePicture = island.lockBackground == LockBackground.Picture && island.lockPicture != null
            val picture by produceState<ImageBitmap?>(null, usePicture, island.lockPicture, island.lockBlur) {
                val name = island.lockPicture
                value = if (usePicture && name != null) withContext(Dispatchers.IO) { LockBackdrops.load(this@LockPlayerActivity, name, island.lockBlur) } else null
            }
            LaunchedEffect(usePicture, island.lockBlur) { showBehind(picture = usePicture, blur = island.lockBlur) }
            val backdrop = LockBackdrop(island.lockTransparency / 100f, picture)
            val forTest = LockPlayer.musicForTest
            val nowPlaying by rememberNowPlaying(forTest == null)
            val np = nowPlaying
            val music: LockMusic? = forTest ?: remember(np) { np?.let { ControllerMusic(this, it) } }
            var lyricsOpen by remember { mutableStateOf(false) }
            var lyrics by remember { mutableStateOf<LyricsState>(LyricsState.Loading) }
            // When the music stops for good, the normal lock screen shows.
            LaunchedEffect(music == null || music.stopped) {
                if (music == null || music.stopped) {
                    delay(1500)
                    finish()
                }
            }
            val song = music?.let { listOf(it.title, it.artist, it.album, it.durationMs) }
            LaunchedEffect(lyricsOpen, song) {
                val m = music
                if (!lyricsOpen || m == null) return@LaunchedEffect
                lyrics = LyricsState.Loading
                val found = LockPlayer.lyricsForTest?.invoke(m) ?: veneer.lyrics.lookup(m.title, m.artist, m.album, m.durationMs)
                lyrics = when (val r = found) {
                    is LyricsResult.Found -> LyricsState.Found(r.lyrics)
                    LyricsResult.NotFound -> LyricsState.NotFound
                    LyricsResult.Offline -> LyricsState.Offline
                }
            }
            if (music != null) {
                LockPlayerScreen(
                    music = music,
                    outputName = remember(music.remote) { LockPlayer.outputName(this, music.remote) },
                    lyrics = if (lyricsOpen) lyrics else null,
                    onToggleLyrics = { lyricsOpen = !lyricsOpen },
                    onOutput = { openOutputSwitcher(np?.packageName) },
                    onUnlock = ::unlock,
                    backdrop = backdrop,
                )
            }
        }
    }

    /**
     * What's behind the player's see-through background: the wallpaper (blurred by Android on
     * Android 12 and newer), or nothing when a picture picked in Veneer fills the screen. The
     * window itself stays solid to Android, so the lock screen it covers never shows through.
     */
    private fun showBehind(picture: Boolean, blur: Boolean) {
        if (picture) window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) else window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = if (!picture && blur) (BLUR_DP * resources.displayMetrics.density).toInt() else 0
            runCatching { window.setBackgroundBlurRadius(radius) }
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < 34) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onResume() {
        super.onResume()
        // Unlocked some other way, or opened while the phone wasn't locked: out of the way.
        if (!LockPlayer.isLocked(this)) finish()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(unlocked) }
        LockPlayer.gone(this)
        super.onDestroy()
    }

    /** Asks Android to unlock: the PIN, pattern or fingerprint as usual. Unlocked, the player closes. */
    private fun unlock() {
        val keyguard = applicationContext.getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            finish()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finish()
            },
        )
    }

    /** Android's own picker for where the sound plays (phone, headphones, speakers). */
    private fun openOutputSwitcher(packageName: String?) {
        if (Build.VERSION.SDK_INT >= 34 && runCatching { MediaRouter2.getInstance(this).showSystemOutputSwitcher() }.getOrDefault(false)) return
        val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
            .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", packageName ?: "")
        if (runCatching { startActivity(panel) }.isFailure) {
            Toast.makeText(this, "Pick where the sound plays from the quick panel's media output button", Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /** How strongly the wallpaper behind is blurred. */
        const val BLUR_DP = 28
    }
}
