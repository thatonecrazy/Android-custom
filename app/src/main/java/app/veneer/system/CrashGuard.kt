package app.veneer.system

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Keeps a crash from locking you out of your phone.
 *
 * Every crash, freeze and island error is written to a file, which Customize → Last crash shows
 * with a Copy button. If Veneer crashes or freezes twice, each time within a minute of starting,
 * the next start opens Safe Mode instead: no island, and a screen that says what happened.
 */
object CrashGuard {
    private const val PREFS = "crash_guard"
    private const val KEY_STARTS = "starts"
    private const val KEY_FAILURES = "failures"
    private const val KEY_CRASHES = "crashes"
    private const val KEY_SAFE = "safeMode"
    private const val KEY_EXITS_SEEN = "exitsSeen"
    private const val DIR = "crashes"
    private const val LAST = "last-crash.txt"
    private const val HISTORY = "crash-history.txt"
    private const val HISTORY_MAX = 256 * 1024
    private const val TRACE_MAX = 48 * 1024

    /** A crash or freeze this soon after starting counts toward Safe Mode. */
    const val EARLY_MS = 60_000L

    /** Two early crashes or freezes this close together mean Veneer is stuck crashing. */
    private const val LOOP_WINDOW_MS = 10 * 60_000L

    /** How long the main thread may stop answering before it counts as a freeze. */
    private const val FREEZE_MS = 5_000L

    /** True when this start is in Safe Mode: no island, and the Safe Mode screen instead of the home screen. */
    @Volatile
    var safeMode: Boolean = false
        private set

    @Volatile
    private var startedAt = 0L

    @Volatile
    private var startedUptime = 0L

    @Volatile
    private var dir: File? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var version = "Veneer"

    private var handlerInstalled = false

    /** The wall clock; tests replace it. */
    @Volatile
    internal var clock: () -> Long = { System.currentTimeMillis() }

    /** The first thing Veneer does when it starts. Never throws. */
    fun install(context: Context) {
        try {
            // Called from the app's attachBaseContext, before Android has an application context to hand out.
            val app = runCatching { context.applicationContext }.getOrNull() ?: context
            startedAt = clock()
            startedUptime = SystemClock.uptimeMillis()
            dir = File(app.filesDir, DIR)
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            version = runCatching {
                val info = app.packageManager.getPackageInfo(app.packageName, 0)
                @Suppress("DEPRECATION")
                "Veneer ${info.versionName} (${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()})"
            }.getOrDefault("Veneer")
            if (!handlerInstalled) {
                installHandler()
                handlerInstalled = true
            }
            // How earlier runs ended, from Android's own records: freezes and crashes the handler couldn't see.
            if (Build.VERSION.SDK_INT >= 30) runCatching { readExitReasons(app, p) }
            var safe = p.getBoolean(KEY_SAFE, false)
            val failures = longs(p, KEY_FAILURES)
            val loop = !safe && failures.count { startedAt - it in 0..LOOP_WINDOW_MS } >= 2
            if (loop) safe = true
            // Written right away: if this start crashes too, the next one still has to know.
            p.edit(commit = true) {
                if (loop) putBoolean(KEY_SAFE, true).putString(KEY_FAILURES, "")
                putString(KEY_STARTS, (longs(p, KEY_STARTS) + startedAt).takeLast(12).joinToString(","))
            }
            safeMode = safe
            if (!safe && !Build.FINGERPRINT.startsWith("robolectric")) startWatchdog()
        } catch (_: Throwable) {
            // Never stop Veneer from starting.
        }
    }

    /** Back to normal: the island and the home screen start again, and the crash count starts over. */
    fun leaveSafeMode(context: Context) {
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit(commit = true) { putBoolean(KEY_SAFE, false).putString(KEY_FAILURES, "") }
        safeMode = false
    }

    /** The details of the last crash, freeze or island error, or null if there hasn't been one. */
    fun lastCrash(context: Context): String? =
        runCatching { File(File(context.filesDir, DIR), LAST).takeIf { it.exists() }?.readText() }.getOrNull()

    /** The first two lines of [lastCrash]: what happened and when. */
    fun summary(context: Context): String? = lastCrash(context)?.lineSequence()?.take(2)?.joinToString("\n")

    fun clear(context: Context) {
        runCatching { File(context.filesDir, DIR).deleteRecursively() }
    }

    /** An error Veneer recovered from, such as the island stopping: saved so it shows under Last crash. */
    fun recordError(title: String, error: Throwable) {
        runCatching { write(title, clock(), stackTrace(error)) }
    }

