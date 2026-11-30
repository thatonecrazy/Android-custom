package app.veneer.ui.customize

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.veneer.data.IslandAction
import app.veneer.system.IslandMode
import app.veneer.system.IslandRunner
import app.veneer.system.IslandStatus
import app.veneer.system.IslandTestNotification
import app.veneer.system.SystemActions
import app.veneer.ui.island.IslandButtonView
import app.veneer.ui.island.glowRoom
import kotlinx.coroutines.delay
import android.media.session.MediaSessionManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import android.app.WallpaperManager
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.material.icons.filled.Image
import app.veneer.data.LockBackground
import app.veneer.data.MUSIC_LINGER_CHOICES
import app.veneer.system.WidgetPhotos
import app.veneer.ui.common.FloatSliderRow
import app.veneer.ui.lock.LockBackdrops
import kotlinx.coroutines.launch
import app.veneer.data.MediaKind
import app.veneer.data.QuickTile
import app.veneer.system.LyricLine
import app.veneer.system.Lyrics
import app.veneer.system.MediaKinds
import app.veneer.system.TileKind
import app.veneer.system.kind
import app.veneer.ui.island.LyricsState
import app.veneer.ui.island.LyricsView
import app.veneer.ui.island.QuickPanel
import app.veneer.ui.island.QuickPanelActions
import app.veneer.ui.island.QuickPanelState
import app.veneer.ui.island.SampleCover
import app.veneer.ui.island.animationsOff
import app.veneer.ui.island.icon
import app.veneer.ui.launcher.AppIcon
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.veneer.apps.AppEntry
import app.veneer.data.IslandConfig
import app.veneer.data.LauncherState
import app.veneer.system.IslandEvent
import app.veneer.system.IslandEvents
import app.veneer.system.LockService
import app.veneer.system.NotificationDotsService
import app.veneer.ui.common.ChoiceRow
import app.veneer.ui.common.ClickRow
import app.veneer.ui.common.ColorRow
import app.veneer.ui.common.IntSliderRow
import app.veneer.ui.common.NoteText
import app.veneer.ui.common.SectionHeader
import app.veneer.ui.common.SettingCard
import app.veneer.ui.common.SwitchRow
import app.veneer.ui.island.IslandContent
import app.veneer.ui.island.IslandView
import app.veneer.veneer

private enum class Sample(val label: String) {
    Idle("Resting"), Charging("Charging"), Music("Music"), MusicOpen("Music, open"), Lyrics("Lyrics"),
    Message("Notification"), Call("Call"), Timer("Timer"), Quick("Quick actions"),
}

/** Whether Android connected Veneer to notifications after being asked to. */
private enum class Reconnect { NotNeeded, Trying, Failed }

/**
 * Settings for the island: whether it can run (and why not), its status, how it looks and what
 * opens it, with a live preview pinned at the top. Every change also shows on the real island.
 */
