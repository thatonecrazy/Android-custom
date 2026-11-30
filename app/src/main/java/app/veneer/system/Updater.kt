package app.veneer.system

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import app.veneer.system.UpdateProblem.Fix
import app.veneer.veneer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

/** A published version of Veneer. */
data class Release(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val page: String,
    /** When it was published on GitHub, in milliseconds; 0 when unknown. */
    val publishedAt: Long = 0L,
) {
    /** The first line of the notes: what changed, in one sentence. */
    val headline: String get() = notes.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

/** Reading GitHub's description of a release, and comparing versions. Plain Kotlin, so it's easy to test. */
object ReleaseInfo {
    private val json = Json { ignoreUnknownKeys = true }

    /** What GitHub's "latest release" answer holds. */
    sealed interface Latest {
        data class Ready(val release: Release) : Latest

        /** Published, but the install file isn't attached (yet). */
        data class NoApk(val version: String) : Latest

        data object Unreadable : Latest
    }

    fun read(body: String): Latest {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return Latest.Unreadable
        val tag = root.text("tag_name") ?: return Latest.Unreadable
        val version = tag.removePrefix("v").removePrefix("V")
        val apk = (root["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.firstOrNull { a ->
            a.text("name")?.endsWith(".apk", ignoreCase = true) == true
        } ?: return Latest.NoApk(version)
        val url = apk.text("browser_download_url") ?: return Latest.NoApk(version)
        return Latest.Ready(
            Release(
                version = version,
                notes = root.text("body")?.trim().orEmpty(),
                apkUrl = url,
                sizeBytes = (apk["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
                page = root.text("html_url").orEmpty(),
                publishedAt = root.text("published_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
            ),
        )
    }

    /** The release in GitHub's "latest release" answer, or null when it has no APK attached. */
    fun parse(body: String): Release? = (read(body) as? Latest.Ready)?.release

    /** Whether [candidate] is a later version than [current], comparing number by number (1.10 is after 1.9). */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.', '-', '+').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** A JSON string field; null when it's missing or JSON null. */
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** What stopped an update, in plain words, and the one thing that fixes it. */
data class UpdateProblem(
    val title: String,
    val detail: String,
    val fix: Fix,
    /** Android's or GitHub's own words, when they said something. */
    val said: String? = null,
) {
    enum class Fix(val label: String) {
        /** Ask GitHub again. */
        CheckAgain("Check now"),

        /** Download the file again. */
        Retry("Retry"),

        /** Hand the file that's already downloaded to Android again. */
        InstallAgain("Try again"),

        /** Android's "Install unknown apps" switch for Veneer. */
        AllowInstalls("Open setting"),

        None(""),
    }
}

/** What a downloaded file turned out to be. [sameKey] is null when Android couldn't tell. */
internal data class ApkFacts(val packageName: String, val versionCode: Long, val versionName: String?, val sameKey: Boolean?)

/** One answer from a web server. */
internal class HttpAnswer(
    val code: Int,
    private val headers: Map<String, String>,
    /** The body's length in bytes, or -1 when the server didn't say. */
    val length: Long,
    private val stream: () -> InputStream?,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun header(name: String): String? = headers[name.lowercase()]
    fun body(): InputStream = stream() ?: ByteArrayInputStream(ByteArray(0))
    fun text(): String = body().use { it.readBytes().decodeToString() }
    override fun close() = onClose()
}

/** Fetches a URL. Tests put a fake one in. */
internal fun interface Http {
    fun get(url: String, headers: Map<String, String>): HttpAnswer

    companion object {
        val Real = Http { url, headers ->
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                val fields = conn.headerFields.entries.filter { it.key != null }.associate { it.key.lowercase() to it.value.firstOrNull().orEmpty() }
                HttpAnswer(code, fields, conn.contentLengthLong, { if (code in 200..299) conn.inputStream else conn.errorStream }, { conn.disconnect() })
            } catch (e: Throwable) {
                conn.disconnect()
                throw e
            }
        }
    }
}

/** A problem found while downloading, carried out of the download as an exception. */
private class DownloadProblem(val problem: UpdateProblem) : IOException(problem.title)

/** Every way an update can go wrong, in plain words, each with its fix. */
internal object UpdateProblems {
    val noInternet = UpdateProblem(
        "No internet connection",
        "Veneer couldn't reach GitHub, where its updates are. Connect to Wi-Fi or mobile data, then tap Check now.",
        Fix.CheckAgain,
    )

    fun network(e: Throwable): UpdateProblem = when (e) {
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> noInternet.copy(said = e.message)
        is SocketTimeoutException -> UpdateProblem(
            "GitHub took too long to answer",
            "The connection is too slow, or it dropped. Tap Check now to try again, or switch between Wi-Fi and mobile data.",
            Fix.CheckAgain,
        )
        is SSLException -> UpdateProblem(
            "Couldn't connect securely to GitHub",
            "Check that the phone's date and time are right. Some public Wi-Fi networks block secure connections too: try mobile data, then tap Check now.",
            Fix.CheckAgain,
            e.message,
        )
        is IOException -> UpdateProblem("Couldn't reach GitHub", "The connection to GitHub broke off. Tap Check now to try again.", Fix.CheckAgain, e.message)
        else -> UpdateProblem("Something went wrong while checking", "Tap Check now to try again.", Fix.CheckAgain, "${e::class.java.simpleName}: ${e.message}")
    }

    fun rateLimited(resetAt: Long?, now: Long): UpdateProblem {
        val time = resetAt?.takeIf { it > now }?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        return UpdateProblem(
            "GitHub asked Veneer to wait",
            "GitHub allows 60 update checks an hour from one internet connection, and they're used up for now " +
                "(on mobile data, many phones can share one connection). " +
                (if (time != null) "Try again after $time, or switch to Wi-Fi and tap Check now." else "Try again in a while, or switch to Wi-Fi and tap Check now."),
            Fix.CheckAgain,
        )
    }

    fun server(code: Int) = UpdateProblem(
        "GitHub isn't answering right now",
        "GitHub answered with error $code. That's on GitHub's side and usually passes in a few minutes. Tap Check now to try again.",
        Fix.CheckAgain,
    )

    fun refused(code: Int) = UpdateProblem(
        "GitHub refused the request",
        "GitHub answered with error $code. Try again in a few minutes; if it keeps happening, the network you're on may be blocking GitHub.",
        Fix.CheckAgain,
    )

    val noReleases = UpdateProblem(
        "No versions published yet",
        "Veneer's page on GitHub has no releases, so there's nothing to install yet.",
        Fix.CheckAgain,
    )

    fun noApk(version: String) = UpdateProblem(
        "Veneer $version is still being published",
        "The new version is out, but its install file isn't attached yet. That usually takes a few minutes; tap Check now again then.",
        Fix.CheckAgain,
    )

    val unreadable = UpdateProblem(
        "GitHub's answer didn't make sense",
        "Veneer couldn't read the release information. Tap Check now to try again in a few minutes.",
        Fix.CheckAgain,
    )

    fun downloadStopped(e: Throwable?) = UpdateProblem(
        "The download didn't finish",
        "The internet connection dropped while downloading. Check the connection, then tap Retry.",
        Fix.Retry,
        e?.message,
    )

    fun downloadAnswer(code: Int) = UpdateProblem(
        "The download didn't work",
        "GitHub answered with error $code instead of sending the file. Tap Retry; if it keeps happening, try again later.",
        Fix.Retry,
    )

    fun incomplete(got: Long, expected: Long) = UpdateProblem(
        "The download was incomplete",
        "Only ${size(got)} of ${size(expected)} arrived. Tap Retry to download it again.",
        Fix.Retry,
    )

    fun noSpace(bytes: Long) = UpdateProblem(
        "Not enough free space",
        "The update needs about ${size((if (bytes > 0) bytes else 4_000_000L) * 3)} free while it installs. Free up some space, then tap Retry.",
        Fix.Retry,
    )

    val damaged = UpdateProblem(
        "The downloaded file is damaged",
        "Android couldn't read the file as an app, so it wasn't installed. Tap Retry to download it again.",
        Fix.Retry,
    )

    val notVeneer = UpdateProblem(
        "That download isn't Veneer",
        "The file from GitHub is a different app, so it wasn't installed. Tap Retry; if it happens again, the release itself is broken.",
        Fix.Retry,
    )

    fun notNewer(fileBuild: Long, phoneBuild: Long) = UpdateProblem(
        "This file isn't newer than your Veneer",
        "The file on GitHub is build $fileBuild and your Veneer is build $phoneBuild, so Android would refuse it with \"App not installed\". " +
            "That's a mistake in the release, not on your phone; the next release fixes it.",
        Fix.CheckAgain,
    )

    val differentKey = UpdateProblem(
        "App not installed: signed with a different key",
        "This update is signed with a different key than the Veneer on your phone, and Android only installs an update over an app signed with the same key. " +
            "To switch anyway: save a backup in Customize → Backup, uninstall Veneer, install the new version from its download page, then restore the backup.",
        Fix.None,
    )

    val installsNotAllowed = UpdateProblem(
        "Veneer isn't allowed to install updates",
        "Android asks once before an app may install updates. Tap Open setting, turn on \"Allow from this source\" for Veneer, then come back: the update carries on by itself.",
        Fix.AllowInstalls,
    )

    fun couldNotStart(e: Throwable) = UpdateProblem(
        "Android couldn't start the update",
        "Android's installer didn't accept the update. Tap Try again; if it keeps happening, restart the phone first.",
        Fix.InstallAgain,
        e.message ?: e::class.java.simpleName,
    )

    /** Android's answer when it didn't install the update ("App not installed"), with the reason it gave. */
    fun installFailed(status: Int, message: String?): UpdateProblem {
        val said = message?.takeIf { it.isNotBlank() }
        val m = said.orEmpty()
        return when {
            "UPDATE_INCOMPATIBLE" in m || "INCONSISTENT_CERTIFICATES" in m || "signatures do not match" in m.lowercase() -> differentKey.copy(said = said)
            "VERSION_DOWNGRADE" in m -> UpdateProblem(
                "App not installed: your Veneer is newer",
                "The file is an older Veneer than the one on your phone, and Android doesn't install an older version over a newer one. Nothing needs fixing.",
                Fix.CheckAgain,
                said,
            )
            status == PackageInstaller.STATUS_FAILURE_STORAGE || "INSUFFICIENT_STORAGE" in m -> noSpace(0L).copy(title = "App not installed: not enough space", said = said)
            status == PackageInstaller.STATUS_FAILURE_INVALID || "PARSE_FAILED" in m || "INVALID_APK" in m -> damaged.copy(title = "App not installed: the file is damaged", said = said)
            status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> UpdateProblem(
                "App not installed: it doesn't work on this phone",
                when {
                    "OLDER_SDK" in m -> "This version needs a newer version of Android than your phone has."
                    "ABI" in m -> "This version doesn't support your phone's processor."
                    else -> "Android said this version isn't compatible with your phone."
                },
                Fix.None,
                said,
            )
            status == PackageInstaller.STATUS_FAILURE_BLOCKED || "USER_RESTRICTED" in m || "VERIFICATION" in m -> UpdateProblem(
                "App not installed: Android blocked it",
                "Something on the phone stopped the install: Play Protect, Samsung's Auto Blocker (Settings → Security and privacy → Auto Blocker), " +
                    "or a rule on a work phone. If Play Protect asked about Veneer, choose to install anyway. Then tap Try again.",
                Fix.InstallAgain,
                said,
            )
            status == PackageInstaller.STATUS_FAILURE_CONFLICT -> UpdateProblem(
                "App not installed: it clashes with your Veneer",
                "Android said the update conflicts with the Veneer on your phone. Restart the phone, then tap Try again. If it still fails, install it from the download page.",
                Fix.InstallAgain,
                said,
            )
            status == STATUS_FAILURE_TIMEOUT -> UpdateProblem(
                "App not installed: Android took too long",
                "Android's installer didn't finish in time. Tap Try again.",
                Fix.InstallAgain,
                said,
            )
            else -> UpdateProblem(
                "App not installed",
                "Android didn't install the update" + (if (said == null) " and didn't say why" else "") +
                    ". Tap Try again; if it fails again, restart the phone, or install it from the download page.",
                Fix.InstallAgain,
                said,
            )
        }
    }

    /** PackageInstaller.STATUS_FAILURE_TIMEOUT, which only Android 14 and newer name. */
    private const val STATUS_FAILURE_TIMEOUT = 8

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> "${bytes / 1_000} KB"
        else -> "$bytes bytes"
    }
}

/**
 * Keeps Veneer up to date from its releases on GitHub: checks for a newer version (when Veneer
 * opens, once a day, and whenever you tap Check now), downloads it, makes sure it's a newer
 * Veneer signed with the same key, and hands it to Android's installer. Anything that goes wrong
 * ends up as an [UpdateProblem] with the fix, never as silence.
 */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {

    sealed interface State {
        /** Not checked since Veneer started; [latest] still shows what the last check found. */
        data object Idle : State
        data object Checking : State

        /** Nothing newer than the Veneer on the phone. [latest] is the newest release on GitHub. */
        data class UpToDate(val latest: Release? = null) : State

        /** A newer version is ready to download. [note] says why it's back here, when it is (a cancelled install). */
        data class Available(val release: Release, val note: String? = null) : State
        data class Downloading(val release: Release, val progress: Float, val doneBytes: Long = 0L, val totalBytes: Long = 0L) : State

        /** Downloaded and checked, waiting for Android's "Install unknown apps" switch. */
        data class NeedsPermission(val release: Release) : State

        /** With Android's installer. [confirm] is Android's confirmation window, once Android asks for one. */
        data class Installing(val release: Release, val confirm: Intent? = null) : State
        data class Failed(val problem: UpdateProblem, val release: Release? = null) : State
    }

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    // What tests replace: the network, the background thread, reading a downloaded file, and the installer.
    internal var http: Http = Http.Real
    internal var io: CoroutineDispatcher = Dispatchers.IO
    internal var online: () -> Boolean = ::hasNetwork
    internal var inspect: (File) -> ApkFacts? = ::inspectApk
    internal var installer: (File) -> Unit = ::sessionInstall
    internal var clock: () -> Long = { System.currentTimeMillis() }

    private val _latest = MutableStateFlow(prefs.getString(KEY_BODY, null)?.let { ReleaseInfo.parse(it) })

    /** The newest release on GitHub, from the last check that reached it (kept across restarts). */
    val latest: StateFlow<Release?> = _latest.asStateFlow()

    private val _checkedAt = MutableStateFlow(prefs.getLong(KEY_CHECKED, 0L))

    /** When Veneer last heard from GitHub, in milliseconds; 0 if never. */
    val checkedAt: StateFlow<Long> = _checkedAt.asStateFlow()

    private val _state = MutableStateFlow<State>(
        _latest.value?.takeIf { ReleaseInfo.isNewer(it.version, currentVersion) }?.let { State.Available(it) } ?: State.Idle,
    )
    val state: StateFlow<State> = _state.asStateFlow()

    /** The version Veneer updated itself to in the last few days, for the "Updated" line; null otherwise. */
    val justUpdated: String?

    /** The download waiting for Android's go-ahead, or for another try at installing. */
    @Volatile
    private var downloaded: Pair<Release, File>? = null
    private var work: Job? = null

    init {
        val installing = prefs.getString(KEY_INSTALLING, null)
        if (installing != null) {
            // Android replaced Veneer while it was installing: this is the first start after that.
            prefs.edit {
                remove(KEY_INSTALLING)
                if (installing == currentVersion) putString(KEY_UPDATED_TO, installing).putLong(KEY_UPDATED_AT, clock())
            }
        }
        justUpdated = prefs.getString(KEY_UPDATED_TO, null)
            ?.takeIf { it == currentVersion && clock() - prefs.getLong(KEY_UPDATED_AT, 0L) < 3 * DAY_MS }
    }

    /** Lets tests and screenshots show a state without the network. */
    fun setStateForPreview(state: State) {
        _state.value = state
        when (state) {
            is State.Available -> _latest.value = state.release
            is State.UpToDate -> state.latest?.let { _latest.value = it }
            else -> Unit
        }
    }

    /** Whether Veneer looks for updates on its own: when it opens and once a day. */
    var autoCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO, true)
        set(value) {
            prefs.edit { putBoolean(KEY_AUTO, value) }
            UpdateCheckJob.schedule(context, value)
        }

    private fun packageInfo(flags: Int = 0): PackageInfo? =
        runCatching { context.packageManager.getPackageInfo(context.packageName, flags) }.getOrNull()

    val currentVersion: String get() = packageInfo()?.versionName ?: "0"

    /** The installed build number (versionCode), which every release raises. */
    val currentBuild: Long get() = packageInfo()?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L

    /** The SHA-256 fingerprint of the key the installed Veneer is signed with, or null if Android won't say. */
    val signingKey: String? get() = signerDigests(packageInfo(signatureFlags))?.singleOrNull()

    /** Whether Android lets Veneer install apps (the one-time "Install unknown apps" switch). */
    fun canInstall(): Boolean = runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    /** Opens Android's switch that lets Veneer install its own updates. */
    fun allowInstalls(from: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        if (!SystemActions.open(from, intent, quiet = true)) SystemActions.open(from, Intent(Settings.ACTION_SECURITY_SETTINGS))
    }

    private val busy: Boolean
        get() = _state.value.let { it is State.Checking || it is State.Downloading || it is State.Installing }

    /**
     * When Veneer opens (the home screen comes up, or Customize opens): looks for a new version,
     * unless automatic checks are off or it already looked in the last half hour.
     */
    fun checkOnOpen(afterMs: Long = 0L) {
        if (!autoCheck) return
        scope.launch {
            if (afterMs > 0) delay(afterMs)
            if (busy || _state.value is State.NeedsPermission) return@launch
            if (clock() - prefs.getLong(KEY_ATTEMPT, 0L) < OPEN_GAP_MS) return@launch
            check(automatic = true)
        }
    }

    /** The Updates page: always fresh when it opens, unless a check just ran. */
    fun checkForPage() {
        // Mid-update (waiting for Android's go-ahead), the page shows that step rather than starting over.
        if (busy || _state.value is State.NeedsPermission) return
        if (clock() - prefs.getLong(KEY_ATTEMPT, 0L) < PAGE_GAP_MS && _state.value !is State.Idle) return
        scope.launch { check() }
    }

    /** "Check now". */
    fun checkNow() {
        scope.launch { check() }
    }

    /**
     * Asks GitHub for the newest release. A check Veneer made by itself ([automatic]) sends a
     * notification when it finds a new version, once per version; if it fails, it leaves what's
     * on screen as it was, so the failure only shows when you check yourself.
     */
    suspend fun check(automatic: Boolean = false): State {
        val before = _state.value
        if (before is State.Checking || before is State.Downloading || before is State.Installing) return before
        _state.value = State.Checking
        prefs.edit { putLong(KEY_ATTEMPT, clock()) }
        val next = try {
            withContext(io) { lookUp() }
        } catch (e: CancellationException) {
            _state.value = before
            throw e
        } catch (e: Throwable) {
            State.Failed(UpdateProblems.network(e))
        }
        if (next is State.Available || next is State.UpToDate) {
            val now = clock()
            prefs.edit { putLong(KEY_CHECKED, now) }
            _checkedAt.value = now
        }
        // A check Veneer made by itself doesn't replace what's on screen with a failure nobody asked about.
        _state.value = if (automatic && next is State.Failed) before else next
        when (next) {
            is State.Available -> if (automatic) UpdateNotifications.available(context, next.release)
            is State.UpToDate -> UpdateNotifications.clear(context)
            else -> Unit
        }
        return next
    }

    private fun lookUp(): State {
        if (!online()) return State.Failed(UpdateProblems.noInternet)
        val cached = prefs.getString(KEY_BODY, null)
        val etag = prefs.getString(KEY_ETAG, null)
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            put("X-GitHub-Api-Version", "2022-11-28")
            put("User-Agent", USER_AGENT)
            // An unchanged answer comes back empty and doesn't count against GitHub's hourly limit.
            if (cached != null && etag != null) put("If-None-Match", etag)
        }
        val body = http.get(LATEST_URL, headers).use { answer ->
            when (answer.code) {
                200 -> answer.text().also { text ->
                    prefs.edit {
                        putString(KEY_BODY, text)
                        val tag = answer.header("etag")
                        if (tag != null) putString(KEY_ETAG, tag) else remove(KEY_ETAG)
                    }
                }
                304 -> cached ?: return State.Failed(UpdateProblems.unreadable)
                404 -> return State.Failed(UpdateProblems.noReleases)
                403, 429 -> return State.Failed(
                    if (answer.code == 429 || answer.header("x-ratelimit-remaining") == "0") {
                        UpdateProblems.rateLimited(answer.header("x-ratelimit-reset")?.toLongOrNull()?.times(1000), clock())
                    } else {
                        UpdateProblems.refused(answer.code)
                    },
                )
                else -> return State.Failed(UpdateProblems.server(answer.code))
            }
        }
        return when (val found = ReleaseInfo.read(body)) {
            is ReleaseInfo.Latest.Ready -> {
                _latest.value = found.release
                if (ReleaseInfo.isNewer(found.release.version, currentVersion)) State.Available(found.release) else State.UpToDate(found.release)
            }
            is ReleaseInfo.Latest.NoApk ->
                if (ReleaseInfo.isNewer(found.version, currentVersion)) State.Failed(UpdateProblems.noApk(found.version)) else State.UpToDate(_latest.value)
            ReleaseInfo.Latest.Unreadable -> State.Failed(UpdateProblems.unreadable)
        }
    }

    /** The release that "Download and install" would install now, if any. */
    fun pendingRelease(): Release? = when (val s = _state.value) {
        is State.Available -> s.release
        is State.NeedsPermission -> s.release
        is State.Failed -> s.release
        else -> null
    } ?: _latest.value?.takeIf { ReleaseInfo.isNewer(it.version, currentVersion) }

    /** "Download and install" (and Retry): downloads, checks and installs the newest version. */
    fun startUpdate() {
        if (busy) return
        val release = pendingRelease() ?: return
        work = scope.launch { update(release) }
    }

    /** Stops a download that's under way; the update stays ready to start again. */
    fun cancelDownload() {
        if (_state.value is State.Downloading) work?.cancel()
    }

    /** Back from Android's settings: carries on with the install if Veneer may install now. */
    fun continueIfAllowed() {
        val s = _state.value as? State.NeedsPermission ?: return
        if (!canInstall()) return
        val file = downloaded?.takeIf { it.first == s.release }?.second
        work = scope.launch { if (file != null && file.exists()) install(s.release, file) else update(s.release) }
    }

    /** Downloads [release], makes sure it's a newer Veneer with the same key, and hands it to Android. */
    suspend fun update(release: Release) {
        val s = _state.value
        if (s is State.Downloading || s is State.Installing) return
        _state.value = State.Downloading(release, 0f, 0L, release.sizeBytes)
        val file = try {
            download(release)
        } catch (e: CancellationException) {
            _state.value = State.Available(release)
            throw e
        } catch (e: Throwable) {
            _state.value = State.Failed(downloadProblem(e, release), release)
            return
        }
        val facts = withContext(io) { runCatching { inspect(file) }.getOrNull() }
        val problem = when {
            facts == null -> UpdateProblems.damaged
            facts.packageName != context.packageName -> UpdateProblems.notVeneer
            facts.versionCode <= currentBuild && currentBuild > 0 -> UpdateProblems.notNewer(facts.versionCode, currentBuild)
            facts.sameKey == false -> UpdateProblems.differentKey
            else -> null
        }
        if (problem != null) {
            if (problem.fix == UpdateProblem.Fix.Retry) file.delete()
            _state.value = State.Failed(problem, release)
            return
        }
        downloaded = release to file
        install(release, file)
    }

    private suspend fun install(release: Release, file: File) {
        if (!canInstall()) {
            _state.value = State.NeedsPermission(release)
            return
        }
        _state.value = State.Installing(release)
        prefs.edit(commit = true) { putString(KEY_INSTALLING, release.version) }
        withContext(io) { runCatching { installer(file) } }.onFailure { e ->
            prefs.edit { remove(KEY_INSTALLING) }
            _state.value = State.Failed(UpdateProblems.couldNotStart(e), release)
        }
    }

    private suspend fun download(release: Release): File = withContext(io) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "Veneer-${release.version}.apk")
        // Downloaded before (a cancelled install, or "Try again"): no need to fetch it twice.
        if (target.exists() && release.sizeBytes > 0 && target.length() == release.sizeBytes) return@withContext target
        dir.listFiles()?.forEach { it.delete() }
        val needed = (if (release.sizeBytes > 0) release.sizeBytes else 4_000_000L) * 3
        if (freeSpace(dir) in 1 until needed) throw DownloadProblem(UpdateProblems.noSpace(release.sizeBytes))
        val part = File(dir, target.name + ".part")
        http.get(release.apkUrl, mapOf("User-Agent" to USER_AGENT, "Accept" to "application/octet-stream")).use { answer ->
            if (answer.code != 200) throw DownloadProblem(UpdateProblems.downloadAnswer(answer.code))
            val total = answer.length.takeIf { it > 0 } ?: release.sizeBytes
            var done = 0L
            answer.body().use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var shown = -1f
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val p = (done.toFloat() / total).coerceIn(0f, 1f)
                            if (p - shown >= 0.01f) {
                                shown = p
                                _state.value = State.Downloading(release, p, done, total)
                            }
                        }
                    }
                }
            }
            if (total > 0 && done != total) {
                part.delete()
                throw DownloadProblem(UpdateProblems.incomplete(done, total))
            }
        }
        if (!part.renameTo(target)) throw DownloadProblem(UpdateProblems.downloadStopped(null))
        target
    }

    /** Room for the download, counting cached files Android can clear to make space. */
    private fun freeSpace(dir: File): Long = runCatching {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(dir))
    }.getOrElse { dir.usableSpace }

    private fun downloadProblem(e: Throwable, release: Release): UpdateProblem = when {
        e is DownloadProblem -> e.problem
        generateSequence(e) { it.cause }.any { "ENOSPC" in it.message.orEmpty() || "No space left" in it.message.orEmpty() } ->
            UpdateProblems.noSpace(release.sizeBytes)
        e is UnknownHostException || e is ConnectException || e is NoRouteToHostException || e is SocketException ||
            e is SocketTimeoutException || e is SSLException || e is IOException -> UpdateProblems.downloadStopped(e)
        else -> UpdateProblems.downloadStopped(e).copy(said = "${e::class.java.simpleName}: ${e.message}")
    }

    /** Android's answer about an install, from [InstallResultReceiver]. */
    fun onInstallResult(status: Int, message: String?, confirm: Intent? = null) {
        val release = when (val s = _state.value) {
            is State.Installing -> s.release
            is State.NeedsPermission -> s.release
            else -> downloaded?.first ?: _latest.value
        }
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) UpdateNotifications.clearConfirm(context)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (release != null) _state.value = State.Installing(release, confirm)
            PackageInstaller.STATUS_SUCCESS -> {
                prefs.edit { remove(KEY_INSTALLING) }
                _state.value = State.UpToDate(release)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                prefs.edit { remove(KEY_INSTALLING) }
                _state.value = release?.let {
                    State.Available(it, "The install was cancelled, so nothing changed. Tap Download and install to try again.")
                } ?: State.Idle
            }
            else -> {
                prefs.edit { remove(KEY_INSTALLING) }
                val problem = UpdateProblems.installFailed(status, message)
                if (problem.fix == UpdateProblem.Fix.Retry) downloaded?.second?.delete()
                _state.value = State.Failed(problem, release)
            }
        }
    }

    /** Shows Android's confirmation window, from a notification as well when Veneer isn't on screen. */
    fun showConfirm(from: Context, confirm: Intent) {
        val release = (_state.value as? State.Installing)?.release
        val opened = runCatching { from.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!opened || !onScreen()) release?.let { UpdateNotifications.confirm(context, it, confirm) }
    }

    private fun onScreen(): Boolean = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(true)

    private fun hasNetwork(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching true
        val network = cm.activeNetwork ?: return@runCatching false
        cm.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: true
    }.getOrDefault(true)

    @Suppress("DEPRECATION")
    private val signatureFlags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** Reads a downloaded file as an app: which app, which build, and whether it has the same key. */
    private fun inspectApk(file: File): ApkFacts? {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(file.path, signatureFlags) ?: return null
        val theirs = signerDigests(info)
        val ours = signerDigests(packageInfo(signatureFlags))
        val same = if (theirs == null || ours == null) null else ours.any { it in theirs }
        return ApkFacts(info.packageName, PackageInfoCompat.getLongVersionCode(info), info.versionName, same)
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo?): Set<String>? {
        info ?: return null
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return null
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures
        }
        return signatures?.takeIf { it.isNotEmpty() }?.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { b -> (b.toInt() and 0xFF).toString(16).padStart(2, '0') }
        }?.toSet()
    }

    private fun sessionInstall(file: File) {
        val installer = context.packageManager.packageInstaller
        // Sessions an earlier try left open would only take up space.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("veneer.apk", 0, file.length()).use { out ->
                        input.copyTo(out, 256 * 1024)
                        session.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(
                    context, id,
                    Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                    flags,
                )
                session.commit(result.intentSender)
            }
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    companion object {
        /** Where new versions are published. */
        const val REPO = "thatonecrazy/Android-custom"
        const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
        const val RELEASES_PAGE = "https://github.com/$REPO/releases"

        /**
         * The SHA-256 fingerprint of the key every release is signed with (app/debug.keystore, the
         * same on every machine and in GitHub's build). A Veneer signed with another key can't be
         * updated from the releases, and the Updates page says so.
         */
        const val RELEASE_KEY = "acb9cb8ea38b792c8fcfee9f32cd1bad116f3cc5fec7d2a061951aa092cb62b7"
        private const val USER_AGENT = "Veneer-updater"

        /** Opening Veneer looks again at most this often. */
        const val OPEN_GAP_MS = 30 * 60_000L

        /** Opening the Updates page looks again unless a check ran this recently. */
        const val PAGE_GAP_MS = 60_000L
        const val DAY_MS = 24 * 60 * 60_000L

        private const val KEY_AUTO = "auto"
        private const val KEY_ATTEMPT = "attempt"
        private const val KEY_CHECKED = "checked"
        private const val KEY_BODY = "latestBody"
        private const val KEY_ETAG = "latestEtag"
        private const val KEY_INSTALLING = "installing"
        private const val KEY_UPDATED_TO = "updatedTo"
        private const val KEY_UPDATED_AT = "updatedAt"
    }
}

/** Gets Android's answer about an update install, and shows the confirmation window when Android asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val confirm = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            null
        }
        val updater = context.veneer.updater
        updater.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm)
        if (confirm != null) updater.showConfirm(context, confirm)
    }
}
