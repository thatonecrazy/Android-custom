package app.veneer.ui.island

import android.animation.ValueAnimator
import android.app.PendingIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.veneer.data.QuickTile
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veneer.data.IslandConfig
import app.veneer.system.LrcParser
import app.veneer.system.Lyrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import app.veneer.system.IslandLayout
import app.veneer.system.IslandEdge
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Call

/** A button inside the island, such as Answer or Snooze, running one of the notification's own actions. */
data class IslandButtonView(val label: String, val run: () -> Unit)

/** What the island is showing right now. */
sealed class IslandContent {
    data object Idle : IslandContent()

    /** Plugged in. [expanded] adds how long until full. */
    data class Charging(val percent: Int, val expanded: Boolean = false, val fullIn: String? = null) : IslandContent()

    data class Notification(
        val app: String,
        val title: String,
        val text: String,
        val icon: ImageBitmap?,
        val open: PendingIntent? = null,
        /** Expanded shows the whole message and stays until tapped. */
        val expanded: Boolean = false,
    ) : IslandContent()

    data class Music(
        val title: String,
        val artist: String,
        val art: ImageBitmap?,
        val playing: Boolean,
        val open: Boolean,
        val controls: MusicControls? = null,
        /** The lyrics part of the open card; null when lyrics are off. */
        val lyrics: LyricsView? = null,
        /** Where the song is and how long it is, for the open card's progress bar (0 when unknown). */
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        /** Quick settings in the open card; null hides them (on the lock screen). */
        val tiles: List<IslandTile>? = null,
        /** A line under the quick settings, such as what a setting needs first. */
        val message: PanelMessage? = null,
    ) : IslandContent()

    /** A call: ringing (a card with its buttons), or going on (a pill with the time, a card when expanded). */
    data class Call(
        val name: String,
        val incoming: Boolean,
        val since: Long?,
        val icon: ImageBitmap?,
        val buttons: List<IslandButtonView>,
        val expanded: Boolean = false,
    ) : IslandContent()

    /** A timer counting down to [endsAt] (wall-clock milliseconds). */
    data class Timer(val title: String, val endsAt: Long, val buttons: List<IslandButtonView>, val expanded: Boolean = false) : IslandContent()

    /** An alarm or a finished timer ringing now, with its Snooze and Dismiss buttons. */
    data class Alarm(val title: String, val text: String, val buttons: List<IslandButtonView>) : IslandContent()
}

/** A quick setting in the open music card, and what tapping it does. */
class IslandTile(val tile: QuickTile, val on: Boolean?, val onClick: () -> Unit)

class MusicControls(
    val previous: () -> Unit,
    val playPause: () -> Unit,
    val next: () -> Unit,
    val openApp: () -> Unit,
    val toggleLyrics: () -> Unit = {},
    val seekTo: (Long) -> Unit = {},
)

/** Where the lyrics are at: still loading, found, or why there are none. */
sealed interface LyricsState {
    data object Loading : LyricsState
    data object NotFound : LyricsState
    data object Offline : LyricsState
    data class Found(val lyrics: Lyrics) : LyricsState
}

data class LyricsView(val open: Boolean, val state: LyricsState, val positionMs: Long)

/** True when Android's "Remove animations" is on (animator duration scale 0): the island then moves without animating. */
fun animationsOff(): Boolean = !ValueAnimator.areAnimatorsEnabled()

/** Which layout a content uses. Moving to another layout fades the old contents out, resizes, then fades the new ones in. */
private fun IslandContent.layoutKey(): String = when (this) {
    IslandContent.Idle -> "idle"
    is IslandContent.Charging -> if (expanded) "chargingCard" else "charging"
    is IslandContent.Notification -> "notification:$app:$title:$text:$expanded"
    is IslandContent.Music -> when {
        !open -> "pill"
        lyrics?.open == true -> "lyrics"
        else -> "card"
    }
    is IslandContent.Call -> if (incoming || expanded) "callCard" else "callPill"
    is IslandContent.Timer -> if (expanded) "timerCard" else "timerPill"
    is IslandContent.Alarm -> "alarm"
}

/** Whether a content is drawn as a card (rounded rectangle) rather than a pill. */
private fun IslandContent.isCard(): Boolean = when (this) {
    is IslandContent.Notification -> true
    is IslandContent.Music -> open
    is IslandContent.Charging -> expanded
    is IslandContent.Call -> incoming || expanded
    is IslandContent.Timer -> expanded
    is IslandContent.Alarm -> true
    IslandContent.Idle -> false
}

