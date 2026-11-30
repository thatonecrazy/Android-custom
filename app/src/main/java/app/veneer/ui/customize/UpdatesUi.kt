package app.veneer.ui.customize

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.veneer.data.LauncherState
import app.veneer.apps.AppEntry
import app.veneer.system.Release
import app.veneer.system.SystemActions
import app.veneer.system.UpdateNotifications
import app.veneer.system.UpdateProblem
import app.veneer.system.UpdateProblems
import app.veneer.system.Updater
import app.veneer.ui.common.ClickRow
import app.veneer.ui.common.IconBadge
import app.veneer.ui.common.NoteText
import app.veneer.ui.common.SectionHeader
import app.veneer.ui.common.SettingCard
import app.veneer.ui.common.SwitchRow
import app.veneer.ui.theme.Vivid
import app.veneer.veneer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** "AC:B9:CB:8E … 92:CB:62:B7": enough of a key's fingerprint to tell two keys apart. */
internal fun shortKey(hex: String): String {
    val pairs = hex.uppercase().chunked(2)
    return if (pairs.size <= 8) pairs.joinToString(":") else pairs.take(4).joinToString(":") + " … " + pairs.takeLast(4).joinToString(":")
}

private fun ago(at: Long, now: Long): String = when {
    at <= 0 -> "Never"
    now - at < 60_000 -> "Just now"
    else -> DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

private fun day(context: Context, at: Long): String =
    DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)

private fun notificationsAllowed(context: Context): Boolean = UpdateNotifications.allowed(context)

/** Android's notification settings for Veneer's update notifications. */
private fun openNotificationSettings(context: Context) {
    val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, UpdateNotifications.CHANNEL)
    val app = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    if (!SystemActions.open(context, if (UpdateNotifications.appAllowed(context)) channel else app, quiet = true)) SystemActions.open(context, app)
}

/** What the fix button of a problem does. */
private fun fix(context: Context, updater: Updater, problem: UpdateProblem) {
    when (problem.fix) {
        UpdateProblem.Fix.CheckAgain -> updater.checkNow()
        UpdateProblem.Fix.Retry, UpdateProblem.Fix.InstallAgain -> updater.startUpdate()
        UpdateProblem.Fix.AllowInstalls -> updater.allowInstalls(context)
        UpdateProblem.Fix.None -> Unit
    }
}

/** Customize → Updates: the version you have, the newest one, Check now, and installing it. */
@Composable
fun UpdatesScreen(state: LauncherState, apps: List<AppEntry>, onBack: () -> Unit) {
    val context = LocalContext.current
    val updater = context.veneer.updater
    val status by updater.state.collectAsStateWithLifecycle()
    val latest by updater.latest.collectAsStateWithLifecycle()
    val checkedAt by updater.checkedAt.collectAsStateWithLifecycle()
    var canInstall by remember { mutableStateOf(updater.canInstall()) }
    var notify by remember { mutableStateOf(notificationsAllowed(context)) }
    var auto by remember { mutableStateOf(updater.autoCheck) }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(20_000)
            value = System.currentTimeMillis()
        }
    }
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notify = notificationsAllowed(context)
        if (!granted) openNotificationSettings(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstall = updater.canInstall()
        notify = notificationsAllowed(context)
        // Back from Android's "Install unknown apps" switch: the update carries on by itself.
        updater.continueIfAllowed()
    }
    // Always fresh when the page opens.
    LaunchedEffect(Unit) { updater.checkForPage() }
    // Android 13 and newer: ask once for notifications, so a new version can tell you it's there.
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotifications", false) && updater.autoCheck &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit { putBoolean("askedNotifications", true) }
            runCatching { askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    SettingsPage("Updates", onBack, state, apps, preview = null, section = Section.Updates) {
        item { VersionCard(updater, status, latest, checkedAt, now) }
        item { StatusCard(updater, status, canInstall) }
        val key = updater.signingKey
        if (key != null && key != Updater.RELEASE_KEY) item { KeyWarning(key) }
        latest?.let { release -> item { WhatsNew(release, updater.currentVersion) } }

        item { SectionHeader("Automatically") }
        item {
            SettingCard {
                Box(Modifier.testTag("updatesAuto")) {
                    SwitchRow(
                        "Check automatically",
                        auto,
                        "When you open Veneer and once a day, even when you don't open it",
                        icon = Icons.Filled.Schedule,
                    ) { on ->
                        auto = on
                        updater.autoCheck = on
                    }
                }
                Box(Modifier.testTag("updatesNotify")) {
                    ClickRow(
                        "Tell me when there's a new version",
                        if (notify) "On: a notification shows when Veneer finds one" else "Off: Android doesn't let Veneer send notifications. Tap to allow.",
                        icon = if (notify) Icons.Filled.Notifications else Icons.Filled.NotificationsOff,
                    ) {
                        if (!notify && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openNotificationSettings(context)
                        }
                    }
                }
            }
        }
        item {
            NoteText(
                "Updates come from Veneer's releases on GitHub. Each one is signed with the same key as the Veneer on your phone" +
                    (key?.let { " (${shortKey(it)})" } ?: "") +
                    ", so Android installs it over the old one and keeps your home screen and settings. " +
                    "The first update asks you to confirm; after that, Android 12 and newer may let Veneer update without asking.",
            )
        }
    }
}

