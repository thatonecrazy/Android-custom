package app.veneer

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.veneer.system.CrashGuard
import app.veneer.system.UpdateNotifications
import app.veneer.ui.customize.CustomizeRoot

/** Every customization screen. Also the app's entry in the app list. */
class CustomizeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // Safe Mode shows here too, so opening Veneer from its icon never lands on a crash either.
        if (CrashGuard.safeMode) {
            setContentView(
                SafeModeScreen.create(this) {
                    CrashGuard.leaveSafeMode(this)
                    veneer.startExtras()
                    recreate()
                },
            )
            return
        }
        val section = intent.getStringExtra(EXTRA_SECTION)
        setContent { CustomizeRoot(section, onFinish = ::finish) }
        startUpdateIfAsked(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val section = intent.getStringExtra(EXTRA_SECTION)
        if (section != null && !CrashGuard.safeMode) setContent { CustomizeRoot(section, onFinish = ::finish) }
        startUpdateIfAsked(intent)
    }

    /** "Download and install" in the notification about a new version. */
    private fun startUpdateIfAsked(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_START_UPDATE, false)) return
        intent.removeExtra(EXTRA_START_UPDATE)
        UpdateNotifications.clear(this)
        veneer.updater.startUpdate()
    }

    companion object {
        const val EXTRA_SECTION = "section"
        const val EXTRA_START_UPDATE = "startUpdate"
    }
}
