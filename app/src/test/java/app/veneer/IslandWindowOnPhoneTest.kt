package app.veneer

import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.system.CrashGuard
import app.veneer.system.IslandMode
import app.veneer.system.IslandRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/**
 * The island's window built the way a phone builds it. The Compose test rule gives every window
 * its own recomposer, which hides problems that only show on a phone, so this test doesn't use it.
 */
@RunWith(AndroidJUnit4::class)
class IslandWindowOnPhoneTest {

    private val app: VeneerApp = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        IslandRunner.contentForTest = null
        ShadowSettings.setCanDrawOverlays(false)
        app.store.update { it.copy(island = it.island.copy(enabled = false)) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
    }

    private fun islandWindows(): List<View> {
        val wm = app.getSystemService(WindowManager::class.java)
        return Shadow.extract<ShadowWindowManagerImpl>(wm).views
            .filter { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Veneer island" }
    }

    private fun turnOn() {
        app.updater.autoCheck = false
        IslandRunner.start(app)
        ShadowSettings.setCanDrawOverlays(true)
        app.store.update { it.copy(island = it.island.copy(enabled = true)) }
        IslandRunner.recheck()
        // A few frames: the window is attached and the island composed, as on the phone.
        frames()
    }

    private fun frames() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    /** Veneer 2.1 crashed here on every start once "Appear on top" was allowed. */
    @Test
    fun theIslandWindowDrawsWithoutTheTestRecomposer() {
        turnOn()
        assertEquals(IslandMode.AppOverlay, IslandRunner.mode.value)
        val window = islandWindows().single() as android.view.ViewGroup
        val compose = window.getChildAt(0) as AbstractComposeView
        assertTrue("the island was composed", compose.hasComposition)
        assertNull(IslandRunner.failure.value)
        // Only as big as the resting pill (110 × 32 dp), never the whole screen.
        val density = app.resources.displayMetrics.density
        val screen = app.resources.displayMetrics
        assertTrue("width ${window.width}", window.width in 1..(130 * density).toInt() && window.width < screen.widthPixels / 2)
        assertTrue("height ${window.height}", window.height in 1..(50 * density).toInt() && window.height < screen.heightPixels / 8)
    }

    @Test
    fun anErrorWhileTheIslandIsBuiltStopsOnlyTheIsland() {
        IslandRunner.contentForTest = { error("the island broke") }
        turnOn()
        frames()
        // Veneer is still here; the island came off the screen and the error was saved.
        assertTrue(islandWindows().isEmpty())
        assertNull(IslandRunner.mode.value)
        assertTrue(IslandRunner.failure.value.orEmpty().contains("the island broke"))
        val saved = CrashGuard.lastCrash(app).orEmpty()
        assertTrue(saved, saved.startsWith("The island stopped after an error"))
        assertTrue(saved, saved.contains("the island broke"))
        // It stays off until it's tried again, and then it's back.
        IslandRunner.recheck()
        frames()
        assertTrue(islandWindows().isEmpty())
        IslandRunner.contentForTest = null
        IslandRunner.retry()
        frames()
        assertEquals(1, islandWindows().size)
        assertNull(IslandRunner.failure.value)
    }

    @Test
    fun anErrorWhileTheIslandUpdatesStopsOnlyTheIsland() {
        val broken = mutableStateOf(false)
        IslandRunner.contentForTest = {
            if (broken.value) error("the island broke later") else Spacer(Modifier.size(40.dp, 20.dp))
        }
        turnOn()
        assertEquals(1, islandWindows().size)
        broken.value = true
        frames()
        frames()
        assertTrue(islandWindows().isEmpty())
        assertTrue(IslandRunner.failure.value.orEmpty().contains("the island broke later"))
    }

    @Test
    fun theWindowLetsTapsThroughWhileNothingShows() {
        turnOn()
        val params = islandWindows().single().layoutParams as WindowManager.LayoutParams
        assertTrue("wraps the island", params.width == WindowManager.LayoutParams.WRAP_CONTENT && params.height == WindowManager.LayoutParams.WRAP_CONTENT)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
        // Hidden in a full screen app: not even its window takes a tap.
        app.store.update { it.copy(island = it.island.copy(hideInFullScreen = true)) }
        IslandRunner.fullScreen.value = true
        frames()
        val hidden = islandWindows().single().layoutParams as WindowManager.LayoutParams
        assertTrue(hidden.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        IslandRunner.fullScreen.value = false
        frames()
        val back = islandWindows().single().layoutParams as WindowManager.LayoutParams
        assertTrue(back.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0)
    }
}
