package app.veneer.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.veneer.veneer

/**
 * Wakes Veneer after the phone restarts or Veneer updates, so the island is back on screen without
 * opening the app. Starting the app's process is enough: it puts the island up as it starts.
 */
class IslandStartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.veneer
        IslandRunner.start(app)
        IslandRunner.recheck()
        NotificationDotsService.rebindIfNeeded(app)
    }
}
