package app.veneer

import android.app.Application
import android.content.Context
import android.os.Looper
import app.veneer.apps.AppsRepository
import app.veneer.data.StateStore
import app.veneer.fonts.FontManager
import app.veneer.icons.IconPackManager
import app.veneer.icons.IconProvider
import app.veneer.system.CrashGuard
import app.veneer.system.IslandRunner
import app.veneer.system.LockPlayer
import app.veneer.system.IslandStatus
import app.veneer.system.NotificationDotsService
import app.veneer.system.WallpaperShuffler
import app.veneer.system.LyricsRepository
import app.veneer.system.UpdateCheckJob
import app.veneer.system.Updater
import app.veneer.system.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class VeneerApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var store: StateStore
        private set
    lateinit var apps: AppsRepository
        private set
    lateinit var icons: IconProvider
        private set
    lateinit var fonts: FontManager
        private set
    lateinit var shuffler: WallpaperShuffler
        private set
    lateinit var weather: WeatherRepository
        private set

    private val realUpdater: Updater by lazy { Updater(this) }

    /** Tests put an updater with a made-up GitHub here. */
    @androidx.annotation.VisibleForTesting
    var updaterForTest: Updater? = null

    /** Checks GitHub for newer versions of Veneer and installs them. */
    val updater: Updater get() = updaterForTest ?: realUpdater

    /** Lyrics for the island's music card, kept on the phone once found. */
    val lyrics: LyricsRepository by lazy { LyricsRepository(File(filesDir, "lyrics")) }

    private var extrasStarted = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // First of all, even before Android starts the app's content providers: crashes are saved,
        // and crashing twice right after starting means Safe Mode next time.
        CrashGuard.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        store = StateStore(File(filesDir, "launcher.json"), scope)
        apps = AppsRepository(this, scope)
        icons = IconProvider(this, IconPackManager(this))
        fonts = FontManager(this)
        shuffler = WallpaperShuffler(this, store, scope)
        weather = WeatherRepository(this, store)
        scope.launch {
            apps.packageChanges.collect { icons.onPackageChanged(it) }
        }
        IslandStatus.load(this)
        // The daily look for a new version, in Safe Mode too: an update may be what fixes a crash.
        runCatching { UpdateCheckJob.schedule(this, updater.autoCheck) }
        if (!CrashGuard.safeMode) startExtras()
    }

    /** Everything Safe Mode leaves off: the island, wallpaper shuffle and reconnecting notification access. */
    fun startExtras() {
        if (extrasStarted) return
        extrasStarted = true
        shuffler.start()
        // The lock screen player waits for the screen to turn off while music plays.
        LockPlayer.start(this)
        // The island comes back whenever the app's process starts: after a reboot, an update, or being
        // closed. It goes up once the main thread has a moment, so the home screen draws first.
        Looper.getMainLooper().queue.addIdleHandler {
            IslandRunner.start(this)
            false
        }
        scope.launch {
            // Android usually connects notification access by itself within a moment; if not, ask it to,
            // and if that doesn't do it either, switch the listener off and on so Android connects it again.
            delay(4_000)
            NotificationDotsService.rebindIfNeeded(this@VeneerApp)
            delay(6_000)
            NotificationDotsService.reconnectIfNeeded(this@VeneerApp)
        }
    }
}

val Context.veneer: VeneerApp get() = applicationContext as VeneerApp
