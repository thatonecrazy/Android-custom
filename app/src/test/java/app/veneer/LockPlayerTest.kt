package app.veneer

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.system.LockMusic
import app.veneer.system.LockMusicAction
import app.veneer.system.LockPlayer
import app.veneer.system.LyricLine
import app.veneer.system.Lyrics
import app.veneer.system.LyricsResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** The lock screen music player: already there when the screen turns on, music controls only, gone on unlock. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
class LockPlayerTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: VeneerApp = ApplicationProvider.getApplicationContext()
    private val keyguard get() = shadowOf(app.getSystemService(KeyguardManager::class.java))

    /** A song the player shows, recording what was pressed. */
    private class FakeMusic(
        override val like: LockMusicAction? = LockMusicAction("like", "Add to Liked Songs", null, false),
        override val shuffle: LockMusicAction? = LockMusicAction("shuffle", "Turn on shuffle", null, false),
        override val art: ImageBitmap? = cover(),
    ) : LockMusic {
        override val title = "Night Drive"
        override val artist = "The Example Band"
        override val album = "City Lights"
        override var playing = true
        override val stopped = false
        override val durationMs = 214_000L
        override val canSeek = true
        override val remote = false
        val calls = mutableListOf<String>()
        override fun position() = 63_000L
        override fun playPause() { calls += "playPause" }
        override fun previous() { calls += "previous" }
        override fun next() { calls += "next" }
        override fun seekTo(ms: Long) { calls += "seek" }
        override fun run(action: LockMusicAction) { calls += "run:${action.id}" }
    }

    @Before
    fun setUp() {
        app.updater.autoCheck = false
        keyguard.setKeyguardLocked(true)
    }

    @After
    fun tearDown() {
        LockPlayer.musicForTest = null
        LockPlayer.playingForTest = null
        LockPlayer.lyricsForTest = null
    }

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The player closed itself: gone, or on its way out. */
    private fun closed(scenario: ActivityScenario<LockPlayerActivity>): Boolean {
        if (scenario.state == Lifecycle.State.DESTROYED) return true
        var finishing = false
        runCatching { scenario.onActivity { finishing = it.isFinishing } }
        return finishing
    }

    private fun shot(name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        val image = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theFullPlayerShowsOnTheLockScreenAndControlsOnlyTheMusic() {
        val music = FakeMusic()
        LockPlayer.musicForTest = music
        LockPlayer.lyricsForTest = {
            LyricsResult.Found(Lyrics(listOf(LyricLine(55_000, "made-up line before"), LyricLine(60_000, "made-up line being sung"), LyricLine(70_000, "made-up line after")), synced = true))
        }
        ActivityScenario.launch(LockPlayerActivity::class.java).use { scenario ->
            compose.waitForIdle()
            assertTrue(LockPlayer.showing.value)
            compose.onNodeWithTag("lockClock").assertExists()
            compose.onNodeWithTag("lockCover").assertExists()
            compose.onNodeWithTag("lockTitle").assertTextEquals("Night Drive")
            compose.onNodeWithText("The Example Band").assertExists()
            compose.onNodeWithTag("lockOutput").assertTextEquals("This phone")
            compose.onNodeWithTag("lockTime").assertTextEquals("1:03")
            compose.onNodeWithTag("lockLength").assertTextEquals("3:34")
            shot("lock-screen-player")

            compose.onNodeWithTag("lockPlayPause").performClick()
            compose.onNodeWithTag("lockNext").performClick()
            compose.onNodeWithTag("lockPrevious").performClick()
            compose.onNodeWithTag("lockLike").performClick()
            compose.onNodeWithTag("lockShuffle").performClick()
            assertEquals(listOf("playPause", "next", "previous", "run:like", "run:shuffle"), music.calls)

            // Lyrics in place of the cover, following the song.
            compose.onNodeWithTag("lockLyrics").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("lyrics").assertExists()
            compose.onNodeWithTag("lyricCurrent", useUnmergedTree = true).assertTextEquals("made-up line being sung")
            shot("lock-screen-lyrics")

            // Swiping up asks Android to unlock (PIN, pattern or fingerprint). Robolectric completes that
            // request when the phone unlocks, and the player closes because of it (no unlock broadcast here).
            compose.onNodeWithTag("lockPlayer").performTouchInput { swipeUp() }
            compose.waitForIdle()
            assertFalse("still locked: the player waits for the unlock", closed(scenario))
            keyguard.setKeyguardLocked(false)
            idleFor(100)
            assertTrue("unlocked: the player closes", closed(scenario))
        }
    }

    @Test
    fun withoutLikeOrShuffleInTheAppThoseButtonsHide() {
        LockPlayer.musicForTest = FakeMusic(like = null, shuffle = null)
        ActivityScenario.launch(LockPlayerActivity::class.java).use {
            compose.waitForIdle()
            compose.onNodeWithTag("lockPlayPause").assertExists()
            assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("lockLike")).fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("lockShuffle")).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun unlockingWithAFingerprintClosesThePlayer() {
        LockPlayer.musicForTest = FakeMusic()
        ActivityScenario.launch(LockPlayerActivity::class.java).use { scenario ->
            compose.waitForIdle()
            keyguard.setKeyguardLocked(false)
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            idleFor(100)
            assertTrue(closed(scenario))
        }
    }

    @Test
    fun itNeverShowsOnAnUnlockedPhone() {
        keyguard.setKeyguardLocked(false)
        LockPlayer.musicForTest = FakeMusic()
        ActivityScenario.launch(LockPlayerActivity::class.java).use { scenario ->
            idleFor(100)
            assertTrue(closed(scenario))
        }
    }

    @Test
    fun itOpensAsTheScreenTurnsOffWhileMusicPlays() {
        LockPlayer.playingForTest = true
        LockPlayer.screenOff(app)
        idleFor(400)
        assertEquals(LockPlayerActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)

        // Paused or stopped: nothing opens, so the normal lock screen shows.
        LockPlayer.playingForTest = false
        LockPlayer.screenOff(app)
        idleFor(400)
        assertNull(shadowOf(app).nextStartedActivity)

        // Music that started while the screen was off: it opens as the screen turns on.
        LockPlayer.playingForTest = true
        LockPlayer.screenOn(app)
        assertEquals(LockPlayerActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)

        // Turned off in Customize > Island: never.
        app.store.update { it.copy(island = it.island.copy(lockPlayer = false)) }
        LockPlayer.screenOff(app)
        idleFor(400)
        LockPlayer.screenOn(app)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    private companion object {
        /** A made-up cover: a warm gradient, so the background picks up its colors. */
        fun cover(): ImageBitmap {
            val size = 300
            val bitmap = createBitmap(size, size)
            Canvas(bitmap).drawRect(
                0f, 0f, size.toFloat(), size.toFloat(),
                Paint().apply { shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0xFFFF7A45.toInt(), 0xFF8E2DE2.toInt(), Shader.TileMode.CLAMP) },
            )
            return bitmap.asImageBitmap()
        }
    }
}