/** Room around the island for its glow, which would otherwise be cut off at the window's edge. */
internal fun glowRoom(config: IslandConfig): Dp = if (config.glow) 14.dp else 0.dp

/** Collects where the island's touchable parts are, and reports them when they change. */
private class TouchAreas(private val report: ((List<Rect>) -> Unit)?) {
    private val areas = LinkedHashMap<String, Rect>()
    private var last: List<Rect>? = null

    fun set(part: String, area: Rect?) {
        if (report == null) return
        if (area == null) areas.remove(part) else areas[part] = area
        val now = areas.values.toList()
        if (now != last) {
            last = now
            report(now)
        }
    }
}

/** What the island showed in the frame before, so a change of layout can fade it out. */
private class PreviousContent {
    var content: IslandContent? = null
}

/** Holds the last drop-down so it can fold away after the island stops asking for it. */
private class PanelHolder {
    var panel: (@Composable () -> Unit)? = null
}

/**
 * The island: a pill that grows into a wider pill or a card for what's happening, with an alarm
 * bubble beside it and the quick actions drop-down under it. With the phone turned, it sits on
 * the side the camera is on. Tap, long press and swipe down are reported to [onTap], [onLongPress]
 * and [onSwipeDown]; buttons inside handle their own taps.
 */
@Composable
fun IslandView(
    config: IslandConfig,
    accent: Color,
    content: IslandContent?,
    alarm: String?,
    modifier: Modifier = Modifier,
    font: FontFamily? = null,
    panel: (@Composable () -> Unit)? = null,
    reduceMotion: Boolean = false,
    layout: IslandLayout = IslandLayout(),
    onTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onSwipeDown: () -> Unit = {},
    /** A swipe up on the island: folds an open card back to the pill. */
    onSwipeUp: () -> Unit = {},
    /** Where the island can be touched in its window, so the window lets every other tap through. */
    onTouchArea: ((List<Rect>) -> Unit)? = null,
) {
    if (content == null) return
    val touch = remember(onTouchArea) { TouchAreas(onTouchArea) }
    val base = Color(config.background)
    val bg = base.copy(alpha = base.alpha * config.opacity.coerceIn(10, 100) / 100f)
    val fg = Color(config.content)
    val line = config.outlineColor?.let { Color(it) } ?: accent
    val h = config.heightDp.coerceIn(20, 60).dp
    val w = config.widthDp.coerceIn(40, 300).dp
    val text = TextStyle(color = fg, fontFamily = font, fontSize = 14.sp)
    val sideways = layout.edge == IslandEdge.Left || layout.edge == IslandEdge.Right

    // Changing layout, in about 300 ms: from the very frame it changes, the island moves to its new
    // size in one smooth motion; the old contents fade out on top as it starts, and the new ones fade
    // in as it arrives. Within the same layout (a new song, a new battery level) changes show right away.
    val key = content.layoutKey()
    val previous = remember { PreviousContent() }
    val first = previous.content == null
    val leavingContent = remember(key) { previous.content?.takeIf { !reduceMotion && it.layoutKey() != key } }
    val contentAlpha = remember(key) { Animatable(if (first || leavingContent == null) 1f else 0f) }
    val leavingAlpha = remember(key) { Animatable(1f) }
    var leavingGone by remember(key) { mutableStateOf(leavingContent == null) }
    val drop = remember { Animatable(0f) }
    SideEffect { previous.content = content }
    LaunchedEffect(key) {
        if (leavingContent == null) return@LaunchedEffect
        launch {
            leavingAlpha.animateTo(0f, tween(IslandMotion.CONTENT_OUT_MS))
            leavingGone = true
        }
        if (content is IslandContent.Notification && layout.edge == IslandEdge.Top) {
            // Notifications drop down from the camera with a small bounce.
            launch {
                drop.snapTo(-20f)
                drop.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 650f))
            }
        }
        delay(IslandMotion.CONTENT_IN_DELAY_MS)
        contentAlpha.animateTo(1f, tween(IslandMotion.CONTENT_IN_MS))
    }
    val display = content
    val leaving = leavingContent.takeIf { !leavingGone }

    var pressed by remember { mutableStateOf(false) }
    // Pressing squeezes it a little; letting go brings it straight back, without bouncing.
    val squeeze by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        if (reduceMotion) snap() else tween(if (pressed) 90 else 140, easing = FastOutSlowInEasing),
        label = "squeeze",
    )
    // The latest callbacks, so the touch handling doesn't restart (and drop a tap) each time the island updates.
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val swipeDown by rememberUpdatedState(onSwipeDown)
    val swipeUp by rememberUpdatedState(onSwipeUp)
    val motionScope = rememberCoroutineScope()
    val islandSize = remember { IslandSize() }
    val anchor = when (layout.edge) {
        IslandEdge.Top -> Alignment.TopCenter
        IslandEdge.Bottom -> Alignment.BottomCenter
        IslandEdge.Left -> Alignment.CenterStart
        IslandEdge.Right -> Alignment.CenterEnd
    }

    val showBubble = !sideways && alarm != null && (display == IslandContent.Idle || display is IslandContent.Music && !display.open)
    val card = display.isCard()
    val round = config.cornerPercent.coerceIn(0, 100) / 100f
    // The corners move with the size: a pill's are half its thickness, a card's 28 dp.
    val corner by animateDpAsState(
        if (card) 28.dp * round else h * round / 2,
        if (reduceMotion) snap() else tween(IslandMotion.RESIZE_MS, easing = if (card) IslandMotion.grow else IslandMotion.shrink),
        label = "corner",
    )
    val shape: Shape = RoundedCornerShape(corner)
    val bubbleShape = RoundedCornerShape(percent = (50 * round).roundToInt())
    val holder = remember { PanelHolder() }
    if (panel != null) holder.panel = panel

    val island: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.Top) {
            // Same width as the bubble on the other side, so the pill stays over the camera.
            if (showBubble) Spacer(Modifier.width(h + 6.dp))
            Box(
                Modifier
                    .islandRoom(islandSize, anchor)
                    .graphicsLayer {
                        scaleX = squeeze
                        scaleY = squeeze
                        translationY = drop.value.dp.toPx()
                    }
                    .then(if (config.glow) Modifier.shadow(12.dp, shape, clip = false, ambientColor = line, spotColor = line) else Modifier)
                    .clip(shape)
                    .background(bg)
                    .then(if (config.outline) Modifier.border(1.5.dp, line.copy(alpha = 0.9f), shape) else Modifier)
                    .pointerInput(Unit) {
                        val swipe = 20.dp.toPx()
                        val holdFor = viewConfiguration.longPressTimeoutMillis
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            pressed = true
                            var swiped = false
                            var moved = false
                            var held = false
                            var handledInside = false
                            var last = down.uptimeMillis
                            try {
                                while (true) {
                                    // Still and pressed long enough: a long press.
                                    val waiting = !held && !moved && !swiped
                                    val event = if (waiting) {
                                        withTimeoutOrNull((holdFor - (last - down.uptimeMillis)).coerceAtLeast(1)) { awaitPointerEvent() }
                                    } else awaitPointerEvent()
                                    if (event == null) {
                                        held = true
                                        longPress()
                                        continue
                                    }
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    last = change.uptimeMillis
                                    val delta: Offset = change.position - down.position
                                    // A swipe down opens the drop-down, unless something inside (the lyrics) is scrolling.
                                    if (!swiped && !change.isConsumed && delta.y > swipe && abs(delta.y) > abs(delta.x)) {
                                        swiped = true
                                        change.consume()
                                        swipeDown()
                                    }
                                    // A swipe up folds an open card back to the pill.
                                    if (!swiped && !change.isConsumed && delta.y < -swipe && abs(delta.y) > abs(delta.x)) {
                                        swiped = true
                                        change.consume()
                                        swipeUp()
                                    }
                                    if (delta.getDistance() > viewConfiguration.touchSlop) moved = true
                                    if (!change.pressed) {
                                        handledInside = change.isConsumed && !swiped
                                        break
                                    }
                                }
                            } finally {
                                pressed = false
                            }
                            if (!swiped && !moved && !held && !handledInside) tap()
                        }
                    }
                    .testTag("islandBody")
                    // Only the island's visible shape takes taps; the rest of its window lets them through.
                    .onGloballyPositioned { touch.set("island", it.boundsInWindow()) }
                    .islandShape(islandSize, motionScope, instant = reduceMotion, anchor = anchor),
            ) {
                val contents: @Composable (IslandContent) -> Unit = { c ->
                    val cardGap = if (c.isCard() && layout.edge == IslandEdge.Top) layout.cardTopGapDp.dp else 0.dp
                    Column {
                        if (cardGap > 0.dp) Spacer(Modifier.height(cardGap))
                        when (c) {
                            // Turned sideways, the resting pill stands upright along the edge, over the camera.
                            IslandContent.Idle -> Spacer(Modifier.testTag("restingPill").size(if (sideways) h else w, if (sideways) w else h))
                            is IslandContent.Charging ->
                                if (c.expanded) ChargingCard(c, accent, fg, text) else ChargingContent(c.percent, w, h, accent, text, reduceMotion)
                            is IslandContent.Notification -> NotificationContent(c, fg, text, reduceMotion)
                            is IslandContent.Music ->
                                if (c.open) MusicCard(c, accent, fg, text, h, reduceMotion) else MusicPill(c, w, h, accent, reduceMotion)
                            is IslandContent.Call ->
                                if (c.incoming || c.expanded) CallCard(c, fg, text) else CallPill(c, w, h, fg, text)
                            is IslandContent.Timer -> if (c.expanded) TimerCard(c, accent, fg, text) else TimerPill(c, w, h, accent, text)
                            is IslandContent.Alarm -> AlarmCard(c, accent, fg, text)
                        }
                    }
                }
                Box(contentAlignment = anchor) {
                    // The new contents set the island's size from the first frame.
                    Box(Modifier.graphicsLayer { alpha = contentAlpha.value }) { contents(display) }
                    // The old contents, fading out on top without taking any room.
                    leaving?.let { old ->
                        Box(Modifier.withoutRoom(anchor).graphicsLayer { alpha = leavingAlpha.value }) { contents(old) }
                    }
                }
            }
            if (showBubble) {
                Spacer(Modifier.width(6.dp))
                DisposableEffect(touch) { onDispose { touch.set("bubble", null) } }
                Box(
                    Modifier.size(h).onGloballyPositioned { touch.set("bubble", it.boundsInWindow()) }.clip(bubbleShape).background(bg)
                        .then(if (config.outline) Modifier.border(1.5.dp, line.copy(alpha = 0.9f), bubbleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Alarm, contentDescription = "Alarm at $alarm", tint = accent, modifier = Modifier.size(h * 0.62f)) }
            }
        }
    }
    // The quick actions drop-down unfolds away from the edge the island is on.
    // The drop-down takes its full room at once (so the window is resized once), and unfolds into it
    // away from the camera in one smooth motion; it folds back the same way.
    val dropDown: @Composable () -> Unit = {
        AnimatedVisibility(visible = panel != null, enter = EnterTransition.None, exit = ExitTransition.None) {
            val unfold by transition.animateFloat(
                transitionSpec = {
                    if (reduceMotion) snap()
                    else tween(IslandMotion.PANEL_MS, easing = if (targetState == EnterExitState.Visible) IslandMotion.grow else IslandMotion.shrink)
                },
                label = "dropDown",
            ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
            DisposableEffect(touch) { onDispose { touch.set("panel", null) } }
            Box(
                Modifier
                    .padding(8.dp)
                    .onGloballyPositioned { touch.set("panel", it.boundsInWindow()) }
                    .graphicsLayer { alpha = (unfold * 2f).coerceAtMost(1f) }
                    .drawWithContent {
                        val w = size.width
                        val h = size.height
                        when (layout.edge) {
                            IslandEdge.Top -> clipRect(bottom = h * unfold) { this@drawWithContent.drawContent() }
                            IslandEdge.Bottom -> clipRect(top = h * (1f - unfold)) { this@drawWithContent.drawContent() }
                            IslandEdge.Left -> clipRect(right = w * unfold) { this@drawWithContent.drawContent() }
                            IslandEdge.Right -> clipRect(left = w * (1f - unfold)) { this@drawWithContent.drawContent() }
                        }
                    }
                    .testTag("islandDropDown"),
            ) { holder.panel?.invoke() }
        }
    }
    val room = Modifier.padding(glowRoom(config))
    when (layout.edge) {
        IslandEdge.Top -> Column(modifier.testTag("island").then(room), horizontalAlignment = Alignment.CenterHorizontally) { island(); dropDown() }
        IslandEdge.Bottom -> Column(modifier.testTag("island").then(room), horizontalAlignment = Alignment.CenterHorizontally) { dropDown(); island() }
        IslandEdge.Left -> Row(modifier.testTag("island").then(room), verticalAlignment = Alignment.CenterVertically) { island(); dropDown() }
        IslandEdge.Right -> Row(modifier.testTag("island").then(room), verticalAlignment = Alignment.CenterVertically) { dropDown(); island() }
    }
}