@Composable
private fun VersionCard(updater: Updater, status: Updater.State, latest: Release?, checkedAt: Long, now: Long) {
    val context = LocalContext.current
    SettingCard {
        VersionRow(
            Icons.Filled.PhoneAndroid, "On this phone", "Veneer ${updater.currentVersion}",
            "Build ${updater.currentBuild}" + (updater.justUpdated?.let { " · updated just now" } ?: ""),
            Modifier.testTag("updatesInstalled"),
        )
        VersionRow(
            Icons.Filled.CloudDownload, "Newest version",
            latest?.let { "Veneer ${it.version}" } ?: "Not known yet",
            latest?.let { r -> if (r.publishedAt > 0) "Published ${day(context, r.publishedAt)}" else null } ?: "Tap Check now to find out",
            Modifier.testTag("updatesNewest"),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val checking = status is Updater.State.Checking
            Text(
                if (checking) "Checking GitHub…" else "Last checked: ${ago(checkedAt, now).lowercase().replaceFirstChar { it.uppercase() }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).testTag("updatesChecked"),
            )
            FilledTonalButton(
                onClick = { updater.checkNow() },
                enabled = !checking && status !is Updater.State.Downloading && status !is Updater.State.Installing,
                modifier = Modifier.testTag("checkNow"),
            ) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Check now")
            }
        }
    }
}

@Composable
private fun VersionRow(icon: ImageVector, label: String, value: String, detail: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The colored card for a version that's ready, downloading or installing. */
@Composable
private fun ReadyCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Vivid.Teal, Vivid.Blue)))
            .padding(20.dp)
            .animateContentSize(),
    ) { content() }
}

@Composable
private fun WhiteButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Vivid.Blue),
        modifier = modifier,
    ) { Text(label, fontWeight = FontWeight.Bold) }
}