    private fun installHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { onCrash(thread, error) }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                exitProcess(10)
            }
        }
    }

    /** A crash about to end the app: saved to the file, and counted when it came right after starting. */
    internal fun onCrash(thread: Thread, error: Throwable) {
        val now = clock()
        write("Veneer crashed", now, "Thread: ${thread.name}\n\n${stackTrace(error)}")
        val p = prefs ?: return
        val early = SystemClock.uptimeMillis() - startedUptime < EARLY_MS
        p.edit(commit = true) {
            putString(KEY_CRASHES, (longs(p, KEY_CRASHES) + now).takeLast(10).joinToString(","))
            if (early) putString(KEY_FAILURES, (longs(p, KEY_FAILURES) + now).takeLast(10).joinToString(","))
        }
    }

    @RequiresApi(30)
    private fun readExitReasons(context: Context, p: SharedPreferences) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val seen = p.getLong(KEY_EXITS_SEEN, 0L)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 10).filter { it.timestamp > seen }.sortedBy { it.timestamp }
        if (exits.isEmpty()) return
        val starts = longs(p, KEY_STARTS)
        val handled = longs(p, KEY_CRASHES)
        val failures = longs(p, KEY_FAILURES).toMutableList()
        for (exit in exits) {
            val title = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> "Veneer froze, and Android closed it"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Veneer crashed (in Android's own code)"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Veneer couldn't start"
                ApplicationExitInfo.REASON_CRASH -> "Veneer crashed"
                else -> null
            } ?: continue
            // A crash the handler already saved and counted as it happened.
            if (exit.reason == ApplicationExitInfo.REASON_CRASH && handled.any { kotlin.math.abs(it - exit.timestamp) < 15_000 }) continue
            val start = starts.filter { it <= exit.timestamp }.maxOrNull()
            val runFor = start?.let { exit.timestamp - it }
            if (runFor != null && runFor in 0..EARLY_MS) failures += exit.timestamp
            val trace = runCatching {
                exit.traceInputStream?.use { input ->
                    val bytes = ByteArray(TRACE_MAX)
                    var n = 0
                    while (n < bytes.size) {
                        val read = input.read(bytes, n, bytes.size - n)
                        if (read < 0) break
                        n += read
                    }
                    String(bytes, 0, n)
                }
            }.getOrNull()
            write(
                title, exit.timestamp,
                buildString {
                    appendLine("From Android's record of how Veneer stopped.")
                    exit.description?.let { appendLine("Android said: $it") }
                    runFor?.let { appendLine("It had been running for ${it / 1000} s.") }
                    if (!trace.isNullOrBlank()) {
                        appendLine()
                        append(trace)
                    }
                },
                startedAgo = runFor,
            )
        }
        p.edit {
            putLong(KEY_EXITS_SEEN, exits.maxOf { it.timestamp })
            putString(KEY_FAILURES, failures.takeLast(10).joinToString(","))
        }
    }

    /** Watches for the screen freezing during the first minute and saves where Veneer was stuck. */
    private fun startWatchdog() {
        val main = Handler(Looper.getMainLooper())
        thread(name = "Veneer watchdog", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            try {
                val until = startedUptime + EARLY_MS
                while (SystemClock.uptimeMillis() < until) {
                    val answered = AtomicBoolean(false)
                    main.post { answered.set(true) }
                    val asked = SystemClock.uptimeMillis()
                    while (!answered.get() && SystemClock.uptimeMillis() - asked < FREEZE_MS) Thread.sleep(100)
                    if (!answered.get()) {
                        val stuck = Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "    at $it" }
                        write("Veneer froze for more than ${FREEZE_MS / 1000} seconds", clock(), "The screen stopped answering while Veneer was busy here:\n$stuck")
                        // Android 11 and newer report a freeze that ends the app; older ones don't, so count it here.
                        if (Build.VERSION.SDK_INT < 30) prefs?.let { p ->
                            p.edit(commit = true) { putString(KEY_FAILURES, (longs(p, KEY_FAILURES) + clock()).takeLast(10).joinToString(",")) }
                        }
                        while (!answered.get() && SystemClock.uptimeMillis() < until + EARLY_MS) Thread.sleep(250)
                    }
                    Thread.sleep(1_000)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun write(title: String, at: Long, details: String, startedAgo: Long? = null) {
        val folder = dir ?: return
        folder.mkdirs()
        val ago = startedAgo ?: if (startedAt > 0) at - startedAt else null
        val text = buildString {
            appendLine(title)
            append("When: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(at)))
            if (ago != null && ago >= 0) append(" (").append(ago / 1000).append(" s after Veneer started)")
            appendLine()
            appendLine("App: $version")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine()
            append(details.trimEnd())
            appendLine()
        }
        File(folder, LAST).writeText(text)
        val history = File(folder, HISTORY)
        history.appendText(text + "\n" + "-".repeat(40) + "\n\n")
        if (history.length() > HISTORY_MAX) {
            val kept = history.readText().takeLast(HISTORY_MAX / 2)
            history.writeText(kept)
        }
    }

    private fun stackTrace(error: Throwable): String = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()

    private fun longs(p: SharedPreferences, key: String): List<Long> =
        p.getString(key, null).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }
}
