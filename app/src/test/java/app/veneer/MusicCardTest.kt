package app.veneer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.data.IslandConfig
import app.veneer.data.QuickTile
import app.veneer.ui.island.IslandContent
import app.veneer.ui.island.IslandTile
import app.veneer.ui.island.IslandView
import app.veneer.ui.island.LyricsState
import app.veneer.ui.island.LyricsView
import app.veneer.ui.island.MusicControls
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Tapping the music island opens the full controls: progress, playback, lyrics and quick settings. */
@RunWith(AndroidJUnit4::class)
class MusicCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val config = IslandConfig(enabled = true)
    private val accent = Color(0xFF3DDC84)
    private val cardTiles = listOf(QuickTile.Wifi, QuickTile.Bluetooth, QuickTile.Flashlight, QuickTile.DoNotDisturb)

    private fun cover(): ImageBitmap {
        val bitmap = createBitmap(200, 200)
        Canvas(bitmap).drawRect(
            0f, 0f, 200f, 200f,
            Paint().apply { shader = LinearGradient(0f, 0f, 200f, 200f, 0xFFFF7A45.toInt(), 0xFF8E2DE2.toInt(), Shader.TileMode.CLAMP) },
        )
        return bitmap.asImageBitmap()
    }

    private fun shot(tag: String, name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        val image = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theOpenCardHasProgressPlaybackLyricsAndQuickSettings() {
        val calls = mutableListOf<String>()
        val controls = MusicControls(
            previous = { calls += "previous" },
            playPause = { calls += "playPause" },
            next = { calls += "next" },
            openApp = {},
            toggleLyrics = { calls += "lyrics" },
            seekTo = { calls += "seek" },
        )
        val tiles = cardTiles.map { t -> IslandTile(t, t == QuickTile.Wifi) { calls += "tile:${t.name}" } }
        var folded = false
        rule.setContent {
            IslandView(
                config, accent,
                IslandContent.Music(
                    "Night Drive", "The Example Band", cover(), playing = true, open = true, controls = controls,
                    lyrics = LyricsView(false, LyricsState.Loading, 65_000), positionMs = 65_000, durationMs = 200_000, tiles = tiles,
                ),
                null,
                onSwipeUp = { folded = true },
            )
        }
        rule.waitForIdle()
        // Where the song is, and how long it is.
        rule.onNodeWithTag("songTime").assertTextEquals("1:05")
        rule.onNodeWithTag("songLength").assertTextEquals("3:20")
        // Wi-Fi, Bluetooth, flashlight and Do not disturb.
        for (t in cardTiles) rule.onNodeWithTag("tile-${t.name}").assertExists()
        shot("musicCard", "island-music-controls")

        rule.onNodeWithTag("playPause").performClick()
        rule.onNodeWithContentDescription("Next").performClick()
        rule.onNodeWithContentDescription("Previous").performClick()
        rule.onNodeWithTag("lyricsButton").performClick()
        rule.onNodeWithTag("tileCircle-Flashlight").performClick()
        rule.onNodeWithTag("tileCircle-Wifi").performClick()
        // Dragging the bar moves through the song.
        rule.onNodeWithTag("songSlider").performTouchInput { swipeRight(startX = centerX, endX = right * 0.9f) }
        rule.waitForIdle()
        assertTrue(calls.toString(), calls.containsAll(listOf("playPause", "next", "previous", "lyrics", "tile:Flashlight", "tile:Wifi", "seek")))

        // A swipe up folds the card back to the pill.
        rule.onNodeWithTag("islandBody").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("swiping up folds it", folded)
    }

    @Test
    fun onTheLockScreenTheCardOnlyHasTheMusic() {
        rule.setContent {
            IslandView(
                config, accent,
                IslandContent.Music("Night Drive", "The Example Band", cover(), playing = true, open = true, positionMs = 5_000, durationMs = 200_000, tiles = null),
                null,
            )
        }
        rule.waitForIdle()
        rule.onNodeWithTag("songProgress").assertExists()
        assertTrue(rule.onAllNodes(hasTestTag("cardTiles")).fetchSemanticsNodes().isEmpty())
    }
}
