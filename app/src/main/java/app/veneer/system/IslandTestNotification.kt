package app.veneer.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.veneer.CustomizeActivity
import app.veneer.R

/**
 * A real notification from Veneer, so the whole way a notification takes to the island can be
 * tried: Android → notification access → the island. It clears itself after 15 seconds.
 */
object IslandTestNotification {
    private const val CHANNEL = "island_test"
    private const val ID = 4207

    /** Posts the test notification. False when Android doesn't let Veneer post notifications. */
    fun send(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Island test", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "The test notification sent from Customize → Island"
                },
            )
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val open = PendingIntent.getActivity(
            context, ID,
            Intent(context, CustomizeActivity::class.java)
                .putExtra(CustomizeActivity.EXTRA_SECTION, "island")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Veneer")
            .setContentText("Test notification: if the island shows this, it works")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setTimeoutAfter(15_000)
            .build()
        return runCatching { manager.notify(NotificationDotsService.TEST_TAG, ID, notification) }.isSuccess
    }
}
