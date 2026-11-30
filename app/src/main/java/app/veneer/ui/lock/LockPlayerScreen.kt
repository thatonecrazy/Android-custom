package app.veneer.ui.lock

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.get
import androidx.core.graphics.scale
import app.veneer.system.LockMusic
import app.veneer.system.LockMusicAction
import app.veneer.ui.island.LyricsPane
import app.veneer.ui.island.LyricsState
import app.veneer.ui.island.LyricsView
import app.veneer.ui.island.songTime
import kotlinx.coroutines.delay
import java.util.Date

/**
 * The lock screen player: the clock and date, the cover, the song, and a card with where the sound
 * goes, the progress bar and the buttons. Swiping up anywhere asks to unlock. Only the music can be
 * controlled from here; nothing else is reachable without unlocking.
 */
@Composable
fun LockPlayerScreen(
    music: LockMusic,
    outputName: String,
    lyrics: LyricsState?,
    onToggleLyrics: () -> Unit,
    onOutput: () -> Unit,
    onUnlock: () -> Unit,
    backdrop: LockBackdrop = LockBackdrop(),
) {
    val tint = remember(music.art) { artTint(music.art) }
    val fg = Color.White
    var position by remember { mutableLongStateOf(music.position()) }
    LaunchedEffect(music) {
        while (true) {
            position = music.position()
            delay(if (lyrics != null) 200 else 500)
        }
    }
    val unlockDistance = with(LocalDensity.current) { 110.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(onUnlock) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { if (pulled < -unlockDistance) onUnlock() },
                ) { change, dy ->
                    pulled += dy
                    change.consume()
                }
            }
            .testTag("lockPlayer"),
    ) {
        // Behind everything: the picture picked in Veneer, or nothing, so the wallpaper behind the window shows.
        backdrop.picture?.let { picture ->
            Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().testTag("lockPicture"))
        }
        // The dark, album-tinted layer: solid at 0% transparency, gone at 100%.
        val solid = (1f - backdrop.transparency).coerceIn(0f, 1f)
        if (solid > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = solid }
                    .background(Brush.verticalGradient(listOf(tint, tint.copy(alpha = 1f).darker(0.55f), Color(0xFF08080C))))
                    .testTag("lockShade"),
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            LockClock(fg)
            Spacer(Modifier.height(16.dp))
            // The cover, or the lyrics in its place.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (lyrics != null) {
                    LyricsPane(
                        LyricsView(true, lyrics, position), fg, TextStyle(color = fg, fontSize = 16.sp), reduceMotion = false,
                        modifier = Modifier.fillMaxSize(),
                    ) { music.seekTo(it) }
                } else {
                    Cover(music.art, fg)
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth()) {
                Text(
                    music.title, color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("lockTitle"),
                )
                Text(music.artist, color = fg.copy(alpha = 0.72f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(14.dp))
            Controls(music, position, outputName, lyrics != null, fg, tint, onToggleLyrics, onOutput)
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.clickable(onClick = onUnlock).padding(8.dp).testTag("swipeToUnlock"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = fg.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Swipe up to unlock", color = fg.copy(alpha = 0.7f), fontSize = 13.sp)
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = fg.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The time, large, and the date under it, as on the lock screen. */
@Composable
private fun LockClock(fg: Color) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    val time = DateFormat.format(pattern, now).toString()
    val date = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), Date(now)).toString()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.testTag("lockClock")) {
        Text(time, color = fg, fontSize = 64.sp, fontWeight = FontWeight.Light, letterSpacing = 1.sp)
        Text(date, color = fg.copy(alpha = 0.85f), fontSize = 16.sp)
    }
}

@Composable
private fun Cover(art: ImageBitmap?, fg: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 340.dp)
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .clip(RoundedCornerShape(28.dp))
            .background(fg.copy(alpha = 0.10f))
            .testTag("lockCover"),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) Image(art, contentDescription = "Album cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Filled.MusicNote, contentDescription = null, tint = fg.copy(alpha = 0.6f), modifier = Modifier.size(72.dp))
    }
}

