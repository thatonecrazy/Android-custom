package app.veneer.system

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the island has been up to, for the Status panel in Customize → Island, so a problem can be
 * found on the phone itself. Kept across restarts.
 */
@SuppressLint("StaticFieldLeak") // holds only the application context, which lives as long as the app
object IslandStatus {
    data class Stamp(val what: String, val at: Long)

    private const val PREFS = "island_status"
    private val _lastNotification = MutableStateFlow<Stamp?>(null)
    private val _lastShown = MutableStateFlow<Stamp?>(null)

    /** The last notification Android handed to Veneer: which app, and when. */
    val lastNotification: StateFlow<Stamp?> = _lastNotification.asStateFlow()

    /** The last time the island opened for something: what, and when. */
    val lastShown: StateFlow<Stamp?> = _lastShown.asStateFlow()

    @Volatile
    private var loadedFor: Context? = null

    fun load(context: Context) {
        val app = context.applicationContext
        if (loadedFor === app) return
        loadedFor = app
        _lastNotification.value = null
        _lastShown.value = null
        runCatching {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _lastNotification.value = p.getString("notificationFrom", null)?.let { Stamp(it, p.getLong("notificationAt", 0)) }
            _lastShown.value = p.getString("shownFor", null)?.let { Stamp(it, p.getLong("shownAt", 0)) }
        }
    }

    fun notificationReceived(context: Context, app: String, at: Long = System.currentTimeMillis()) {
        load(context)
        _lastNotification.value = Stamp(app, at)
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString("notificationFrom", app)
                putLong("notificationAt", at)
            }
        }
    }

    fun shown(context: Context, what: String, at: Long = System.currentTimeMillis()) {
        load(context)
        _lastShown.value = Stamp(what, at)
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString("shownFor", what)
                putLong("shownAt", at)
            }
        }
    }
}
