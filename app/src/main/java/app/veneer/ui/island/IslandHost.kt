package app.veneer.ui.island

import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import app.veneer.data.MediaKind
import app.veneer.data.QuickTile
import app.veneer.system.IslandPanel
import app.veneer.system.LyricsResult
import app.veneer.system.QuickActions
import app.veneer.system.TileKind
import app.veneer.system.TileOutcome
import app.veneer.system.kind
import kotlinx.coroutines.launch
import app.veneer.system.SystemActions
import app.veneer.system.Ongoing
import app.veneer.system.IslandStatus
import app.veneer.system.IslandRunner
import app.veneer.system.LockPlayer
import app.veneer.system.IslandOngoing
import app.veneer.system.IslandEdge
import app.veneer.system.IslandButton
import app.veneer.data.IslandAction
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.rememberUpdatedState
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.veneer.system.IslandEvent
import app.veneer.system.IslandEvents
import app.veneer.system.NotificationDotsService
import app.veneer.ui.launcher.rememberNowPlaying
import app.veneer.veneer
import kotlinx.coroutines.delay
import java.util.Date

/** A pop-up the island shows for a few seconds. */
private sealed class Pop {
    data class Charging(val percent: Int) : Pop()
    data class Note(
        val app: String,
        val title: String,
        val text: String,
        val icon: ImageBitmap?,
        val open: PendingIntent?,
        val key: String?,
        val autoCancel: Boolean,
    ) : Pop()
}

/** "40 min" or "1 h 5 min" until the battery is full, when Android knows. */
private fun fullIn(context: Context): String? {
    if (Build.VERSION.SDK_INT < 28) return null
    val ms = runCatching { context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() }.getOrNull() ?: return null
    if (ms <= 0) return null
    val minutes = (ms / 60_000).coerceAtLeast(1)
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}

/**
 * The live island in its window: picks what to show from calls, alarms, notifications, charging,
 * timers and music, runs the quick actions drop-down, and looks up lyrics when they're opened.
 */
