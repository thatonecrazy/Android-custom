package app.veneer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import app.veneer.system.CrashGuard
import app.veneer.system.UpdateProblem
import app.veneer.system.Updater
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What Veneer shows instead of the home screen after it crashed or froze twice right after
 * starting. It's built from plain Android views and none of the launcher, so it shows even if
 * something in the launcher is what keeps failing.
 */
internal object SafeModeScreen {
    const val TITLE = "Veneer is in Safe Mode"
    const val OPEN_HOME_SETTINGS = "Open default home app settings"
    const val SHOW_DETAILS = "Show crash details"
    const val HIDE_DETAILS = "Hide crash details"
    const val TRY_NORMAL = "Try normal mode again"
    const val COPY = "Copy"
    const val CHECK_UPDATES = "Check for updates"

    fun create(activity: Activity, onTryNormal: () -> Unit): View {
        val density = activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        fun text(value: String, sizeSp: Float, bold: Boolean = false, alpha: Float = 1f) = TextView(activity).apply {
            this.text = value
            setTextColor(0xFFFFFFFF.toInt())
            this.alpha = alpha
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(24))
        }
        fun gap(dp: Int) = column.addView(View(activity), LinearLayout.LayoutParams(1, px(dp)))
        fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setOnClickListener { onClick() }
        }

        column.addView(text(TITLE, 26f, bold = true))
        gap(12)
        column.addView(
            text(
                "Veneer stopped working twice right after starting, so it opened in Safe Mode to keep your phone usable. " +
                    "The island is off. Your home screen layout and settings are kept.",
                16f, alpha = 0.9f,
            ),
        )
        gap(16)
        val summary = CrashGuard.summary(activity)
        column.addView(text("What happened", 14f, bold = true, alpha = 0.9f))
        gap(4)
        column.addView(text(summary ?: "Veneer couldn't save the details this time.", 15f, alpha = 0.8f))
        gap(24)

        column.addView(button(OPEN_HOME_SETTINGS) { openHomeSettings(activity) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(8)
        val details = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val full = CrashGuard.lastCrash(activity) ?: "No crash details were saved."
        details.addView(
            TextView(activity).apply {
                this.text = full
                setTextColor(0xFFE8E6F0.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setBackgroundColor(0xFF24222E.toInt())
                setPadding(px(12), px(12), px(12), px(12))
            },
        )
        details.addView(
            button(COPY) {
                activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Veneer crash", full))
                Toast.makeText(activity, "Crash details copied", Toast.LENGTH_SHORT).show()
            },
        )
        lateinit var toggle: Button
        toggle = button(SHOW_DETAILS) {
            val showing = details.isVisible
            details.isVisible = !showing
            toggle.text = if (showing) SHOW_DETAILS else HIDE_DETAILS
        }
        column.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(details)
        gap(8)
        column.addView(button(TRY_NORMAL, onTryNormal), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(24)
        addUpdates(activity, column, ::text, ::button, ::gap)
        gap(16)
        column.addView(
            text("If it stops working again right away, Veneer comes back here, so you're never locked out.", 13f, alpha = 0.6f).apply {
                gravity = Gravity.START
            },
        )

        return ScrollView(activity).apply {
            setBackgroundColor(0xFF16151D.toInt())
            isFillViewport = true
            addView(column)
            // Clear of the status and navigation bars.
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
    }

    /**
     * "Update Veneer": a newer version may be what fixes the crash, so Safe Mode can install it
     * too, with the same steps and messages as Customize → Updates.
     */
    private fun addUpdates(
        activity: Activity,
        column: LinearLayout,
        text: (String, Float, Boolean, Float) -> TextView,
        button: (String, () -> Unit) -> Button,
        gap: (Int) -> Unit,
    ) {
        val updater = activity.veneer.updater
        column.addView(text("Update Veneer", 14f, true, 0.9f))
        gap(4)
        val status = text("A newer version may fix what keeps going wrong.", 15f, false, 0.8f)
        column.addView(status)
        gap(8)
        var action: () -> Unit = { updater.checkNow() }
        val updateButton = button(CHECK_UPDATES) { action() }
        column.addView(updateButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fun show(line: String, label: String?, onTap: () -> Unit = {}) {
            status.text = line
            updateButton.isVisible = label != null
            updateButton.isEnabled = true
            if (label != null) updateButton.text = label
            action = onTap
        }
        fun render(s: Updater.State) = when (s) {
            Updater.State.Idle -> show("A newer version may fix what keeps going wrong.", CHECK_UPDATES) { updater.checkNow() }
            Updater.State.Checking -> {
                show("Checking GitHub for a newer version…", CHECK_UPDATES)
                updateButton.isEnabled = false
            }
            is Updater.State.UpToDate -> show("You have the newest version (Veneer ${updater.currentVersion}).", "Check again") { updater.checkNow() }
            is Updater.State.Available -> show(
                "Veneer ${s.release.version} is ready. ${s.release.headline}".trim() + (s.note?.let { "\n$it" } ?: ""),
                "Download and install",
            ) { updater.startUpdate() }
            is Updater.State.Downloading -> show("Downloading Veneer ${s.release.version}… ${(s.progress * 100).toInt()}%", "Cancel") { updater.cancelDownload() }
            is Updater.State.NeedsPermission -> show(
                "One more step: Android needs your OK. Turn on \"Allow from this source\" for Veneer, then come back.",
                "Open setting",
            ) { updater.allowInstalls(activity) }
            is Updater.State.Installing -> if (s.confirm != null) {
                show("Confirm the install in Android's window.", "Show Android's window") {
                    runCatching { activity.startActivity(Intent(s.confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            } else {
                show("Installing Veneer ${s.release.version}… Veneer opens again when it's done.", null)
            }
            is Updater.State.Failed -> {
                val fix = s.problem.fix
                show("${s.problem.title}. ${s.problem.detail}" + (s.problem.said?.let { "\nAndroid said: $it" } ?: ""), fix.label.takeIf { fix != UpdateProblem.Fix.None }) {
                    when (fix) {
                        UpdateProblem.Fix.CheckAgain -> updater.checkNow()
                        UpdateProblem.Fix.Retry, UpdateProblem.Fix.InstallAgain -> updater.startUpdate()
                        UpdateProblem.Fix.AllowInstalls -> updater.allowInstalls(activity)
                        UpdateProblem.Fix.None -> Unit
                    }
                }
            }
        }
        var watching: Job? = null
        column.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                watching = activity.veneer.scope.launch { updater.state.collect { render(it) } }
            }

            override fun onViewDetachedFromWindow(v: View) {
                watching?.cancel()
            }
        })
        // Back from Android's "Install unknown apps" switch: carry on with the install.
        column.viewTreeObserver.addOnWindowFocusChangeListener { focused -> if (focused) updater.continueIfAllowed() }
    }

    /** Android's page for picking the home app, or the closest page this phone has. */
    fun openHomeSettings(activity: Activity) {
        for (action in listOf(Settings.ACTION_HOME_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)) {
            val opened = runCatching { activity.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (opened) return
        }
    }
}
