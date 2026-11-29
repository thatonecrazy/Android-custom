package app.veneer

import android.app.Application
import android.content.Context
import app.veneer.apps.AppsRepository
import app.veneer.data.StateStore
import app.veneer.fonts.FontManager
import app.veneer.icons.IconPackManager
import app.veneer.icons.IconProvider
import app.veneer.system.IslandRunner
import app.veneer.system.IslandStatus
import app.veneer.system.NotificationDotsService
import app.veneer.system.WallpaperShuffler
import app.veneer.system.LyricsRepository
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

    /** Checks GitHub for newer versions of Veneer and installs them. */
    val updater: Updater by lazy { Updater(this) }

    /** Lyrics for the island's music card, kept on the phone once found. */
    val lyrics: LyricsRepository by lazy { LyricsRepository(File(filesDir, "lyrics")) }

    override fun onCreate() {
        super.onCreate()
        store = StateStore(File(filesDir, "launcher.json"), scope)
        apps = AppsRepository(this, scope)
        icons = IconProvider(this, IconPackManager(this))
        fonts = FontManager(this)
        shuffler = WallpaperShuffler(this, store, scope).also { it.start() }
        weather = WeatherRepository(this, store)
        scope.launch {
            apps.packageChanges.collect { icons.onPackageChanged(it) }
        }
        // The island comes back whenever the app's process starts: after a reboot, an update, or being closed.
        IslandStatus.load(this)
        IslandRunner.start(this)
        scope.launch {
            // Android usually connects notification access by itself within a moment; if not, ask it to.
            delay(4_000)
            NotificationDotsService.rebindIfNeeded(this@VeneerApp)
        }
    }
}

val Context.veneer: VeneerApp get() = applicationContext as VeneerApp