@Composable
fun IslandScreen(state: LauncherState, apps: List<AppEntry>, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.veneer
    val config = state.island
    fun update(transform: (IslandConfig) -> IslandConfig) = app.store.update { it.copy(island = transform(it.island)) }

    // A picture for behind the lock screen player, kept in Veneer's own storage.
    val pickLockPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) app.scope.launch {
            val name = WidgetPhotos.save(context, uri) ?: run {
                Toast.makeText(context, "Couldn't read that picture", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val old = app.store.current.island.lockPicture
            update { it.copy(lockBackground = LockBackground.Picture, lockPicture = name) }
            if (old != null && old != name) runCatching { WidgetPhotos.file(context, old).delete() }
        }
    }
    fun chooseLockPicture() = pickLockPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val separateLockWallpaper = remember {
        runCatching {
            val wallpapers = WallpaperManager.getInstance(context)
            val lock = wallpapers.getWallpaperId(WallpaperManager.FLAG_LOCK)
            lock >= 0 && lock != wallpapers.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        }.getOrDefault(false)
    }
    val windowBlur = remember { LockBackdrops.windowBlurAvailable(context) }

    // What the island needs, read again when the page comes back and every second while it's open.
    var overlay by remember { mutableStateOf(IslandRunner.canDrawOverlays(context)) }
    var access by remember { mutableStateOf(NotificationDotsService.isAllowed(context)) }
    var accessibility by remember { mutableStateOf(LockService.running) }
    var restricted by remember { mutableStateOf(LockService.restrictedSettingsAllowed(context)) }
    fun look() {
        overlay = IslandRunner.canDrawOverlays(context)
        access = NotificationDotsService.isAllowed(context)
        accessibility = LockService.running
        restricted = LockService.restrictedSettingsAllowed(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        look()
        IslandStatus.load(context)
        IslandRunner.recheck()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            look()
        }
    }
    val listening by NotificationDotsService.connected.collectAsState()
    val mode by IslandRunner.mode.collectAsState()
    val failure by IslandRunner.failure.collectAsState()
    val lastNotification by IslandStatus.lastNotification.collectAsState()
    val lastShown by IslandStatus.lastShown.collectAsState()
    // Access is on but Android hasn't connected Veneer: ask it to, and say what to do if it still doesn't.
    var reconnect by remember { mutableStateOf(Reconnect.NotNeeded) }
    LaunchedEffect(access, listening) {
        if (!access || listening) {
            reconnect = Reconnect.NotNeeded
            return@LaunchedEffect
        }
        reconnect = Reconnect.Trying
        NotificationDotsService.rebind(context)
        delay(5000)
        if (NotificationDotsService.connected.value) return@LaunchedEffect
        // Asking didn't do it: switch the listener off and on, which makes Android connect it again.
        NotificationDotsService.reconnect(context)
        delay(5000)
        if (!NotificationDotsService.connected.value) reconnect = Reconnect.Failed
    }
    val canRun = accessibility || overlay

    var sample by remember { mutableStateOf(Sample.Charging) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    var appsOpen by rememberSaveable { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    // A change jumps the preview to the sample that shows it, with a short label for what a picture can't show.
    val notes = remember { PreviewNotes() }
    val lastConfig = remember { arrayOf(config) }
    LaunchedEffect(config) {
        val old = lastConfig[0]
        lastConfig[0] = config
        if (old === config) return@LaunchedEffect
        val (jump, note) = islandChange(old, config, sample) { pkg -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }
        jump?.let { sample = it }
        note?.let { notes.show(it) }
    }
    val accent = Color(config.accent ?: state.theme.accent)
    val font = remember(state.theme.fontId) { app.fonts.family(state.theme.fontId) }
    val reduceMotion = animationsOff()
    // Apps playing something right now join the "Music or video?" list.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        runCatching {
            context.getSystemService(MediaSessionManager::class.java)
                ?.getActiveSessions(NotificationDotsService.component(context))
                ?.forEach { MediaKinds.noteApp(context, it.packageName) }
        }
    }
    fun openOverlaySettings() {
        SystemActions.open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
    }
    val askToPost = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && IslandTestNotification.send(context)) return@rememberLauncherForActivityResult
        // Without permission to post, try the island alone.
        IslandEvents.post(IslandEvent.Notification("Veneer", "Veneer", "Android didn't let Veneer post a test notification, so this one skipped notification access", null, null))
        Toast.makeText(context, "Android didn't allow the test notification. Showing it in the island directly.", Toast.LENGTH_LONG).show()
    }
    fun sendTest() {
        if (!config.enabled || !canRun) {
            Toast.makeText(context, "Turn on \"Show the island\" first", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askToPost.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!IslandTestNotification.send(context)) {
            Toast.makeText(context, "Notifications from Veneer are turned off in Android's settings", Toast.LENGTH_LONG).show()
        }
    }

    BackHandler(enabled = fullScreen) { fullScreen = false }
    Box(Modifier.fillMaxSize()) {
    SettingsPage(
        "Island", onBack, state, apps, preview = null, section = Section.Island,
        pinned = {
            IslandPreviewCard(config, accent, sample, font, reduceMotion, notes) { fullScreen = true }
        },
    ) {
        item {
            ChoiceRow(null, Sample.entries, sample, { it.label }) { sample = it }
        }
        item {
            SettingCard {
                // Never looks on when the island can't actually run.
                SwitchRow(
                    "Show the island",
                    config.enabled && canRun,
                    if (canRun) "A small pill over the front camera, on top of every app and the home screen" else "Needs \"Appear on top\" first",
                    icon = Icons.Filled.Smartphone,
                ) { on ->
                    update { it.copy(enabled = on) }
                    if (on && !canRun) openOverlaySettings()
                }
            }
        }
        if (!accessibility) {
            item {
                AboveStatusBarSetup(
                    restricted = restricted,
                    onAppInfo = { LockService.openAppInfo(context) },
                    onAccessibility = { LockService.openSettings(context) },
                )
            }
        }
        if (!canRun) {
            item {
                WarningCard(
                    "Veneer can't show the island yet",
                    "Allow \"Appear on top\" for Veneer. If Android says it's a restricted setting, open Veneer's App info, tap ⋮, then Allow restricted settings.",
                    "Allow",
                    tag = "warningOverlay",
                ) { openOverlaySettings() }
            }
        }
        failure?.let { error ->
            item {
                WarningCard(
                    "The island stopped after an error",
                    "Veneer kept running and took the island off the screen. What went wrong: $error. The full details are in Customize → Last crash.",
                    "Try again",
                    tag = "warningFailed",
                ) { IslandRunner.retry() }
            }
        }
        if (!access) {
            item {
                WarningCard(
                    "Notifications and music need notification access",
                    "Without it the island shows charging, timers and alarms only.",
                    "Allow",
                    tag = "warningAccess",
                ) { NotificationDotsService.requestAccess(context) }
            }
        } else if (reconnect == Reconnect.Failed) {
            item {
                WarningCard(
                    "Android isn't connecting Veneer to your notifications",
                    "Notification access is on, but Android hasn't connected it, and asking again didn't help. Turn Veneer's notification access off and on again.",
                    "Open settings",
                    tag = "warningReconnect",
                ) { NotificationDotsService.requestAccess(context) }
            }
        }
        item {
            StatusPanel(
                overlay = overlay,
                access = access,
                listening = listening,
                reconnecting = reconnect == Reconnect.Trying,
                running = if (!config.enabled) null else mode,
                enabled = config.enabled,
                failed = failure != null,
                lastNotification = lastNotification,
                lastShown = lastShown,
            )
        }

        item { SectionHeader("Customize: look") }
        item {
            SettingCard {
                IntSliderRow("Width", config.widthDp, 40..240, { "$it dp" }) { v -> update { it.copy(widthDp = v) } }
                IntSliderRow("Height", config.heightDp, 20..56, { "$it dp" }) { v -> update { it.copy(heightDp = v) } }
                NudgePad(config.nudgeXDp, config.nudgeYDp, onNudge = { dx, dy ->
                    update { it.copy(nudgeXDp = (it.nudgeXDp + dx).coerceIn(-200, 200), nudgeYDp = (it.nudgeYDp + dy).coerceIn(-60, 120)) }
                }, onSnap = { update { it.copy(nudgeXDp = 0, nudgeYDp = 0) } })
                IntSliderRow("Corner roundness", config.cornerPercent, 0..100, { "$it%" }) { v -> update { it.copy(cornerPercent = v) } }
                ColorRow("Color", config.background, "Black blends into the camera hole", allowAlpha = false) { c -> update { it.copy(background = c) } }
                IntSliderRow("Transparency", 100 - config.opacity, 0..90, { if (it == 0) "Solid" else "$it%" }) { v -> update { it.copy(opacity = 100 - v) } }
                ColorRow("Text and icons", config.content, allowAlpha = false) { c -> update { it.copy(content = c) } }
                ColorRow(
                    "Highlight",
                    config.accent ?: state.theme.accent,
                    if (config.accent == null) "Same as your accent color. Used for the bolt, music bars and timers." else "The bolt, music bars and timers",
                    allowAlpha = false,
                ) { c -> update { it.copy(accent = c) } }
                SwitchRow("Outline", config.outline, "A thin edge around the island") { b -> update { it.copy(outline = b) } }
                SwitchRow("Glow", config.glow, "A soft light around the island") { b -> update { it.copy(glow = b) } }
                if (config.outline || config.glow) {
                    ColorRow(
                        "Outline and glow color",
                        config.outlineColor ?: config.accent ?: state.theme.accent,
                        if (config.outlineColor == null) "Same as the highlight" else null,
                        allowAlpha = false,
                    ) { c -> update { it.copy(outlineColor = c) } }
                }
            }
        }

        item { SectionHeader("Customize: behavior") }
        item {
            SettingCard {
                Text("What opens it", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                SwitchRow("Charging", config.charging, "The battery level when you plug in") { b -> update { it.copy(charging = b) } }
                SwitchRow("Music", config.music, "The song's cover and moving bars while music plays") { b -> update { it.copy(music = b) } }
                if (config.music) {
                    Box(Modifier.testTag("musicLinger")) {
                        ChoiceRow("Keep music showing after pause", MUSIC_LINGER_CHOICES, config.musicLingerSeconds, ::lingerLabel) { v ->
                            update { it.copy(musicLingerSeconds = v) }
                        }
                    }
                }
                SwitchRow("Lyrics", config.lyrics, "Looks the song up on lrclib.net when you open lyrics") { b -> update { it.copy(lyrics = b) } }
                SwitchRow("Notifications", config.notifications, "New messages pop up for a moment. On the lock screen it only says something arrived.") { b ->
                    update { it.copy(notifications = b) }
                }
                SwitchRow("Timers and alarms", config.alarms, "A timer counting down, a ringing alarm, and a bubble for the next alarm") { b -> update { it.copy(alarms = b) } }
                SwitchRow("Calls", config.calls, "Who's calling, with Answer and Decline") { b -> update { it.copy(calls = b) } }
                IntSliderRow("Stays open for", config.popSeconds.coerceIn(2, 10), 2..10, { "$it seconds" }) { v -> update { it.copy(popSeconds = v) } }
                ChoiceRow("Tap", IslandAction.entries, config.tapAction, { it.label }) { a -> update { it.copy(tapAction = a) } }
                ChoiceRow("Long press", IslandAction.entries, config.longPressAction, { it.label }) { a -> update { it.copy(longPressAction = a) } }
                SwitchRow("Hide in full screen apps", config.hideInFullScreen, "Videos and games keep the whole screen") { b -> update { it.copy(hideInFullScreen = b) } }
            }
        }
        item {
            SettingCard {
                SwitchRow("Hide message text", config.hideMessageText, "Shows who a notification is from, not what it says") { b ->
                    update { it.copy(hideMessageText = b) }
                }
                val packages = apps.map { it.packageName }.distinct()
                val allowed = packages.count { it !in config.blockedApps }
                ClickRow(
                    "Apps allowed on the island",
                    "$allowed of ${packages.size} apps. Tap to ${if (appsOpen) "hide the list" else "pick"}.",
                    icon = Icons.Filled.Apps,
                ) { appsOpen = !appsOpen }
            }
        }
        if (appsOpen) {
            val entries = apps.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
            items(entries, key = { "allow-" + it.packageName }) { entry ->
                val pkg = entry.packageName
                ClickRow(
                    entry.label,
                    leading = { AppIcon(entry, null, 36.dp) },
                    trailing = {
                        Switch(checked = pkg !in config.blockedApps, onCheckedChange = { on ->
                            update { it.copy(blockedApps = if (on) it.blockedApps - pkg else it.blockedApps + pkg) }
                        }, modifier = Modifier.testTag("allow-$pkg"))
                    },
                ) { update { it.copy(blockedApps = if (pkg in it.blockedApps) it.blockedApps - pkg else it.blockedApps + pkg) } }
            }
        }

        item { SectionHeader("Lock screen") }
        item {
            SettingCard {
                SwitchRow(
                    "Lock screen player",
                    config.lockPlayer,
                    "While music plays, the full player is there as soon as the screen turns on. Only the music works until you unlock.",
                    icon = Icons.Filled.MusicNote,
                ) { on -> update { it.copy(lockPlayer = on) } }
                if (config.lockPlayer) {
                    ChoiceRow("Background", LockBackground.entries, config.lockBackground, { it.label }) { b ->
                        if (b == LockBackground.Picture && config.lockPicture == null) chooseLockPicture() else update { it.copy(lockBackground = b) }
                    }
                    if (config.lockBackground == LockBackground.Picture) {
                        ClickRow(
                            if (config.lockPicture == null) "Choose a picture" else "Change the picture",
                            "Shows behind the player instead of the wallpaper",
                            icon = Icons.Filled.Image,
                        ) { chooseLockPicture() }
                    }
                    Box(Modifier.testTag("lockTransparency")) {
                        FloatSliderRow("Background transparency", config.lockTransparency / 100f, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v ->
                            update { it.copy(lockTransparency = (v * 100).roundToInt().coerceIn(0, 100)) }
                        }
                    }
                    NoteText("0% is solid dark; 100% shows the ${if (config.lockBackground == LockBackground.Picture) "picture" else "wallpaper"} fully.")
                    val canBlur = config.lockBackground == LockBackground.Picture || windowBlur
                    SwitchRow(
                        "Blur",
                        config.lockBlur,
                        when {
                            config.lockBackground == LockBackground.Picture -> "Softens the picture behind the player"
                            windowBlur -> "Softens the wallpaper behind the player"
                            else -> "This phone can't blur the wallpaper right now"
                        },
                    ) { b -> update { it.copy(lockBlur = b) } }
                    if (!canBlur && config.lockBlur) {
                        NoteText("Blurring the wallpaper behind an app needs Android 12 or newer, and power saving turns it off. A picture you choose under Your picture is always blurred.")
                    }
                    if (config.lockBackground == LockBackground.Wallpaper) {
                        NoteText(
                            "Only your wallpaper shows through: the lock screen's clock, notifications and Now Bar stay hidden behind the player. " +
                                "Android lets apps show the home screen wallpaper, not a separate lock screen one" +
                                if (separateLockWallpaper) {
                                    ". Your lock screen has its own wallpaper, so to see that picture here, pick it under Your picture."
                                } else {
                                    "; if your lock screen has its own wallpaper, pick that picture under Your picture."
                                },
                        )
                    }
                }
            }
        }
        if (config.lockPlayer && !overlay && !accessibility) {
            item {
                WarningCard(
                    "The lock screen player needs a permission",
                    "To open over the lock screen on its own, Veneer needs \"Appear on top\" or its accessibility service turned on.",
                    "Allow",
                    tag = "warningLockPlayer",
                ) { openOverlaySettings() }
            }
        }
        item { SectionHeader("Music or video?") }
        item {
            SettingCard {
                NoteText("Only music changes the island; videos leave it as it is. Apps that have played something are listed here. Pick Music or Video when Automatic gets an app wrong.")
                if (config.mediaApps.isEmpty()) {
                    NoteText(
                        if (access) "Apps show up here after they play something."
                        else "Apps show up here after they play something, once Veneer has notification access.",
                    )
                }
                config.mediaApps.forEach { pkg -> MediaAppRow(pkg, apps, config.mediaKinds[pkg]) { choice -> update { it.copy(mediaKinds = if (choice == null) it.mediaKinds - pkg else it.mediaKinds + (pkg to choice)) } } }
            }
        }

        item { SectionHeader("Quick actions") }
        item {
            SettingCard {
                SwitchRow(
                    "Quick actions drop-down",
                    config.quickActions,
                    "Tap the resting island, or swipe down on it at any time, for tiles like Wi-Fi and the flashlight",
                ) { b -> update { it.copy(quickActions = b) } }
                AnimatedVisibility(config.quickActions, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column {
                        NoteText("Drag a tile by its handle to move it. Tiles with an arrow open Android's own pop-up, because Android doesn't let apps switch those settings.")
                        ReorderableTiles(
                            config.tiles,
                            onMove = { from, to -> update { it.copy(tiles = it.tiles.toMutableList().apply { add(to, removeAt(from)) }) } },
                            onRemove = { tile -> update { it.copy(tiles = it.tiles - tile) } },
                        )
                        val more = QuickTile.entries - config.tiles.toSet()
                        if (more.isNotEmpty()) {
                            Text(
                                "More tiles",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                            more.forEach { tile ->
                                ClickRow(tile.label, leading = { TileBadge(tile) }, trailing = { Icon(Icons.Filled.AddCircleOutline, "Add") }) {
                                    update { it.copy(tiles = it.tiles + tile) }
                                }
                            }
                        }
                        if (config.tiles != QuickTile.defaults) {
                            ClickRow("Back to the default tiles", icon = Icons.Filled.Restore) { update { it.copy(tiles = QuickTile.defaults) } }
                        }
                    }
                }
            }
        }

        item { SectionHeader("Try it") }
        item {
            SettingCard {
                ClickRow(
                    "Send test notification",
                    "A real notification from Veneer. The island should pop open with it within a second.",
                    icon = Icons.Filled.NotificationsActive,
                ) { sendTest() }
                ClickRow("Show charging", icon = Icons.Filled.PlayCircle) { IslandEvents.post(IslandEvent.Charging(76)) }
            }
        }
        item {
            SettingCard {
                ClickRow(
                    if (accessibility) "Showing over the status bar too" else "Also over the status bar and lock screen",
                    if (accessibility) "Veneer's accessibility service is on, so the island sits above the status bar's icons."
                    else "Optional: turn on \"Veneer\" in Accessibility. It reads nothing on your screen. If Android says it's a restricted setting, allow it in Veneer's App info first.",
                    icon = Icons.Filled.Accessibility,
                ) { LockService.openSettings(context) }
            }
        }
        item {
            SettingCard {
                ClickRow("Reset to defaults", "The island's look and behavior go back to how they started", icon = Icons.Filled.Restore) { confirmReset = true }
            }
        }
    }
    if (fullScreen) {
        // The island at its real size and place at the top of a pretend screen, until it's tapped again.
        StatusBarHidden()
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF3A3A44), Color(0xFF16161C))))
                .clickable(remember { MutableInteractionSource() }, indication = null) { fullScreen = false }
                .testTag("islandFull"),
        ) {
            IslandStage(config, accent, sample, font, reduceMotion)
            Text(
                "Tap anywhere to go back",
                color = Color.White.copy(alpha = 0.8f),
                style = TextStyle(fontSize = 14.sp),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp),
            )
        }
    }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset the island?") },
            text = { Text("Its size, place, colors and what opens it go back to how they started. It stays on, and your tiles and music-or-video choices stay.") },
            confirmButton = {
                TextButton(onClick = {
                    update { it.resetLookAndBehavior() }
                    confirmReset = false
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** The preview pinned at the top: a pretend status bar with the island in its place. Tall samples shrink to fit. */
@Composable
private fun IslandPreviewCard(
    config: IslandConfig,
    accent: Color,
    sample: Sample,
    font: FontFamily,
    reduceMotion: Boolean,
    notes: PreviewNotes,
    onOpen: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A3A44), Color(0xFF16161C))))
            .heightIn(min = 150.dp)
            .testTag("islandPreview"),
    ) {
        FitInside(maxHeight = 230.dp) { IslandStage(config, accent, sample, font, reduceMotion) }
        // Tapping the preview shows it full screen; nothing inside it reacts on its own.
        Box(
            Modifier
                .matchParentSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
                .semantics {
                    contentDescription = "Island preview. Tap to see it full screen"
                    role = Role.Button
                },
        )
        if (!config.enabled && notes.note == null) {
            Text(
                "The island is off",
                color = Color.White,
                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("islandOff"),
            )
        }
        NoteView(notes, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Lays [content] out at its full height and shrinks it, from the top, when it's taller than [maxHeight]. */
@Composable
private fun FitInside(maxHeight: Dp, content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val limit = maxHeight.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)) }
        val tallest = placeables.maxOfOrNull { it.height } ?: 0
        val scale = if (tallest > limit) limit.toFloat() / tallest else 1f
        val width = constraints.maxWidth
        layout(width, (tallest * scale).roundToInt()) {
            placeables.forEach { p ->
                p.placeWithLayer((width - p.width) / 2, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
            }
        }
    }
}

