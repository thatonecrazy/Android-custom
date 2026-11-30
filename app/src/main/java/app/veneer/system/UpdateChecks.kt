package app.veneer.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.veneer.CustomizeActivity
import app.veneer.R
import app.veneer.VeneerApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Looks for a new version once a day, even when Veneer isn't opened: Android runs it when the
 * phone is online, and keeps it scheduled across restarts.
 */
class UpdateCheckJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext as? VeneerApp ?: return false
        if (!app.updater.autoCheck) return false
        work = app.scope.launch {
            try {
                app.updater.check(automatic = true)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        const val ID = 4301
        private const val FLEX_MS = 3 * 60 * 60_000L

        /** Keeps the daily check scheduled while automatic checks are on, and removes it when they're off. */
        fun schedule(context: Context, on: Boolean) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                if (!on) {
                    jobs.cancel(ID)
                    return
                }
                if (jobs.getPendingJob(ID) != null) return
                jobs.schedule(
                    JobInfo.Builder(ID, ComponentName(context, UpdateCheckJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPeriodic(Updater.DAY_MS, FLEX_MS)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}

/** The notifications about updates: a new version is ready, and "tap to finish updating". */
object UpdateNotifications {
    const val CHANNEL = "updates"
    const val AVAILABLE_ID = 4310
    const val CONFIRM_ID = 4311
    private const val PREFS = "updates"
    private const val KEY_NOTIFIED = "notifiedVersion"

    /** Opens Customize at the Updates page; with [start], the download starts right away. */
    fun openUpdates(context: Context, start: Boolean = false): Intent =
        Intent(context, CustomizeActivity::class.java)
            .putExtra(CustomizeActivity.EXTRA_SECTION, "updates")
            .putExtra(CustomizeActivity.EXTRA_START_UPDATE, start)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun manager(context: Context): NotificationManager? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a new version of Veneer is ready to install"
            },
        )
        return manager
    }

    /** Tells you about a new version, once per version. False when it wasn't posted. */
    fun available(context: Context, release: Release): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_NOTIFIED, null) == release.version) return false
        val manager = manager(context) ?: return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val open = PendingIntent.getActivity(context, AVAILABLE_ID, openUpdates(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val install = PendingIntent.getActivity(context, AVAILABLE_ID + 1, openUpdates(context, start = true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = release.headline.ifBlank { "Tap to see what's new and install it." }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Veneer ${release.version} is ready")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(0, "Download and install", install)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        val posted = runCatching { manager.notify(AVAILABLE_ID, notification) }.isSuccess
        if (posted) prefs.edit { putString(KEY_NOTIFIED, release.version) }
        return posted
    }

    /** Android is waiting for you to confirm the install, but its window couldn't show over what's on screen. */
    fun confirm(context: Context, release: Release, confirm: Intent) {
        val manager = manager(context) ?: return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val tap = PendingIntent.getActivity(
            context, CONFIRM_ID, Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Tap to finish updating Veneer")
            .setContentText("Android needs your OK to install Veneer ${release.version}.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { manager.notify(CONFIRM_ID, notification) }
    }

    /** Whether Android lets Veneer post notifications at all. */
    fun appAllowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Whether the "new version" notification can show: notifications allowed, and the Updates kind not turned off. */
    fun allowed(context: Context): Boolean {
        if (!appAllowed(context)) return false
        val channel = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun clearConfirm(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(CONFIRM_ID) }
    }

    /** Nothing new any more (installed, or up to date): the "ready" notification goes. */
    fun clear(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(AVAILABLE_ID) }
    }
}