// --- Charging ----------------------------------------------------------------------------------

/** A bolt that pulses once, and a fill that slides up to the battery level. */
@Composable
private fun ChargingContent(percent: Int, w: Dp, h: Dp, accent: Color, text: TextStyle, reduceMotion: Boolean) {
    val target = percent.coerceIn(0, 100) / 100f
    val fill = remember { Animatable(if (reduceMotion) target else 0f) }
    LaunchedEffect(target, reduceMotion) {
        if (reduceMotion) fill.snapTo(target) else fill.animateTo(target, tween(360, easing = FastOutSlowInEasing))
    }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) return@LaunchedEffect
        delay(180)
        pulse.animateTo(1.35f, tween(140))
        pulse.animateTo(1f, tween(180))
    }
    Box(Modifier.width(maxOf(w + 170.dp, 260.dp)).height(h + 14.dp)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fill.value).background(accent.copy(alpha = 0.22f)).testTag("chargeFill"))
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Bolt,
                contentDescription = "Charging",
                tint = accent,
                modifier = Modifier.size(h * 0.8f).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
            )
            Spacer(Modifier.weight(1f))
            Text("$percent%", style = text.copy(color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        }
    }
}

// --- Notifications -----------------------------------------------------------------------------

/** The text fades in with the card; the app icon pops in last. */
@Composable
private fun NotificationContent(n: IslandContent.Notification, fg: Color, text: TextStyle, reduceMotion: Boolean) {
    val iconScale = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) return@LaunchedEffect
        delay(300)
        iconScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 650f))
    }
    Row(Modifier.width(340.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.graphicsLayer { scaleX = iconScale.value; scaleY = iconScale.value }.testTag("notificationIcon")) {
            RoundPicture(n.icon, Icons.Filled.Notifications, 42.dp, fg, CircleShape)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(n.app, style = text.copy(fontSize = 11.sp, color = fg.copy(alpha = 0.6f)), maxLines = 1)
            Text(n.title.ifBlank { n.app }, style = text.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) {
                // One line as it pops up; the whole message when expanded.
                Text(
                    n.text,
                    style = text.copy(fontSize = 13.sp, color = fg.copy(alpha = 0.8f)),
                    maxLines = if (n.expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("notificationText"),
                )
            }
        }
    }
}