/** One line of the Status panel: what, how it is, and a green tick or red cross when that matters. */
@Composable
private fun StatusLine(label: String, value: String, ok: Boolean?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp).testTag("status-$label"), verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (ok) {
            true -> Icons.Filled.CheckCircle to Color(0xFF22A55A)
            false -> Icons.Filled.Cancel to Color(0xFFE5484D)
            null -> Icons.Filled.Info to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 190.dp))
    }
}

/** "Messages at 10:42, 3 min ago" */
private fun stamp(context: android.content.Context, s: IslandStatus.Stamp): String {
    val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(s.at))
    val now = System.currentTimeMillis()
    val ago = if (now - s.at in 0 until 60_000) "just now"
    else android.text.format.DateUtils.getRelativeTimeSpanString(s.at, now, android.text.format.DateUtils.MINUTE_IN_MILLIS)
    return "${s.what} at $time, $ago"
}

/** Whether each thing the island needs is in place, so a problem can be found on the phone itself. */
@Composable
private fun StatusPanel(
    overlay: Boolean,
    access: Boolean,
    listening: Boolean,
    reconnecting: Boolean,
    running: IslandMode?,
    enabled: Boolean,
    failed: Boolean,
    lastNotification: IslandStatus.Stamp?,
    lastShown: IslandStatus.Stamp?,
) {
    val context = LocalContext.current
    SettingCard(Modifier.testTag("statusPanel")) {
        Text("Status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
        StatusLine("Appear on top permission", if (overlay) "Granted" else "Not granted", overlay)
        StatusLine(
            "Above the status bar",
            if (running == IslandMode.AboveStatusBar) "Yes" else "No, turn on Veneer in Accessibility",
            running == IslandMode.AboveStatusBar,
        )
        StatusLine("Notification access", if (access) "Granted" else "Not granted", access)
        StatusLine(
            "Notification listener connected",
            when {
                listening -> "Yes"
                reconnecting -> "No, reconnecting..."
                else -> "No"
            },
            listening,
        )
        StatusLine(
            "Island service running",
            when {
                running != null -> "Yes, ${running.label}"
                failed -> "No, it stopped after an error"
                !enabled -> "No, the island is off"
                else -> "No"
            },
            running != null,
        )
        StatusLine("Last notification received", lastNotification?.let { stamp(context, it) } ?: "None yet", null)
        StatusLine("Last time the island was shown", lastShown?.let { stamp(context, it) } ?: "Never", null)
        Spacer(Modifier.height(6.dp))
    }
}

/**
 * Walks through turning on Veneer's accessibility service, the only way Android lets an app draw
 * above the status bar: Samsung's status bar otherwise covers the island and takes its taps.
 */
@Composable
private fun AboveStatusBarSetup(restricted: Boolean?, onAppInfo: () -> Unit, onAccessibility: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(16.dp)
            .testTag("setupAboveStatusBar"),
    ) {
        val on = MaterialTheme.colorScheme.onSecondaryContainer
        Text("Put the island above the status bar", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = on)
        Spacer(Modifier.height(6.dp))
        Text(
            "Samsung draws its status bar on top of other apps' windows, so it covers the island and takes your taps. " +
                "Android lets only accessibility services draw above it, so turn on Veneer's. It reads nothing on your screen.",
            style = MaterialTheme.typography.bodyMedium,
            color = on,
        )
        if (Build.VERSION.SDK_INT >= 33) {
            SetupStep(
                1, "Allow restricted settings",
                if (restricted == true) "Done." else "Android blocks accessibility for apps installed from a file. Open App info, tap ⋮ at the top right, " +
                    "then Allow restricted settings, and confirm with your PIN or fingerprint.",
                done = restricted == true,
                button = "Open App info",
                tag = "stepRestricted",
                onClick = onAppInfo,
            )
        }
        SetupStep(
            if (Build.VERSION.SDK_INT >= 33) 2 else 1, "Turn on Veneer in Accessibility",
            "Open Installed apps, tap Veneer, turn it on and tap Allow. The island moves above the status bar right away.",
            done = false,
            button = "Open Accessibility",
            tag = "stepAccessibility",
            onClick = onAccessibility,
        )
    }
}

