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
import android.view.WindowManager
import app.veneer.data.LockBackground
import app.veneer.system.WidgetPhotos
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

    @Test
    fun aPhoneThatLocksAMomentLaterStillGetsThePlayerBeforeTheScreenTurnsOn() {
        // Samsung phones report the lock a little after the screen goes off.
        keyguard.setKeyguardLocked(false)
        LockPlayer.playingForTest = true
        LockPlayer.screenOff(app)
        idleFor(600)
        assertNull("not locked yet: nothing opens", shadowOf(app).nextStartedActivity)
        keyguard.setKeyguardLocked(true)
        idleFor(60)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(LockPlayerActivity::class.java.name, started?.component?.className)
        assertTrue("no animation", started!!.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)

        // The screen turning on right after doesn't open it a second time.
        LockPlayer.screenOn(app)
        assertNull(shadowOf(app).nextStartedActivity)

        // A phone that doesn't lock at all within a few seconds: the player doesn't open on its own.
        keyguard.setKeyguardLocked(false)
        LockPlayer.screenOff(app)
        idleFor(5_000)
        keyguard.setKeyguardLocked(true)
        idleFor(200)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun theWindowCoversTheLockScreenWithTheWallpaperBehindAndNoAnimation() {
        LockPlayer.musicForTest = FakeMusic()
        ActivityScenario.launch(LockPlayerActivity::class.java).use { scenario ->
            compose.waitForIdle()
            scenario.onActivity { activity ->
                val window = activity.window
                assertTrue("the wallpaper shows behind", window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER != 0)
                assertEquals("no open or close animation", 0, window.attributes.windowAnimations)
                val a = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent, android.R.attr.windowDisablePreview))
                assertFalse("solid to Android, so the lock screen it covers never shows through", a.getBoolean(0, true))
                assertTrue("no placeholder window before it draws", a.getBoolean(1, false))
                a.recycle()
            }
            // Default: half see-through.
            compose.onNodeWithTag("lockShade").assertExists()
            app.store.update { it.copy(island = it.island.copy(lockTransparency = 100)) }
            compose.waitForIdle()
            assertTrue("100%: only the wallpaper", compose.onAllNodes(androidx.compose.ui.test.hasTestTag("lockShade")).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun aPictureFromVeneerShowsBlurredBehindThePlayer() {
        val name = "lock-test.jpg"
        WidgetPhotos.file(app, name).outputStream().use { wallpaper().compress(Bitmap.CompressFormat.JPEG, 92, it) }
        app.store.update { it.copy(island = it.island.copy(lockBackground = LockBackground.Picture, lockPicture = name, lockTransparency = 50, lockBlur = true)) }
        LockPlayer.musicForTest = FakeMusic()
        ActivityScenario.launch(LockPlayerActivity::class.java).use { scenario ->
            compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("lockPicture")).fetchSemanticsNodes().isNotEmpty() }
            scenario.onActivity { activity ->
                assertEquals("the picture fills the screen, so the wallpaper isn't needed", 0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            }
            shot("lock-screen-see-through")

            app.store.update { it.copy(island = it.island.copy(lockTransparency = 0)) }
            compose.waitForIdle()
            shot("lock-screen-solid")

            app.store.update { it.copy(island = it.island.copy(lockTransparency = 85, lockBlur = false)) }
            compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("lockPicture")).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            shot("lock-screen-sharp-picture")
        }
    }

    private companion object {
        /** A made-up wallpaper: a sunset with hills, so blur and see-through are easy to tell apart. */
        fun wallpaper(): Bitmap {
            val w = 540
            val h = 1170
            val bitmap = createBitmap(w, h)
            val canvas = Canvas(bitmap)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1E3C72.toInt(), 0xFFFF9A62.toInt(), Shader.TileMode.CLAMP) })
            canvas.drawCircle(w * 0.7f, h * 0.45f, 90f, Paint().apply { color = 0xFFFFE08A.toInt(); isAntiAlias = true })
            val hills = Paint().apply { color = 0xFF2E7D5B.toInt(); isAntiAlias = true }
            canvas.drawCircle(w * 0.2f, h * 1.05f, w * 0.6f, hills)
            canvas.drawCircle(w * 0.95f, h * 1.1f, w * 0.55f, Paint().apply { color = 0xFF1F5E44.toInt(); isAntiAlias = true })
            val stripe = Paint().apply { color = 0x66FFFFFF; strokeWidth = 6f }
            for (i in 0 until 12) canvas.drawLine(0f, h * 0.1f + i * 40f, w.toFloat(), h * 0.12f + i * 40f, stripe)
            return bitmap
        }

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
