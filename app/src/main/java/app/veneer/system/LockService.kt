package app.veneer.system

import android.accessibilityservice.AccessibilityService
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.net.toUri

/**
 * Does the two things Android reserves for accessibility services: locking the phone from a home
 * screen gesture, and letting the island draw above the status bar and the lock screen. Without it
 * the island still shows over every app through "Appear on top". It reads nothing on screen and
 * ignores every event.
 */
class LockService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        IslandRunner.attachAccessibility(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        IslandRunner.refresh()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        if (instance === this) instance = null
        IslandRunner.detachAccessibility(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        private var instance: LockService? = null

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 28

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, LockService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Whether the service is running right now (turned on and connected). */
        val running: Boolean get() = instance != null

        /** Runs one of Android's global actions (screenshot, power menu, ...). False when the service isn't running. */
        fun globalAction(action: Int): Boolean = instance?.performGlobalAction(action) == true

        /** Locks the screen. Returns false when the service isn't turned on yet. */
        fun lock(): Boolean {
            val service = instance ?: return false
            if (Build.VERSION.SDK_INT < 28) return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }

        /** Veneer's own page in Accessibility settings where the phone has one, else the Accessibility page. */
        fun openSettings(context: Context) {
            val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(context, LockService::class.java).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(details) }.isSuccess) return
            SystemActions.open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        /** Veneer's App info page, where Android 13+ hides "Allow restricted settings" behind the ⋮ menu. */
        fun openAppInfo(context: Context) =
            SystemActions.open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))

        /**
         * Android 13+ keeps accessibility (and notification access) off limits for apps installed
         * from a file until "Allow restricted settings" is tapped in their App info. True when that's
         * allowed or not needed, false while it still blocks Veneer, null when the phone doesn't say.
         */
        fun restrictedSettingsAllowed(context: Context): Boolean? {
            if (Build.VERSION.SDK_INT < 33) return true
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return null
            return runCatching {
                val mode = ops.unsafeCheckOpNoThrow("android:access_restricted_settings", Process.myUid(), context.packageName)
                mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
            }.getOrNull()
        }
    }
}
