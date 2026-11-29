package app.veneer.system

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import app.veneer.veneer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Notification access powers the dots on app icons, the music widget (Android only shares media
 * sessions with apps that have notification access) and the island. Nothing is stored or sent
 * anywhere, apart from the app name and time of the last notification for the island's Status panel.
 */
class NotificationDotsService : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        connected.value = true
        recount()
        IslandRunner.start(veneer)
        // Calls and timers that were already going when Veneer connected.
        runCatching { activeNotifications?.forEach { track(it) } }
    }

    override fun onListenerDisconnected() {
        instance = null
        connected.value = false
        _counts.value = emptyMap()
        IslandOngoing.clear()
        // Android normally connects again by itself, but not always after an update; ask it to.
        rebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        recount()
        if (sbn == null) return
        if (sbn.packageName != packageName || sbn.tag == TEST_TAG) {
            runCatching { IslandStatus.notificationReceived(this, label(sbn.packageName)) }
        }
        runCatching { track(sbn) }
        // A notification that couldn't be shown is saved under Last crash, so the reason can be found.
        runCatching { announce(sbn) }.onFailure { CrashGuard.recordError("A notification from ${sbn.packageName} couldn't be shown on the island", it) }
    }

    private val lastAnnounced = HashMap<String, Long>()

    private fun label(pkg: String): String =
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    private fun icon(pkg: String) = runCatching { packageManager.getApplicationIcon(pkg).toBitmap(96, 96) }.getOrNull()

    /** Keeps calls, timers and ringing alarms on the island for as long as their notification is there. */
    private fun track(sbn: StatusBarNotification) {
        val island = veneer.store.current.island
        val n = sbn.notification
        val app = label(sbn.packageName)
        val item = when {
            n.category == Notification.CATEGORY_CALL -> if (island.calls) IslandNotifications.call(sbn.key, app, n, icon(sbn.packageName)) else null
            else -> if (island.alarms) IslandNotifications.timer(sbn.key, app, n) ?: IslandNotifications.alarm(sbn.key, app, n) else null
        }
        if (item != null) IslandOngoing.put(item) else IslandOngoing.remove(sbn.key)
    }

    /** Shows a new notification in the island, if the island is on and the notification is worth a pop-up. */
    private fun announce(sbn: StatusBarNotification) {
        val island = veneer.store.current.island
        if (!island.enabled || !island.notifications) return
        val n = sbn.notification
        val test = sbn.packageName == packageName && sbn.tag == TEST_TAG
        if (sbn.packageName == packageName && !test) return
        if (sbn.packageName in island.blockedApps) return
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // Calls and alarms have their own place on the island.
        if (n.category in setOf(
                Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_TRANSPORT,
                Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM,
            )
        ) return
        // Quiet notifications, and ones blocked by Do Not Disturb, stay quiet here too.
        val ranking = Ranking()
        if (!test && currentRanking?.getRanking(sbn.key, ranking) == true) {
            if (ranking.importance < NotificationManager.IMPORTANCE_DEFAULT || !ranking.matchesInterruptionFilter()) return
        }
        // Android posts a notification again every time it updates; only new ones pop up.
        val now = System.currentTimeMillis()
        if (now - sbn.postTime > 5_000) return
        val last = lastAnnounced[sbn.key]
        if (last != null && (now - last < 15_000 || n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)) return
        lastAnnounced[sbn.key] = now
        if (lastAnnounced.size > 200) lastAnnounced.entries.removeAll { now - it.value > 60_000 }

        val (title, text) = IslandNotifications.titleAndText(n)
        if (title.isBlank() && text.isBlank()) return
        val app = label(sbn.packageName)
        // On the lock screen, say only that something arrived.
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val shownText = when {
            locked -> ""
            island.hideMessageText -> "New message"
            else -> text
        }
        IslandEvents.post(
            IslandEvent.Notification(
                app, if (locked) "New notification" else title, shownText, icon(sbn.packageName), n.contentIntent,
                key = sbn.key, autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
            ),
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        recount()
        sbn?.let { IslandOngoing.remove(it.key) }
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = recount()

    private fun recount() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val users = getSystemService(UserManager::class.java)
        val ranking = Ranking()
        val counts = HashMap<String, Int>()
        for (sbn in active) {
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (sbn.isOngoing) continue
            val rankings = currentRanking
            if (rankings != null && rankings.getRanking(sbn.key, ranking) && !ranking.canShowBadge()) continue
            val serial = users.getSerialNumberForUser(sbn.user)
            val key = "${sbn.packageName}#$serial"
            counts[key] = (counts[key] ?: 0) + 1
        }
        _counts.value = counts
    }

    companion object {
        /** Tag of the test notification sent from Customize → Island; it's the one notification of Veneer's own the island shows. */
        const val TEST_TAG = "island-test"

        @Volatile
        private var instance: NotificationDotsService? = null

        private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())

        /** Notification counts keyed by "package#userSerial". */
        val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

        /** True once Android has actually connected Veneer to the notifications (onListenerConnected). */
        val connected = MutableStateFlow(false)

        fun component(context: Context) = ComponentName(context, NotificationDotsService::class.java)

        /**
         * Whether notification access is on for Veneer, read fresh from Android's setting each time.
         * (androidx's NotificationManagerCompat keeps its last answer when the setting is empty.)
         */
        fun isAllowed(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return enabled.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
        }

        /** Asks Android to connect Veneer to the notifications again. False when it can't be asked. */
        fun rebind(context: Context): Boolean = runCatching { requestRebind(component(context)) }.isSuccess

        /** When access is on but Android hasn't connected Veneer, ask it to. */
        fun rebindIfNeeded(context: Context) {
            if (!connected.value && isAllowed(context)) rebind(context)
        }

        /**
         * Gets Android to connect Veneer to the notifications when access is on but it never did,
         * which can happen after an update or a crash. Asking ([rebind]) only works after Veneer let
         * go itself, so this also switches the listener off and on, which makes Android connect it
         * again. Access stays on throughout.
         */
        fun reconnect(context: Context) {
            rebind(context)
            val pm = context.packageManager
            val me = component(context)
            runCatching {
                pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
            }
            rebind(context)
        }

        fun reconnectIfNeeded(context: Context) {
            if (!connected.value && isAllowed(context)) reconnect(context)
        }

        /** Clears a notification after the island opened it, the way tapping it in the shade would. */
        fun cancel(key: String) {
            runCatching { instance?.cancelNotification(key) }
        }

        /** Opens the system page where the user can give Veneer notification access. */
        fun requestAccess(context: Context) {
            val detail = if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            } else null
            if (detail == null || !SystemActions.open(context, detail, quiet = true)) {
                SystemActions.open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
    }
}
