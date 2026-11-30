package app.veneer

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.data.IslandConfig
import app.veneer.system.IslandFrame
import app.veneer.ui.island.IslandContent
import app.veneer.ui.island.IslandView
import app.veneer.ui.island.MusicControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tapping the island opens it in one smooth motion of about 300 ms, straight to its full size with
 * no bounce, and closes it the same way. The island's window changes size once per change, not
 * on every frame; and a tap is handled once, even while the island updates.
 */
@RunWith(AndroidJUnit4::class)
class IslandMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private val config = IslandConfig(enabled = true)
    private val accent = Color(0xFF3DDC84)
    private val controls = MusicControls({}, {}, {}, {}, {}, {})

    private fun music(open: Boolean, positionMs: Long = 30_000) =
        IslandContent.Music("Night Drive", "The Example Band", null, playing = true, open = open, controls = controls, positionMs = positionMs, durationMs = 200_000)

    /** The visible island's height, in pixels. */
    private fun bodyHeight() = rule.onNodeWithTag("islandBody").fetchSemanticsNode().size.height

    @Test
    fun openingAndClosingIsOneSmoothMotionAndTheWindowIsResizedOnceEachWay() {
        var open by mutableStateOf(false)
        val rooms = mutableListOf<IntSize>()
        rule.setContent {
            // What the island's window would take: its whole room.
            Box(Modifier.onSizeChanged { rooms += it }) {
                IslandView(config, accent, music(open), null, onTap = { open = !open })
            }
        }
        rule.waitForIdle()
        val pill = bodyHeight()
        rooms.clear()

        // Open: frame by frame.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("islandBody").performClick()
        val opening = mutableListOf<Int>()
        repeat(40) {
            rule.mainClock.advanceTimeByFrame()
            opening += bodyHeight()
        }
        val card = opening.last()
        assertTrue("it opened to a card: $pill -> $card", card > pill * 3)
        assertTrue("straight down, never back up: $opening", opening.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("no bounce past the full size: $opening", opening.all { it <= card })
        val framesToOpen = opening.indexOfFirst { it == card } + 1
        assertTrue("about 300 ms (${framesToOpen * 16} ms)", framesToOpen * 16 in 240..340)
        assertTrue("it moves on every frame on the way: $opening", opening.take(framesToOpen).distinct().size >= framesToOpen - 5)
        assertEquals("the window grows once, at the start: $rooms", 1, rooms.size)

        // Close (a tap outside, a swipe up, or a tap on the card): the same motion in reverse; the
        // window shrinks once, after the island has.
        rooms.clear()
        open = false
        val closing = mutableListOf<Int>()
        repeat(40) {
            rule.mainClock.advanceTimeByFrame()
            closing += bodyHeight()
        }
        assertEquals("back to the pill: $closing", pill, closing.last())
        val framesToClose = closing.indexOfFirst { it == pill } + 1
        assertTrue("about 300 ms (${framesToClose * 16} ms)", framesToClose * 16 in 240..340)
        assertTrue("straight back up: $closing", closing.zipWithNext().all { (a, b) -> b <= a })
        assertTrue("never smaller than the pill: $closing", closing.all { it >= pill })
        assertEquals("the window shrinks once, at the end: $rooms", 1, rooms.size)
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun aTapStillCountsOnceWhileTheIslandUpdates() {
        var position by mutableIntStateOf(0)
        var taps = 0
        rule.setContent {
            // The song moving on changes the island while a finger is on it.
            IslandView(config, accent, music(false, positionMs = position * 1000L), null, onTap = { taps++ })
        }
        rule.waitForIdle()
        rule.onNodeWithTag("islandBody").performTouchInput { down(center) }
        position++
        rule.waitForIdle()
        position++
        rule.waitForIdle()
        rule.onNodeWithTag("islandBody").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun theTouchThatOpensTheIslandIsNeverAlsoATapOutsideIt() {
        val frame = IslandFrame(ApplicationProvider.getApplicationContext())
        var outside = 0
        frame.onOutside = { outside++ }
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, at: Long, downAt: Long = down) = MotionEvent.obtain(downAt, at, action, 10f, 10f, 0)

        frame.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, down))
        // Android reporting the same touch as outside while the window grows: ignored.
        frame.dispatchTouchEvent(event(MotionEvent.ACTION_OUTSIDE, down + 5))
        frame.dispatchTouchEvent(event(MotionEvent.ACTION_UP, down + 80))
        assertEquals(0, outside)
        // A real tap somewhere else, a moment later: closes it.
        frame.dispatchTouchEvent(event(MotionEvent.ACTION_OUTSIDE, down + 900, downAt = down + 900))
        assertEquals(1, outside)
    }
}