/** Charging, expanded: the level and how long until full. */
@Composable
private fun ChargingCard(c: IslandContent.Charging, accent: Color, fg: Color, text: TextStyle) {
    Row(Modifier.width(300.dp).padding(horizontal = 18.dp, vertical = 14.dp).testTag("chargingCard"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Bolt, contentDescription = null, tint = accent, modifier = Modifier.size(34.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Charging", style = text.copy(fontWeight = FontWeight.Bold))
            Text(c.fullIn?.let { "Full in about $it" } ?: "Plugged in", style = text.copy(fontSize = 13.sp, color = fg.copy(alpha = 0.75f)))
        }
        Text("${c.percent}%", style = text.copy(color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold))
    }
}

// --- Calls, timers and alarms ------------------------------------------------------------------

/** "4:05" or "1:02:03": how long since [since], or until [until], updating every second. */
@Composable
private fun rememberClock(since: Long? = null, until: Long? = null): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since, until) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val ms = when {
        since != null -> now - since
        until != null -> until - now + 999
        else -> 0L
    }.coerceAtLeast(0)
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun ButtonsRow(buttons: List<IslandButtonView>, fg: Color, text: TextStyle) {
    if (buttons.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { b ->
            val tint = when (b.label.lowercase()) {
                "answer" -> Color(0xFF22C55E)
                "decline", "hang up" -> Color(0xFFEF4444)
                else -> fg.copy(alpha = 0.18f)
            }
            Text(
                b.label,
                style = text.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = if (tint.alpha < 0.5f) fg else Color.White),
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(tint)
                    .clickable { b.run() }
                    .padding(vertical = 9.dp)
                    .testTag("islandButton-${b.label}"),
            )
        }
    }
}

