package app.veneer

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.Bitmap
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.system.CrashGuard
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import app.veneer.system.Updater
import app.veneer.system.HttpAnswer
import app.veneer.system.Http
import app.veneer.system.IslandRunner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Crashes and freezes can't lock you out: they're saved, and a crash loop ends in Safe Mode. */
@RunWith(AndroidJUnit4::class)
class CrashGuardTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: VeneerApp = ApplicationProvider.getApplicationContext()

    /** The wall clock the crash guard sees, moved on by the test. */
    private var now = 1_800_000_000_000L

    @Before
    fun setUp() {
        CrashGuard.clock = { now }
        app.updater.autoCheck = false
        CrashGuard.leaveSafeMode(app)
        CrashGuard.clear(app)
    }

    @After
    fun tearDown() {
        CrashGuard.clock = { System.currentTimeMillis() }
        CrashGuard.leaveSafeMode(app)
        ShadowSettings.setCanDrawOverlays(false)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Veneer starting again, as Android does after a crash. */
    private fun restart() {
        later(5)
        CrashGuard.install(app)
    }

    private fun later(seconds: Long) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
        now += seconds * 1000
    }

    private fun crash(message: String) = CrashGuard.onCrash(Thread.currentThread(), IllegalStateException(message))

    /** Saves a picture of a screen for the README, when the build asks for screenshots. */
    private fun shot(view: View, name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        if (view.width <= 0 || view.height <= 0) return
        val bitmap = createBitmap(view.width, view.height)
        view.draw(Canvas(bitmap))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun composeShot(name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        val image = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun View.find(text: String): View? = when {
        this is TextView && this.text.toString() == text -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).find(text) }
        else -> null
    }

    private fun View.allText(): String = when (this) {
        is TextView -> text.toString() + "\n"
        is ViewGroup -> (0 until childCount).joinToString("") { getChildAt(it).allText() }
        else -> ""
    }

    @Test
    fun everyCrashIsSavedWithItsDetails() {
        crash("the island broke")
        val saved = CrashGuard.lastCrash(app).orEmpty()
        assertTrue(saved, saved.startsWith("Veneer crashed"))
        assertTrue(saved, saved.contains("java.lang.IllegalStateException: the island broke"))
        assertTrue(saved, saved.contains("at app.veneer.CrashGuardTest"))
        assertTrue(saved, saved.contains("App: Veneer"))
        assertTrue(saved, saved.contains("Phone: "))
        assertFalse("one crash is not a loop", CrashGuard.safeMode)
    }

    @Test
    fun twoCrashesRightAfterStartingOpenSafeModeWithTheIslandOff() {
        // The island is on and allowed, as it was on the phone that crashed.
        ShadowSettings.setCanDrawOverlays(true)
        app.store.update { it.copy(island = it.island.copy(enabled = true)) }
        crash("first")
        restart()
        assertFalse(CrashGuard.safeMode)
        crash("second")
        restart()
        assertTrue(CrashGuard.safeMode)

        // In Safe Mode nothing starts the island, as a fresh start of Veneer finds it.
        IslandRunner.resetForTest()
        IslandRunner.start(app)
        IslandRunner.recheck()
        idle()
        assertNull(IslandRunner.mode.value)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            idle()
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertNotNull(root.find(SafeModeScreen.TITLE))
                assertTrue(root.allText(), root.allText().contains("second"))
                shot(root, "safe-mode")
                // Crash details, ready to copy.
                root.find(SafeModeScreen.SHOW_DETAILS)!!.performClick()
                assertTrue(root.allText().contains("at app.veneer.CrashGuardTest"))
                root.find(SafeModeScreen.COPY)!!.performClick()
                val copied = app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
                assertTrue(copied, copied.contains("java.lang.IllegalStateException: second"))
                // Android's page for choosing the home app.
                root.find(SafeModeScreen.OPEN_HOME_SETTINGS)!!.performClick()
                assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(app).nextStartedActivity.action)
                // Back to normal: the home screen and the island.
                root.find(SafeModeScreen.TRY_NORMAL)!!.performClick()
            }
            idle()
            assertFalse(CrashGuard.safeMode)
            scenario.onActivity { activity ->
                assertNull(activity.window.decorView.find(SafeModeScreen.TITLE))
            }
        }
    }

    @Test
    fun opening_Veneer_from_its_icon_in_Safe_Mode_shows_Safe_Mode_too() {
        crash("first")
        restart()
        crash("second")
        restart()
        ActivityScenario.launch(CustomizeActivity::class.java).use { scenario ->
            idle()
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertNotNull(root.find(SafeModeScreen.TITLE))
                assertNotNull(root.find(SafeModeScreen.TRY_NORMAL))
            }
        }
    }

    @Test
    fun safeModeCanUpdateVeneerInCaseANewVersionIsTheFix() {
        crash("first")
        restart()
        crash("second")
        restart()
        assertTrue(CrashGuard.safeMode)
        val newer = "${app.updater.currentVersion.split('.').first().toInt() + 90}.0"
        val body = """{"tag_name":"v$newer","body":"Fixes the crash","html_url":"https://example.invalid",
            "assets":[{"name":"Veneer-$newer.apk","size":1000,"browser_download_url":"https://example.invalid/Veneer.apk"}]}"""
        app.updaterForTest = Updater(app, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)).apply {
            io = Dispatchers.Unconfined
            online = { true }
            http = Http { _, _ -> HttpAnswer(200, emptyMap(), body.length.toLong(), { body.byteInputStream() }) }
        }
        try {
            ActivityScenario.launch(CustomizeActivity::class.java).use { scenario ->
                idle()
                scenario.onActivity { activity ->
                    val root = activity.window.decorView
                    root.find(SafeModeScreen.CHECK_UPDATES)!!.performClick()
                }
                idle()
                scenario.onActivity { activity ->
                    val root = activity.window.decorView
                    assertTrue(root.allText(), root.allText().contains("Veneer $newer is ready. Fixes the crash"))
                    assertNotNull(root.find("Download and install"))
                }
            }
        } finally {
            app.updaterForTest = null
        }
    }

    @Test
    fun aCrashLongAfterStartingIsSavedButDoesntCount() {
        later(61)
        crash("later")
        restart()
        later(61)
        crash("later again")
        restart()
        assertFalse(CrashGuard.safeMode)
        assertTrue(CrashGuard.lastCrash(app).orEmpty().contains("later again"))
    }

    @Test
    fun freezesAndroidReportsCountToo() {
        val am = shadowOf(app.getSystemService(ActivityManager::class.java))
        fun froze(at: Long) = am.addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(app.packageName)
                .setReason(ApplicationExitInfo.REASON_ANR)
                .setDescription("Input dispatching timed out")
                .setTimestamp(at)
                .build(),
        )
        restart()
        froze(now + 2_000)
        restart()
        assertFalse(CrashGuard.safeMode)
        froze(now + 2_000)
        restart()
        assertTrue(CrashGuard.safeMode)
        val saved = CrashGuard.lastCrash(app).orEmpty()
        assertTrue(saved, saved.startsWith("Veneer froze, and Android closed it"))
        assertTrue(saved, saved.contains("Input dispatching timed out"))
    }

    @Test
    fun theLastCrashPageShowsTheDetailsAndCopiesThem() {
        crash("the island broke")
        ActivityScenario.launch<CustomizeActivity>(
            Intent(app, CustomizeActivity::class.java).putExtra(CustomizeActivity.EXTRA_SECTION, "crash"),
        ).use {
            compose.waitForIdle()
            compose.onNodeWithTag("crashText").assertTextContains("java.lang.IllegalStateException: the island broke", substring = true)
            composeShot("last-crash")
            compose.onNodeWithTag("copyCrash").performClick()
            val copied = app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
            assertTrue(copied, copied.startsWith("Veneer crashed"))
            compose.onNodeWithText("Clear").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("No crashes so far", substring = true).assertExists()
            assertNull(CrashGuard.lastCrash(app))
        }
    }

    @Test
    fun veneerNeverAsksToBeTheHomeAppOnItsOwn() {
        ActivityScenario.launch(MainActivity::class.java).use { home ->
            compose.waitForIdle()
            ActivityScenario.launch(CustomizeActivity::class.java).use { customize ->
                compose.waitForIdle()
                val asked = generateSequence { shadowOf(app).nextStartedActivity }.toList()
                assertTrue(asked.joinToString { it.toString() }, asked.none { it.action == Settings.ACTION_HOME_SETTINGS || it.action == "android.app.role.action.REQUEST_ROLE" })
                customize.onActivity { a -> assertNull(shadowOf(a).nextStartedActivityForResult) }
                home.onActivity { a -> assertNull(shadowOf(a).nextStartedActivityForResult) }
            }
        }
    }
}