@Composable
private fun SetupStep(number: Int, title: String, text: String, done: Boolean, button: String, tag: String, onClick: () -> Unit) {
    val on = MaterialTheme.colorScheme.onSecondaryContainer
    Column(Modifier.padding(top = 12.dp).testTag(tag)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(if (done) Color(0xFF22A55A) else on.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                if (done) Icon(Icons.Filled.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(16.dp))
                else Text("$number", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = on)
            }
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = on)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = on, modifier = Modifier.padding(start = 34.dp, top = 2.dp))
        if (!done) {
            Button(onClick = onClick, modifier = Modifier.padding(start = 34.dp, top = 6.dp)) { Text(button) }
        }
    }
}

/** A problem that stops something working, with the button that fixes it. */
@Composable
private fun WarningCard(title: String, text: String, button: String, tag: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(16.dp)
            .testTag(tag),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
        }
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onClick) { Text(button) }
    }
}

/**
 * Moves the island a little at a time so it lines up with the camera on any phone. Holding an
 * arrow keeps moving it. "Snap to camera" puts it back in the middle of the camera.
 */
@Composable
private fun NudgePad(x: Int, y: Int, onNudge: (Int, Int) -> Unit, onSnap: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Position", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (x == 0 && y == 0) "On the middle of the front camera" else "Moved ${describeNudge(x, y)} from the camera",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("nudgeText"),
                )
            }
            TextButton(onClick = onSnap, enabled = x != 0 || y != 0) { Text("Snap to camera") }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            RepeatButton(Icons.Filled.KeyboardArrowLeft, "Move left") { onNudge(-1, 0) }
            RepeatButton(Icons.Filled.KeyboardArrowUp, "Move up") { onNudge(0, -1) }
            RepeatButton(Icons.Filled.KeyboardArrowDown, "Move down") { onNudge(0, 1) }
            RepeatButton(Icons.Filled.KeyboardArrowRight, "Move right") { onNudge(1, 0) }
        }
    }
}