@Composable
private fun CallPill(c: IslandContent.Call, w: Dp, h: Dp, fg: Color, text: TextStyle) {
    val clock = rememberClock(since = c.since)
    Row(Modifier.width(w + 150.dp).height(h).padding(horizontal = 12.dp).testTag("callPill"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Call, contentDescription = "Call", tint = Color(0xFF22C55E), modifier = Modifier.size(h * 0.6f))
        Spacer(Modifier.width(8.dp))
        Text(c.name, style = text.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (c.since != null) Text(clock, style = text.copy(color = Color(0xFF22C55E), fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun CallCard(c: IslandContent.Call, fg: Color, text: TextStyle) {
    val clock = rememberClock(since = c.since)
    Column(Modifier.width(340.dp).padding(14.dp).testTag("callCard")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundPicture(c.icon, Icons.Filled.Call, 44.dp, fg, CircleShape)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = text.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (c.incoming) "Incoming call" else if (c.since != null) "On a call · $clock" else "On a call",
                    style = text.copy(fontSize = 13.sp, color = fg.copy(alpha = 0.75f)),
                )
            }
        }
        ButtonsRow(c.buttons, fg, text)
    }
}

@Composable
private fun TimerPill(t: IslandContent.Timer, w: Dp, h: Dp, accent: Color, text: TextStyle) {
    val clock = rememberClock(until = t.endsAt)
    Row(Modifier.width(w + 90.dp).height(h).padding(horizontal = 12.dp).testTag("timerPill"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Timer, contentDescription = "Timer", tint = accent, modifier = Modifier.size(h * 0.6f))
        Spacer(Modifier.weight(1f))
        Text(clock, style = text.copy(color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold), modifier = Modifier.testTag("timerClock"))
    }
}

@Composable
private fun TimerCard(t: IslandContent.Timer, accent: Color, fg: Color, text: TextStyle) {
    val clock = rememberClock(until = t.endsAt)
    Column(Modifier.width(300.dp).padding(14.dp).testTag("timerCard")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Timer, contentDescription = null, tint = accent, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Text(t.title, style = text.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(clock, style = text.copy(color = accent, fontSize = 26.sp, fontWeight = FontWeight.Bold))
        }
        ButtonsRow(t.buttons, fg, text)
    }
}

@Composable
private fun AlarmCard(a: IslandContent.Alarm, accent: Color, fg: Color, text: TextStyle) {
    Column(Modifier.width(340.dp).padding(14.dp).testTag("alarmCard")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Alarm, contentDescription = null, tint = accent, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.title, style = text.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.text.isNotBlank()) Text(a.text, style = text.copy(fontSize = 13.sp, color = fg.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ButtonsRow(a.buttons, fg, text)
    }
}

// --- Music -------------------------------------------------------------------------------------

/** The old cover slides out to the left as the new one slides in from the right. */
private fun AnimatedContentTransitionScope<IslandContent.Music>.artSlide(reduceMotion: Boolean): ContentTransform =
    if (reduceMotion) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        (slideInHorizontally(tween(300)) { it } + fadeIn(tween(200))) togetherWith
            (slideOutHorizontally(tween(300)) { -it } + fadeOut(tween(200))) using SizeTransform(clip = true)
    }

private fun IslandContent.Music.songKey() = "$title\u0000$artist"

/** The resting pill while music plays: the cover fills it edge to edge, darkened so the bars stay visible. */
@Composable
private fun MusicPill(m: IslandContent.Music, w: Dp, h: Dp, accent: Color, reduceMotion: Boolean) {
    // The cover as a small record on the left, the moving bars on the right, the camera in between.
    val disc = (h - 6.dp).coerceAtLeast(14.dp)
    Row(
        Modifier.width(w + 120.dp).height(h).padding(start = 3.dp, end = 12.dp).testTag("musicPill"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpinningCover(m, disc, accent, reduceMotion)
        Spacer(Modifier.weight(1f))
        MusicBars(accent, m.playing, h * 0.62f, reduceMotion)
    }
}

/** How long the cover takes to turn once while music plays, like a record. */
internal const val RECORD_TURN_MS = 8_000

/**
 * The cover in a circle that turns slowly while the song plays (once every [RECORD_TURN_MS]) and
 * stops where it is when it's paused. A new song slides in.
 */
@Composable
private fun SpinningCover(m: IslandContent.Music, size: Dp, accent: Color, reduceMotion: Boolean) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(m.playing, reduceMotion) {
        if (!m.playing || reduceMotion) return@LaunchedEffect
        val turn: suspend () -> Unit = {
            while (true) {
                val from = angle.value % 360f
                angle.snapTo(from)
                angle.animateTo(from + 360f, tween(RECORD_TURN_MS, easing = LinearEasing))
            }
        }
        // It turns for as long as the song plays: declared as a never-ending animation, like the bars.
        val policy = coroutineContext[InfiniteAnimationPolicy]
        if (policy != null) policy.onInfiniteOperation { turn() } else turn()
    }
    Box(
        Modifier
            .size(size)
            .graphicsLayer { rotationZ = angle.value }
            .clip(CircleShape)
            .testTag("musicCover"),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(m, contentKey = { it.songKey() }, transitionSpec = { artSlide(reduceMotion) }, label = "pillArt", modifier = Modifier.fillMaxSize()) { song ->
            val art = song.art
            if (art != null) {
                Image(art, contentDescription = "Cover of ${song.title}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(accent.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.6f))
                }
            }
        }
        // The hole in the middle of a record.
        Box(Modifier.size(size * 0.16f).clip(CircleShape).background(Color.Black.copy(alpha = 0.75f)))
    }
}

/** The open card: the cover blurred behind everything, the song, the controls and the lyrics button. */
@Composable
private fun MusicCard(m: IslandContent.Music, accent: Color, fg: Color, text: TextStyle, h: Dp, reduceMotion: Boolean) {
    val controls = m.controls
    Box(Modifier.width(340.dp).testTag("musicCard")) {
        Box(Modifier.matchParentSize()) {
            AnimatedContent(m, contentKey = { it.songKey() }, transitionSpec = { artSlide(reduceMotion) }, label = "cardBackground", modifier = Modifier.fillMaxSize()) { song ->
                val art = song.art
                if (art != null) {
                    val blurred = remember(art) { blurredCopy(art) }
                    Image(blurred, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().testTag("blurredCover"))
                } else {
                    Box(Modifier.fillMaxSize().background(accent.copy(alpha = 0.3f)))
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).clickable { controls?.openApp?.invoke() }) {
                    AnimatedContent(m, contentKey = { it.songKey() }, transitionSpec = { artSlide(reduceMotion) }, label = "cardArt") { song ->
                        RoundPicture(song.art, Icons.Filled.MusicNote, 56.dp, fg, RoundedCornerShape(14.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.title, style = text.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.artist, style = text.copy(color = fg.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MusicBars(accent, m.playing, h * 0.7f, reduceMotion)
            }
            val lyrics = m.lyrics
            if (lyrics?.open == true) {
                Spacer(Modifier.height(10.dp))
                LyricsPane(lyrics, fg, text, reduceMotion, Modifier.fillMaxWidth().height(210.dp)) { controls?.seekTo?.invoke(it) }
            }
            if (m.durationMs > 0) {
                Spacer(Modifier.height(6.dp))
                SongProgress(m.positionMs, m.durationMs, accent, fg, text) { controls?.seekTo?.invoke(it) }
            } else {
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { controls?.previous?.invoke() }) { Icon(Icons.Filled.SkipPrevious, "Previous", tint = fg, modifier = Modifier.size(30.dp)) }
                IconButton(onClick = { controls?.playPause?.invoke() }, modifier = Modifier.testTag("playPause")) {
                    PlayPauseIcon(m.playing, fg, 34.dp, reduceMotion)
                }
                IconButton(onClick = { controls?.next?.invoke() }) { Icon(Icons.Filled.SkipNext, "Next", tint = fg, modifier = Modifier.size(30.dp)) }
                if (lyrics != null) {
                    Text(
                        "Lyrics",
                        style = text.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (lyrics.open) readableOn(accent) else fg),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (lyrics.open) accent else fg.copy(alpha = 0.16f))
                            .clickable { controls?.toggleLyrics?.invoke() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("lyricsButton"),
                    )
                }
            }
            val tiles = m.tiles
            if (tiles != null) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().testTag("cardTiles"), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val grey = fg.copy(alpha = 0.18f).compositeOver(Color.Black)
                    tiles.forEach { t ->
                        QuickTileButton(t.tile, t.on, accent, fg, grey, text.copy(fontSize = 11.sp, textAlign = TextAlign.Center), reduceMotion, t.onClick)
                    }
                }
            }
            m.message?.let { msg ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp).testTag("cardMessage"), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg.text, style = text.copy(fontSize = 12.sp, color = fg.copy(alpha = 0.85f)), modifier = Modifier.weight(1f))
                    val button = msg.button
                    val onButton = msg.onButton
                    if (button != null && onButton != null) {
                        Text(
                            button,
                            style = text.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = readableOn(accent)),
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(accent).clickable { onButton() }.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Where the song is: a bar you can drag to move through it, with the time so far and its length. */
@Composable
private fun SongProgress(positionMs: Long, durationMs: Long, accent: Color, fg: Color, text: TextStyle, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().testTag("songProgress")) {
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek((it * durationMs).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(thumbColor = fg, activeTrackColor = accent, inactiveTrackColor = fg.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth().height(28.dp).testTag("songSlider"),
        )
        Row(Modifier.fillMaxWidth()) {
            val small = text.copy(fontSize = 11.sp, color = fg.copy(alpha = 0.75f))
            Text(songTime(dragging?.let { (it * durationMs).toLong() } ?: positionMs), style = small, modifier = Modifier.testTag("songTime"))
            Spacer(Modifier.weight(1f))
            Text(songTime(durationMs), style = small, modifier = Modifier.testTag("songLength"))
        }
    }
}

/** "3:07", or "1:02:45" for something over an hour. */
internal fun songTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Lyrics, or a message about them. Timed lyrics follow the song; tap a line to jump there. */
@Composable
internal fun LyricsPane(view: LyricsView, fg: Color, text: TextStyle, reduceMotion: Boolean, modifier: Modifier = Modifier, onSeek: (Long) -> Unit) {
    Box(modifier.testTag("lyrics"), contentAlignment = Alignment.Center) {
        val note = text.copy(color = fg.copy(alpha = 0.8f), textAlign = TextAlign.Center)
        when (val s = view.state) {
            LyricsState.Loading -> Text("Looking for lyrics...", style = note)
            LyricsState.NotFound -> Text("No lyrics found for this song", style = note)
            LyricsState.Offline -> Text("Can't reach the lyrics service", style = note)
            is LyricsState.Found -> LyricsList(s.lyrics, view.positionMs, fg, text, reduceMotion, onSeek)
        }
    }
}

@Composable
private fun LyricsList(lyrics: Lyrics, positionMs: Long, fg: Color, text: TextStyle, reduceMotion: Boolean, onSeek: (Long) -> Unit) {
    val list = rememberLazyListState()
    val current = if (lyrics.synced) LrcParser.currentIndex(lyrics.lines, positionMs + 150) else -1
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = if (lyrics.synced) (maxHeight / 2 - 14.dp).coerceAtLeast(0.dp) else 8.dp
        LazyColumn(state = list, contentPadding = PaddingValues(vertical = pad), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(lyrics.lines) { i, line ->
                val isCurrent = i == current
                val time = line.timeMs
                Text(
                    line.text.ifBlank { "♪" },
                    style = text.copy(
                        fontSize = if (isCurrent) 17.sp else 15.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent || !lyrics.synced) fg else fg.copy(alpha = 0.5f),
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lyrics.synced && time != null) Modifier.clickable { onSeek(time) } else Modifier)
                        .padding(vertical = 5.dp)
                        .testTag(if (isCurrent) "lyricCurrent" else "lyric$i"),
                )
            }
        }
        // Keep the line being sung in the middle.
        LaunchedEffect(current) {
            if (current < 0) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.none { it.index == current }) list.scrollToItem(current)
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current } ?: return@LaunchedEffect
            val middle = (list.layoutInfo.viewportStartOffset + list.layoutInfo.viewportEndOffset) / 2
            val delta = (item.offset + item.size / 2 - middle).toFloat()
            if (reduceMotion) list.scrollBy(delta) else list.animateScrollBy(delta, tween(300))
        }
    }
}