@Composable
private fun StatusCard(updater: Updater, status: Updater.State, canInstall: Boolean) {
    val context = LocalContext.current
    when (status) {
        is Updater.State.Available -> ReadyCard {
            Text("Veneer ${status.release.version} is ready", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            if (status.release.headline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(status.release.headline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.92f))
            }
            status.note?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White)
            }
            Spacer(Modifier.height(14.dp))
            WhiteButton("Download and install", Modifier.testTag("downloadAndInstall")) { updater.startUpdate() }
            Spacer(Modifier.height(6.dp))
            Text(
                (if (status.release.sizeBytes > 0) "${UpdateProblems.size(status.release.sizeBytes)} download. " else "") +
                    if (canInstall) "Then Android asks you to confirm." else "Android asks you once to allow Veneer to install updates, then to confirm.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
        is Updater.State.Downloading -> ReadyCard(Modifier.testTag("updateProgress")) {
            Text("Downloading Veneer ${status.release.version}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { status.progress },
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (status.totalBytes > 0) "${UpdateProblems.size(status.doneBytes)} of ${UpdateProblems.size(status.totalBytes)}" else "Starting…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text("${(status.progress * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Color.White)
            }
            TextButton(onClick = { updater.cancelDownload() }, modifier = Modifier.testTag("updateCancel")) { Text("Cancel", color = Color.White) }
        }
        is Updater.State.NeedsPermission -> ProblemCard(
            UpdateProblems.installsNotAllowed.copy(title = "One more step: allow Veneer to install updates"),
            onFix = { updater.allowInstalls(context) },
            fixTag = "allowInstalls",
        )
        is Updater.State.Installing -> ReadyCard {
            if (status.confirm == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Installing Veneer ${status.release.version}…", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android is checking the update. Veneer closes and opens again on the new version.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f),
                )
            } else {
                Text("Confirm the update", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tap Update (or Install) in Android's window. Veneer then closes and opens again on Veneer ${status.release.version}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f),
                )
                Spacer(Modifier.height(12.dp))
                WhiteButton("Show Android's window", Modifier.testTag("showInstallWindow")) {
                    runCatching { context.startActivity(Intent(status.confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        is Updater.State.Failed -> ProblemCard(
            status.problem,
            onFix = { fix(context, updater, status.problem) },
            page = status.release?.page?.takeIf { it.isNotBlank() } ?: Updater.RELEASES_PAGE,
        )
        is Updater.State.UpToDate -> SettingCard(Modifier.testTag("upToDate")) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Vivid.Green.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Vivid.Green) }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        updater.justUpdated?.let { "Updated to Veneer $it" } ?: "You have the newest version",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Veneer ${updater.currentVersion} is the newest version on GitHub.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Updater.State.Checking, Updater.State.Idle -> Unit
    }
}

/** What went wrong, in plain words, with the button that fixes it and Android's own words underneath. */
@Composable
private fun ProblemCard(problem: UpdateProblem, onFix: () -> Unit, page: String? = null, fixTag: String = "updateFix") {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(20.dp)
            .testTag("updateProblem"),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Text(problem.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
        }
        Spacer(Modifier.height(8.dp))
        Text(problem.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        problem.said?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                "Android said: $it",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (problem.fix != UpdateProblem.Fix.None) {
                Button(onClick = onFix, modifier = Modifier.testTag(fixTag)) { Text(problem.fix.label, fontWeight = FontWeight.Bold) }
            }
            val manual = problem.fix == UpdateProblem.Fix.None || problem.fix == UpdateProblem.Fix.InstallAgain || problem.fix == UpdateProblem.Fix.Retry
            if (page != null && manual) {
                TextButton(onClick = { SystemActions.open(context, Intent(Intent.ACTION_VIEW, page.toUri())) }, modifier = Modifier.testTag("updateDownloadPage")) {
                    Text("Open the download page", color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}

/** The Veneer on the phone isn't signed like the releases, so no release can install over it. */
@Composable
private fun KeyWarning(key: String) {
    SettingCard(Modifier.testTag("keyWarning")) {
        ClickRow(
            "Your Veneer is signed with a different key",
            "The releases on GitHub are signed with ${shortKey(Updater.RELEASE_KEY)}, but the Veneer on your phone with ${shortKey(key)}. " +
                "Android won't install them over it (\"App not installed\"). Save a backup, uninstall Veneer, install the newest release from GitHub, then restore the backup; after that, updates work from here.",
            icon = Icons.Filled.Key,
        ) {}
    }
}

@Composable
private fun WhatsNew(release: Release, installed: String) {
    var all by rememberSaveable { mutableStateOf(false) }
    val lines = release.notes.lines().dropWhile { it.isBlank() }
    if (lines.isEmpty()) return
    val newer = app.veneer.system.ReleaseInfo.isNewer(release.version, installed)
    SectionHeader(if (newer) "What's new in ${release.version}" else "What's in ${release.version}")
    SettingCard(Modifier.testTag("updatesWhatsNew")) {
        Column(
            Modifier
                .clickable { all = !all }
                .padding(16.dp)
                .animateContentSize(),
        ) {
            Text(lines.first(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            val rest = lines.drop(1).joinToString("\n").trim()
            if (rest.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    rest,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (all) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(if (all) "Show less" else "Show all", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** A banner at the top of Customize while a new version is ready, downloading or installing. Tapping it opens Updates. */
@Composable
fun UpdateBanner(onOpen: () -> Unit) {
    val context = LocalContext.current
    val updater = context.veneer.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val s = state
    val release = when (s) {
        is Updater.State.Available -> s.release
        is Updater.State.Downloading -> s.release
        is Updater.State.NeedsPermission -> s.release
        is Updater.State.Installing -> s.release
        is Updater.State.Failed -> s.release
        else -> null
    }
    AnimatedVisibility(release != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        if (release == null) return@AnimatedVisibility
        ReadyCard(Modifier.clickable(onClick = onOpen).testTag("updateBanner")) {
            Text("Veneer ${release.version} is ready", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
            if (release.headline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(release.headline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            when (s) {
                is Updater.State.Downloading -> {
                    Text("Downloading… ${(s.progress * 100).roundToInt()}%", color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { s.progress }, color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), modifier = Modifier.fillMaxWidth())
                }
                is Updater.State.Installing -> Text(
                    if (s.confirm != null) "Confirm the install in Android's window." else "Installing… Veneer opens again when it's done.",
                    color = Color.White,
                )
                is Updater.State.NeedsPermission -> {
                    Text("One more step: allow Veneer to install updates.", color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    WhiteButton("Open setting") { updater.allowInstalls(context) }
                }
                is Updater.State.Failed -> {
                    Text(s.problem.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    WhiteButton("See how to fix it", onClick = onOpen)
                }
                else -> WhiteButton("Download and install", Modifier.testTag("bannerInstall")) { updater.startUpdate() }
            }
        }
    }
}