/** The card: where the sound goes, the progress bar, and the buttons. */
@Composable
private fun Controls(
    music: LockMusic,
    position: Long,
    outputName: String,
    lyricsOpen: Boolean,
    fg: Color,
    tint: Color,
    onToggleLyrics: () -> Unit,
    onOutput: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(fg.copy(alpha = 0.10f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Where the sound comes out, and the button that picks another output.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Speaker, contentDescription = null, tint = fg.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(outputName, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).testTag("lockOutput"))
            Text(
                "Lyrics",
                color = if (lyricsOpen) Color.Black else fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (lyricsOpen) fg else fg.copy(alpha = 0.16f))
                    .clickable(onClick = onToggleLyrics)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("lockLyrics"),
            )
            IconButton(onClick = onOutput, modifier = Modifier.testTag("lockOutputButton")) {
                Icon(Icons.Filled.SpeakerGroup, contentDescription = "Media output", tint = fg)
            }
        }
        // Where the song is; drag to move through it.
        if (music.durationMs > 0) {
            var dragging by remember { mutableStateOf<Float?>(null) }
            val fraction = dragging ?: (position.toFloat() / music.durationMs).coerceIn(0f, 1f)
            Slider(
                value = fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { music.seekTo((it * music.durationMs).toLong()) }
                    dragging = null
                },
                enabled = music.canSeek,
                colors = SliderDefaults.colors(
                    thumbColor = fg, activeTrackColor = fg, inactiveTrackColor = fg.copy(alpha = 0.25f),
                    disabledThumbColor = fg.copy(alpha = 0.8f), disabledActiveTrackColor = fg.copy(alpha = 0.8f), disabledInactiveTrackColor = fg.copy(alpha = 0.25f),
                ),
                modifier = Modifier.fillMaxWidth().testTag("lockProgress"),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(songTime(dragging?.let { (it * music.durationMs).toLong() } ?: position), color = fg.copy(alpha = 0.75f), fontSize = 12.sp, modifier = Modifier.testTag("lockTime"))
                Spacer(Modifier.weight(1f))
                Text(songTime(music.durationMs), color = fg.copy(alpha = 0.75f), fontSize = 12.sp, modifier = Modifier.testTag("lockLength"))
            }
        }
        // Like, previous, play or pause, next, shuffle. Like and shuffle only when the app has them.
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppButton(music.like, Icons.Filled.Favorite, Icons.Filled.FavoriteBorder, fg, "lockLike") { music.run(it) }
            IconButton(onClick = music::previous, modifier = Modifier.size(56.dp).testTag("lockPrevious")) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = fg, modifier = Modifier.size(36.dp))
            }
            Box(
                Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(fg)
                    .clickable(onClick = music::playPause)
                    .semantics { contentDescription = if (music.playing) "Pause" else "Play" }
                    .testTag("lockPlayPause"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (music.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, tint = tint.darker(0.7f), modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = music::next, modifier = Modifier.size(56.dp).testTag("lockNext")) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = fg, modifier = Modifier.size(36.dp))
            }
            AppButton(music.shuffle, Icons.Filled.Shuffle, Icons.Filled.Shuffle, fg, "lockShuffle") { music.run(it) }
        }
    }
}

/**
 * One of the music app's own buttons (Like, Shuffle), drawn with the app's own icon when it gives
 * one. Without the button, an empty space of the same size keeps the other buttons where they are.
 */
@Composable
private fun AppButton(action: LockMusicAction?, onIcon: androidx.compose.ui.graphics.vector.ImageVector, offIcon: androidx.compose.ui.graphics.vector.ImageVector, fg: Color, tag: String, onClick: (LockMusicAction) -> Unit) {
    if (action == null) {
        Spacer(Modifier.size(48.dp))
        return
    }
    IconButton(onClick = { onClick(action) }, modifier = Modifier.size(48.dp).testTag(tag)) {
        val icon = action.icon
        if (icon != null) {
            Image(icon, contentDescription = action.label, modifier = Modifier.size(26.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(fg))
        } else {
            Icon(if (action.on) onIcon else offIcon, contentDescription = action.label, tint = fg, modifier = Modifier.size(26.dp))
        }
    }
}

/** A dark color from the cover's own colors, for the background behind the player. */
internal fun artTint(art: ImageBitmap?): Color {
    val fallback = Color(0xFF2B2540)
    val source = art?.asAndroidBitmap() ?: return fallback
    val bitmap = runCatching {
        val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        soft.scale(16, 16)
    }.getOrNull() ?: return fallback
    var r = 0f
    var g = 0f
    var b = 0f
    var weight = 0f
    val hsv = FloatArray(3)
    for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
        val p = bitmap[x, y]
        android.graphics.Color.colorToHSV(p, hsv)
        // Colorful, not too dark pixels say the most about a cover.
        val w = 0.15f + hsv[1] * hsv[2]
        r += android.graphics.Color.red(p) * w
        g += android.graphics.Color.green(p) * w
        b += android.graphics.Color.blue(p) * w
        weight += w
    }
    if (weight <= 0f) return fallback
    val avg = android.graphics.Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt())
    android.graphics.Color.colorToHSV(avg, hsv)
    hsv[1] = (hsv[1] * 1.15f).coerceAtMost(0.85f)
    hsv[2] = hsv[2].coerceIn(0.18f, 0.42f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun Color.darker(factor: Float) = Color(red * factor, green * factor, blue * factor, alpha)