internal fun describeNudge(x: Int, y: Int): String = listOfNotNull(
    if (x < 0) "${-x} dp left" else if (x > 0) "$x dp right" else null,
    if (y < 0) "${-y} dp up" else if (y > 0) "$y dp down" else null,
).joinToString(" and ")

/** A round button that acts once when tapped, and over and over while held. */
@Composable
private fun RepeatButton(icon: ImageVector, label: String, action: () -> Unit) {
    val latest by rememberUpdatedState(action)
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    latest()
                    // Held: keep going, faster after a moment.
                    var wait = 400L
                    while (true) {
                        val up = withTimeoutOrNull(wait) { waitForUpOrCancellation() }
                        if (up != null) break
                        latest()
                        wait = 70L
                    }
                }
            }
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .testTag(label),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
}

/** A pretend status bar with the island in its place over the camera, showing [sample]. */
@Composable
private fun IslandStage(config: IslandConfig, accent: Color, sample: Sample, font: FontFamily, reduceMotion: Boolean) {
    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        val bar = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp)) {
            Text("9:41", style = bar)
            Spacer(Modifier.weight(1f))
            Text("5G  100", style = bar)
        }
        // The camera the island sits on, so moving it shows against something.
        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(Color(0xFF0B0B0F)).testTag("pretendCamera"))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset(x = config.nudgeXDp.dp, y = config.nudgeYDp.dp)
                // While the island is off it's only a faint outline of what it would look like.
                .graphicsLayer { alpha = if (config.enabled) 1f else 0.4f },
            contentAlignment = Alignment.TopCenter,
        ) {
            IslandView(
                config, accent, sampleContent(sample, config),
                alarm = if (config.alarms) "7:00 AM" else null,
                modifier = Modifier.padding(top = (10.dp - glowRoom(config)).coerceAtLeast(0.dp)),
                font = font,
                reduceMotion = reduceMotion,
                panel = if (sample == Sample.Quick && config.quickActions) {
                    { QuickPanel(config, accent, sampleQuickState(config), QuickPanelActions(), reduceMotion = reduceMotion, font = font) }
                } else null,
            )
        }
    }
}