@Composable
private fun RoundPicture(picture: ImageBitmap?, fallback: ImageVector, size: Dp, fg: Color, shape: Shape) {
    Box(Modifier.size(size).clip(shape).background(fg.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        else Icon(fallback, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.55f))
    }
}

/** Four bars bouncing at different speeds while music plays; still when paused. */
@Composable
private fun MusicBars(color: Color, playing: Boolean, height: Dp, reduceMotion: Boolean) {
    Row(Modifier.height(height).testTag("musicBars"), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (playing && !reduceMotion) {
            // Only while playing: when paused nothing on the island keeps moving (or keeps the phone busy).
            val transition = rememberInfiniteTransition(label = "bars")
            listOf(380, 300, 340, 320).forEachIndexed { i, period ->
                val level by transition.animateFloat(
                    initialValue = 0.45f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(period), RepeatMode.Reverse),
                    label = "bar$i",
                )
                Box(Modifier.width(4.dp).fillMaxHeight(level).clip(RoundedCornerShape(2.dp)).background(color))
            }
        } else {
            STILL_BARS.forEach { f -> Box(Modifier.width(4.dp).fillMaxHeight(f).clip(RoundedCornerShape(2.dp)).background(color)) }
        }
    }
}

/** The bars' heights while the music is paused. */
private val STILL_BARS = listOf(0.45f, 0.75f, 0.6f, 0.4f)