@Composable
fun IslandHost() {
    val context = LocalContext.current
    val app = context.veneer
    val state by app.store.state.collectAsState()
    val config = state.island
    val latestConfig by rememberUpdatedState(config)
    val accent = Color(config.accent ?: state.theme.accent)
    val font = remember(state.theme.fontId) { app.fonts.family(state.theme.fontId) }
    val layout by IslandRunner.layout.collectAsState()
    val fullScreen by IslandRunner.fullScreen.collectAsState()
    val sideways = layout.edge == IslandEdge.Left || layout.edge == IslandEdge.Right
    val reduceMotion = animationsOff()
    val scope = rememberCoroutineScope()

    var pop by remember { mutableStateOf<Pop?>(null) }
    // Expanded by a long press (or a tap, if that's what it's set to); stays until tapped or tapped outside.
    var expanded by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // Music needs notification access, and it can be granted while the island is already running.
    val listening by NotificationDotsService.connected.collectAsState()
    val nowPlaying by rememberNowPlaying(config.music && listening)
    val alarm by rememberNextAlarm(config.alarms)
    val ongoingItems by IslandOngoing.items.collectAsState()
    val ongoing = IslandOngoing.mostImportant(
        ongoingItems.values.filter { if (it is Ongoing.Call) config.calls else config.alarms },
    )

    LaunchedEffect(Unit) {
        IslandEvents.events.collect { e ->
            pop = when (e) {
                is IslandEvent.Charging -> Pop.Charging(e.percent)
                is IslandEvent.Notification -> Pop.Note(e.app, e.title, e.text, e.icon?.asImageBitmap(), e.open, e.key, e.autoCancel)
            }
            expanded = false
            open = false
        }
    }
    LaunchedEffect(pop, expanded) {
        if (pop != null && !expanded) {
            delay(latestConfig.popSeconds.coerceIn(2, 10) * 1000L)
            pop = null
        }
    }
    // A tap anywhere else folds the island back to its pill.
    LaunchedEffect(Unit) {
        IslandPanel.outside.collect {
            expanded = false
            open = false
        }
    }
    // Plugging in pops the island open with the battery level.
    DisposableEffect(config.charging) {
        if (!config.charging) return@DisposableEffect onDispose { }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val battery = ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = (battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
                if (level >= 0) IslandEvents.post(IslandEvent.Charging(level * 100 / scale))
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_POWER_CONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // Only music changes the island; a video leaves it as it is. Paused, the music island stays for a
    // while (Customize → Island), still, then goes back to resting; the open card stays while it's open.
    val np = nowPlaying
    val lingering = rememberMusicLinger(
        paused = np != null && np.kind == MediaKind.Music && !np.playing,
        song = np?.packageName,
        seconds = config.musicLingerSeconds,
    )
    val music = np?.takeIf { showsMusic(it.kind, it.playing, open, lingering) }
    LaunchedEffect(music == null) { if (music == null) open = false }

    // Lyrics: looked up only when opened, and they follow the song's position while it plays.
    var lyricsOpen by remember { mutableStateOf(false) }
    var lyricsState by remember { mutableStateOf<LyricsState>(LyricsState.Loading) }
    var positionMs by remember { mutableLongStateOf(0L) }
    val song = music?.let { listOf(it.packageName, it.title, it.artist, it.album, it.durationMs) }
    LaunchedEffect(open) { if (!open) lyricsOpen = false }
    LaunchedEffect(lyricsOpen, song) {
        val np = music
        if (!lyricsOpen || np == null) return@LaunchedEffect
        lyricsState = LyricsState.Loading
        lyricsState = when (val r = app.lyrics.lookup(np.title, np.artist, np.album, np.durationMs)) {
            is LyricsResult.Found -> LyricsState.Found(r.lyrics)
            LyricsResult.NotFound -> LyricsState.NotFound
            LyricsResult.Offline -> LyricsState.Offline
        }
    }
    val controller = music?.controller
    // Where the song is, for the open card's progress bar and the lyrics, kept up to date while either shows.
    LaunchedEffect(open, lyricsOpen, controller) {
        if (controller == null) return@LaunchedEffect
        while (open || lyricsOpen) {
            positionMs = currentPosition(controller)
            delay(if (lyricsOpen) 200 else 500)
        }
    }

    // The quick actions drop-down.
    val quick = remember(context) { QuickActions(context) }
    DisposableEffect(quick) {
        quick.start()
        onDispose { quick.stop() }
    }
    // The open music card's quick settings: their real state, kept up to date while the card is open.
    // While the phone is locked they're hidden, so nothing but the music can be changed without unlocking.
    val locked by LockPlayer.locked.collectAsState()
    val lockPlayerShowing by LockPlayer.showing.collectAsState()
    var cardTileState by remember { mutableStateOf<Map<QuickTile, Boolean?>>(emptyMap()) }
    var cardMessage by remember { mutableStateOf<PanelMessage?>(null) }
    LaunchedEffect(open, locked) {
        if (!open || locked) {
            cardMessage = null
            return@LaunchedEffect
        }
        while (true) {
            cardTileState = CARD_TILES.associateWith { quick.isOn(it) }
            delay(1000)
        }
    }
    fun cardTile(tile: QuickTile) {
        when (val outcome = quick.tap(tile)) {
            TileOutcome.Done -> cardTileState = cardTileState + (tile to quick.isOn(tile))
            // Android's own panel opened for it: fold the card away so it's in view.
            TileOutcome.Opened -> open = false
            is TileOutcome.NeedsPermission -> cardMessage = PanelMessage(outcome.text, "Allow") {
                runCatching { context.startActivity(Intent(outcome.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                open = false
            }
            is TileOutcome.Failed -> cardMessage = PanelMessage(outcome.text)
        }
    }

    val panelOpen by IslandPanel.open.collectAsState()
    val panelShown = panelOpen && config.quickActions
    var panelState by remember { mutableStateOf(QuickPanelState(config.tiles, emptyMap(), 0.5f, false, 0.5f)) }
    var message by remember { mutableStateOf<PanelMessage?>(null) }
    fun read() = QuickPanelState(config.tiles, config.tiles.associateWith { quick.isOn(it) }, quick.brightness(), quick.autoBrightness(), quick.volume())
    LaunchedEffect(config.quickActions) { if (!config.quickActions) IslandPanel.close() }
    LaunchedEffect(panelShown, config.tiles) {
        if (!panelShown) {
            message = null
            return@LaunchedEffect
        }
        // Every tile shows the setting's real state, kept up to date while the drop-down is open.
        while (true) {
            panelState = read()
            delay(700)
        }
    }
    fun handle(outcome: TileOutcome) {
        when (outcome) {
            TileOutcome.Done -> panelState = read()
            TileOutcome.Opened -> IslandPanel.close()
            is TileOutcome.NeedsPermission -> message = PanelMessage(outcome.text, "Allow") {
                runCatching { context.startActivity(Intent(outcome.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Toast.makeText(context, "Android couldn't open that settings page.", Toast.LENGTH_LONG).show() }
                IslandPanel.close()
            }
            is TileOutcome.Failed -> message = PanelMessage(outcome.text)
        }
    }
    val actions = QuickPanelActions(
        onTile = { tile ->
            if (tile.kind == TileKind.Action) {
                // Fold the drop-down away first so it isn't in the screenshot or behind the power menu.
                IslandPanel.close()
                scope.launch {
                    delay(if (reduceMotion) 80 else if (tile == QuickTile.Screenshot) 450 else 150)
                    val outcome = quick.tap(tile)
                    if (outcome is TileOutcome.Failed) Toast.makeText(context, outcome.text, Toast.LENGTH_LONG).show()
                }
            } else {
                handle(quick.tap(tile))
            }
        },
        onBrightness = { v ->
            val outcome = quick.setBrightness(v)
            if (outcome == TileOutcome.Done) panelState = panelState.copy(brightness = v, autoBrightness = false) else handle(outcome)
        },
        onAutoBrightness = { handle(quick.setAutoBrightness(!panelState.autoBrightness)) },
        onVolume = { v ->
            val outcome = quick.setVolume(v)
            if (outcome == TileOutcome.Done) panelState = panelState.copy(volume = v) else handle(outcome)
        },
        onClose = { IslandPanel.close() },
    )

    fun buttons(list: List<IslandButton>) = list.map { b -> IslandButtonView(b.label) { send(context, b.intent) } }
    val p = pop
    val content: IslandContent? = when {
        // Full screen apps keep the whole screen, if that's what you chose.
        config.hideInFullScreen && fullScreen -> null
        // The lock screen player is showing the music already.
        lockPlayerShowing -> null
        ongoing is Ongoing.Call && ongoing.incoming -> IslandContent.Call(ongoing.name, true, null, ongoing.icon?.asImageBitmap(), buttons(ongoing.buttons))
        ongoing is Ongoing.Alarm -> IslandContent.Alarm(ongoing.title, ongoing.text, buttons(ongoing.buttons))
        p is Pop.Note -> IslandContent.Notification(p.app, p.title, p.text, p.icon, p.open, expanded)
        p is Pop.Charging -> IslandContent.Charging(p.percent, expanded, if (expanded) fullIn(context) else null)
        ongoing is Ongoing.Call -> IslandContent.Call(ongoing.name, false, ongoing.since, ongoing.icon?.asImageBitmap(), buttons(ongoing.buttons), expanded)
        ongoing is Ongoing.Timer -> IslandContent.Timer(ongoing.title, ongoing.endsAt, buttons(ongoing.buttons), expanded)
        music != null -> IslandContent.Music(
            music.title, music.artist, music.art, music.playing, open,
            MusicControls(
                previous = { music.controller.transportControls.skipToPrevious() },
                playPause = { if (music.playing) music.controller.transportControls.pause() else music.controller.transportControls.play() },
                next = { music.controller.transportControls.skipToNext() },
                openApp = { music.controller.sessionActivity?.let { send(context, it) } },
                toggleLyrics = { lyricsOpen = !lyricsOpen },
                seekTo = { ms ->
                    music.controller.transportControls.seekTo(ms)
                    positionMs = ms
                },
            ),
            // Lyrics are for music only; videos never get here.
            lyrics = if (lyricsAllowed(config.lyrics, music.kind)) LyricsView(lyricsOpen, lyricsState, positionMs) else null,
            positionMs = positionMs,
            durationMs = music.durationMs,
            tiles = if (locked) null else CARD_TILES.map { t -> IslandTile(t, cardTileState[t]) { cardTile(t) } },
            message = cardMessage,
        )
        // Always there: the resting pill over the camera.
        else -> IslandContent.Idle
    }

    // For the Status panel: the last time the island opened for something.
    val shownFor = when (content) {
        is IslandContent.Notification -> "Notification from ${content.app}"
        is IslandContent.Charging -> "Charging"
        is IslandContent.Music -> "Music"
        is IslandContent.Call -> "Call"
        is IslandContent.Timer -> "Timer"
        is IslandContent.Alarm -> "Alarm"
        IslandContent.Idle, null -> null
    }
    LaunchedEffect(shownFor, (p as? Pop.Note)?.key, (p as? Pop.Note)?.title) { shownFor?.let { IslandStatus.shown(context, it) } }

    fun expand() {
        when (content) {
            is IslandContent.Music -> open = !open
            IslandContent.Idle -> if (config.quickActions) IslandPanel.open.value = !panelOpen
            is IslandContent.Alarm, null -> Unit
            else -> expanded = !expanded
        }
    }
    fun openApp() {
        when (val c = content) {
            is IslandContent.Notification -> {
                val note = p as? Pop.Note
                c.open?.let { send(context, it) }
                // Opened from the island the way it would be from the shade: cleared if it asks to be.
                if (note?.autoCancel == true) note.key?.let { NotificationDotsService.cancel(it) }
                pop = null
                expanded = false
            }
            is IslandContent.Charging -> {
                SystemActions.openBatterySettings(context)
                pop = null
            }
            is IslandContent.Music -> music?.controller?.sessionActivity?.let { send(context, it) }
            is IslandContent.Call, is IslandContent.Timer, is IslandContent.Alarm -> ongoing?.open?.let { send(context, it) }
            // Nothing to open while resting: the quick actions instead.
            IslandContent.Idle -> expand()
            null -> Unit
        }
    }
    fun perform(action: IslandAction) {
        when (action) {
            IslandAction.OpenApp -> openApp()
            IslandAction.Expand -> expand()
            IslandAction.Nothing -> Unit
        }
    }
    // Nothing showing (a full screen app, if that's what you chose): no tap stops at the island's window.
    if (content == null) SideEffect { IslandRunner.touchArea.value = emptyList() }
    IslandView(
        config, accent, content, alarm,
        font = font,
        reduceMotion = reduceMotion,
        layout = layout,
        panel = if (panelShown) {
            { QuickPanel(config, accent, panelState.copy(message = message), actions, reduceMotion = reduceMotion, font = font) }
        } else null,
        onTap = {
            when {
                // A tap on something expanded folds it back first.
                (expanded || open) && content !is IslandContent.Idle -> {
                    expanded = false
                    open = false
                }
                // While music plays, a tap opens the full controls (the card can open the app from its cover).
                content is IslandContent.Music && config.tapAction != IslandAction.Nothing -> open = true
                else -> perform(config.tapAction)
            }
        },
        onSwipeUp = {
            expanded = false
            open = false
            IslandPanel.close()
        },
        onLongPress = { perform(config.longPressAction) },
        // A swipe down opens the quick actions from any state, even during music or charging.
        onSwipeDown = { if (config.quickActions && !sideways) IslandPanel.open.value = true },
        onTouchArea = { IslandRunner.touchArea.value = it },
    )
}

/** The quick settings in the open music card. */
private val CARD_TILES = listOf(QuickTile.Wifi, QuickTile.Bluetooth, QuickTile.Flashlight, QuickTile.DoNotDisturb)

/**
 * Only music changes the island; a video leaves it as it is. Paused, it stays while [lingering]
 * (for a while after the pause) and while its card is open.
 */
internal fun showsMusic(kind: MediaKind, playing: Boolean, cardOpen: Boolean, lingering: Boolean = false): Boolean =
    kind == MediaKind.Music && (playing || cardOpen || lingering)

/**
 * True for [seconds] after the music pauses, so the music island stays (with the cover and bars
 * still) for that long before going back to resting. Playing again before then picks right back up,
 * and the next pause starts the time again.
 */
@Composable
internal fun rememberMusicLinger(paused: Boolean, song: String?, seconds: Int): Boolean {
    // A new pause (or another app's music) starts fresh, from this very frame.
    val over = remember(paused, song) { mutableStateOf(false) }
    LaunchedEffect(over, seconds) {
        if (!paused) return@LaunchedEffect
        delay(seconds.coerceAtLeast(1) * 1000L)
        over.value = true
    }
    return paused && !over.value
}

/** Lyrics are for music only, and only while the setting is on. */
internal fun lyricsAllowed(setting: Boolean, kind: MediaKind): Boolean = setting && kind == MediaKind.Music

/** Where the song is now: the last reported position, moved on by the time since, while it plays. */
private fun currentPosition(c: MediaController): Long {
    val s = c.playbackState ?: return 0L
    var pos = s.position
    if (s.state == PlaybackState.STATE_PLAYING) {
        pos += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
    }
    return pos.coerceAtLeast(0L)
}

/** Opens what a notification or a music app points to, from the overlay. */
private fun send(context: Context, intent: PendingIntent) {
    runCatching {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        intent.send(context, 0, null, null, null, null, options.toBundle())
    }
}

/** The next alarm, as a time, when it's within the next 12 hours. */
@Composable
private fun rememberNextAlarm(enabled: Boolean): State<String?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<String?>(null) }
    fun read() {
        val next = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
        val soon = next != null && next - System.currentTimeMillis() in 0..12 * 60 * 60 * 1000L
        state.value = if (enabled && soon) DateFormat.getTimeFormat(context).format(Date(next!!)) else null
    }
    DisposableEffect(enabled) {
        read()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = read()
        }
        val filter = IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED).apply { addAction(Intent.ACTION_TIME_TICK) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return state
}