/** Lines made up for the preview; real lyrics come from lrclib.net on the phone. */
private val sampleLyrics = Lyrics(
    listOf(
        LyricLine(0, "These lines are made up for the preview"),
        LyricLine(4_000, "Your song's own lyrics show here"),
        LyricLine(8_000, "The line being sung lights up"),
        LyricLine(12_000, "and stays in the middle as it plays"),
        LyricLine(16_000, "Tap a line to jump the song there"),
    ),
    synced = true,
)

/** The island in each sample, as it would really look with these settings: a part that's off doesn't open it. */
private fun sampleContent(sample: Sample, config: IslandConfig): IslandContent {
    val lyricsButton = if (config.lyrics) LyricsView(false, LyricsState.Loading, 0L) else null
    fun song(open: Boolean, lyrics: LyricsView?) =
        IslandContent.Music("Late Night Drive", "Your music shows here", SampleCover.image, playing = true, open = open, lyrics = lyrics)
    val noButtons = listOf(IslandButtonView("Decline") {}, IslandButtonView("Answer") {})
    return when (sample) {
        Sample.Idle, Sample.Quick -> IslandContent.Idle
        Sample.Charging -> if (config.charging) IslandContent.Charging(76) else IslandContent.Idle
        Sample.Music -> if (config.music) song(open = false, lyrics = null) else IslandContent.Idle
        Sample.MusicOpen -> if (config.music) song(open = true, lyrics = lyricsButton) else IslandContent.Idle
        Sample.Lyrics -> when {
            !config.music -> IslandContent.Idle
            config.lyrics -> song(open = true, lyrics = LyricsView(open = true, state = LyricsState.Found(sampleLyrics), positionMs = 8_500))
            else -> song(open = true, lyrics = null)
        }
        Sample.Message -> if (config.notifications) {
            IslandContent.Notification("Messages", "Sam", if (config.hideMessageText) "New message" else "On my way, see you in 10!", null)
        } else IslandContent.Idle
        Sample.Call -> if (config.calls) IslandContent.Call("Sam", true, null, null, noButtons) else IslandContent.Idle
        Sample.Timer -> if (config.alarms) IslandContent.Timer("Pasta", System.currentTimeMillis() + 4 * 60_000L + 32_000, emptyList()) else IslandContent.Idle
    }
}

/**
 * Which sample shows a change on the Island page, and a short label for what a still picture
 * can't show (something turned off, how long pop-ups stay, music or video, taps).
 */
private fun islandChange(old: IslandConfig, new: IslandConfig, current: Sample, appName: (String) -> String): Pair<Sample?, PreviewNote?> {
    fun off(title: String, text: String) = PreviewNote(title, text, Icons.Filled.Smartphone)
    return when {
        new.enabled != old.enabled -> null to if (new.enabled) null else off("Island", "Off: it won't show over your apps")
        new.charging != old.charging -> Sample.Charging to if (new.charging) null else off("Charging", "Off: plugging in leaves the island as it is")
        new.music != old.music -> Sample.Music to if (new.music) null else off("Music", "Off: songs leave the island as it is")
        new.lyrics != old.lyrics -> (if (new.lyrics) Sample.Lyrics else Sample.MusicOpen) to null
        new.notifications != old.notifications -> Sample.Message to if (new.notifications) null else off("Notifications", "Off: new messages leave the island as it is")
        new.hideMessageText != old.hideMessageText -> Sample.Message to null
        new.blockedApps != old.blockedApps -> {
            val pkg = (new.blockedApps + old.blockedApps).first { (it in new.blockedApps) != (it in old.blockedApps) }
            Sample.Message to PreviewNote(appName(pkg), if (pkg in new.blockedApps) "Its notifications stay off the island" else "Its notifications show on the island", Icons.Filled.Notifications)
        }
        new.alarms != old.alarms -> Sample.Timer to if (new.alarms) null else off("Timers and alarms", "Off: no timers, ringing alarms or alarm bubble")
        new.calls != old.calls -> Sample.Call to if (new.calls) null else off("Calls", "Off: calls leave the island as it is")
        new.popSeconds != old.popSeconds -> Sample.Message to PreviewNote("Pop-ups", "Stay open for ${new.popSeconds} seconds", Icons.Filled.Timer)
        new.musicLingerSeconds != old.musicLingerSeconds ->
            Sample.Music to PreviewNote("After a pause", "The music island stays for ${lingerLabel(new.musicLingerSeconds)}, then shrinks", Icons.Filled.Timer)
        new.tapAction != old.tapAction -> null to PreviewNote("Tap", new.tapAction.label, Icons.Filled.TouchApp)
        new.longPressAction != old.longPressAction -> null to PreviewNote("Long press", new.longPressAction.label, Icons.Filled.TouchApp)
        new.hideInFullScreen != old.hideInFullScreen -> null to PreviewNote(
            "Full screen apps",
            if (new.hideInFullScreen) "The island hides while a video or game is full screen" else "The island stays on top of full screen apps too",
            Icons.Filled.Fullscreen,
        )
        new.mediaKinds != old.mediaKinds -> {
            val pkg = (new.mediaKinds.keys + old.mediaKinds.keys).first { new.mediaKinds[it] != old.mediaKinds[it] }
            val kind = new.mediaKinds[pkg]
            val text = when (kind) {
                MediaKind.Music -> "Music: changes the island"
                MediaKind.Video -> "Video: leaves the island as it is"
                null -> "Automatic: ${if (MediaKinds.decide(pkg, null, null, 0, null, false).kind == MediaKind.Music) "music" else "decided by what plays"}"
            }
            (if (kind == MediaKind.Video) Sample.Idle else Sample.Music) to PreviewNote(appName(pkg), text, Icons.Filled.MusicNote)
        }
        new.quickActions != old.quickActions || new.tiles != old.tiles ->
            Sample.Quick to if (new.quickActions) null else off("Quick actions", "Off: tapping the resting island does nothing")
        // The highlight shows on the charging bolt, text on the battery level, and the size on the resting pill.
        new.accent != old.accent && !new.outline && current in setOf(Sample.Idle, Sample.Message, Sample.Quick) -> Sample.Charging to null
        new.content != old.content && current == Sample.Idle -> Sample.Charging to null
        (new.widthDp != old.widthDp || new.heightDp != old.heightDp || new.nudgeXDp != old.nudgeXDp || new.nudgeYDp != old.nudgeYDp) &&
            current !in setOf(Sample.Idle, Sample.Quick) -> Sample.Idle to null
        else -> null to null
    }
}

private fun sampleQuickState(config: IslandConfig) = QuickPanelState(
    tiles = config.tiles,
    on = config.tiles.associateWith { tile ->
        when (tile.kind) {
            TileKind.Action -> null
            else -> tile in setOf(QuickTile.Wifi, QuickTile.Bluetooth, QuickTile.AutoRotate, QuickTile.Location, QuickTile.MobileData)
        }
    },
    brightness = 0.6f,
    autoBrightness = true,
    volume = 0.4f,
)

/** A tile's icon in a small circle, as it looks in the drop-down. */
@Composable
private fun TileBadge(tile: QuickTile) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(tile.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp)) }
}

/** One app in the "Music or video?" list, with Automatic / Music / Video. */
@Composable
private fun MediaAppRow(pkg: String, apps: List<AppEntry>, choice: MediaKind?, onChoose: (MediaKind?) -> Unit) {
    val context = LocalContext.current
    val entry = remember(apps, pkg) { apps.firstOrNull { it.packageName == pkg } }
    val label = remember(entry, pkg) {
        entry?.label ?: MediaKinds.musicApps[pkg] ?: MediaKinds.videoApps[pkg]
            ?: runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            ?: pkg
    }
    val automatic = remember(pkg) { MediaKinds.automatic(context, pkg) }
    Column(Modifier.padding(top = 6.dp).testTag("media-$pkg")) {
        ClickRow(
            label,
            if (choice == null) automatic else "Your choice: ${choice.label.lowercase()}",
            leading = { if (entry != null) AppIcon(entry, null, 36.dp) else Icon(Icons.Filled.PlayCircle, null) },
        ) {}
        ChoiceRow(null, listOf<MediaKind?>(null, MediaKind.Music, MediaKind.Video), choice, { it?.label ?: "Automatic" }, onChoose)
    }
}

/**
 * The chosen tiles in order. Drag a tile by its handle to move it: the others slide out of the way,
 * and the tile lands where it's let go.
 */
@Composable
private fun ReorderableTiles(tiles: List<QuickTile>, onMove: (Int, Int) -> Unit, onRemove: (QuickTile) -> Unit) {
    val rowHeight = 52.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    var dragging by remember { mutableStateOf<QuickTile?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val from = dragging?.let { tiles.indexOf(it) } ?: -1
    val to = if (from < 0) -1 else (from + (offset / rowPx).roundToInt()).coerceIn(0, tiles.lastIndex)
    Column(Modifier.fillMaxWidth().testTag("tileOrder")) {
        tiles.forEachIndexed { index, tile ->
            val isDragged = tile == dragging
            val shift = when {
                from < 0 || isDragged -> 0f
                index in (from + 1)..to -> -rowPx
                index in to until from -> rowPx
                else -> 0f
            }
            val slide by animateFloatAsState(shift, label = "tileShift")
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragged) offset else slide
                        shadowElevation = if (isDragged) 8.dp.toPx() else 0f
                    }
                    .background(if (isDragged) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .testTag("tileRow-${tile.name}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .pointerInput(tiles) {
                            detectDragGestures(
                                onDragStart = {
                                    dragging = tile
                                    offset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                },
                                onDragEnd = {
                                    val f = tiles.indexOf(tile)
                                    val t = (f + (offset / rowPx).roundToInt()).coerceIn(0, tiles.lastIndex)
                                    dragging = null
                                    offset = 0f
                                    if (f != t) onMove(f, t)
                                },
                                onDragCancel = {
                                    dragging = null
                                    offset = 0f
                                },
                            )
                        }
                        .testTag("drag-${tile.name}"),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.DragHandle, contentDescription = "Drag ${tile.label} to move it") }
                TileBadge(tile)
                Spacer(Modifier.width(12.dp))
                Text(tile.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { onRemove(tile) }) { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Remove ${tile.label}") }
            }
        }
    }
}

/** "30 seconds", "1:30", "3 minutes", "5 minutes". */
internal fun lingerLabel(seconds: Int): String = when {
    seconds < 60 -> "$seconds seconds"
    seconds % 60 == 0 -> if (seconds == 60) "1 minute" else "${seconds / 60} minutes"
    else -> "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
