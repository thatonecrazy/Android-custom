package app.veneer

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import android.os.UserHandle
import android.view.WindowManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.graphics.createBitmap
import androidx.compose.ui.test.assertIsFocused
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.click
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.data.BuiltinKind
import app.veneer.data.DOCK_PAGE
import app.veneer.data.DrawerGrid
import app.veneer.data.DrawerSort
import app.veneer.data.ItemContent
import app.veneer.data.LayoutOps
import app.veneer.data.LayoutOps.Spot
import app.veneer.data.WallpaperSpec
import app.veneer.data.WallpaperStyle
import app.veneer.data.forApp
import app.veneer.system.Wallpapers
import app.veneer.ui.launcher.DrawerDebug
import app.veneer.ui.launcher.HomeController
import app.veneer.ui.launcher.drawerIconSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.io.File

/** The Apps screen: opening with the finger, its pages, order, search, menu and dragging apps home. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class AppsScreenTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var app: VeneerApp

    /** The 16 sample apps plus 30 more, so the Apps screen has several pages. */
    private val extra = (1..30).map { "Zeta ${"%02d".format(it)}" }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.updater.autoCheck = false
        TestApps.install(app)
        val shadow = shadowOf(app.getSystemService(LauncherApps::class.java))
        extra.forEachIndexed { i, label ->
            val pkg = "com.example.extra$i"
            shadow.addActivity(Process.myUserHandle(), activity(pkg, label, Process.myUserHandle()))
            shadow.addEnabledPackage(Process.myUserHandle(), pkg)
        }
        app.icons.iconSource = { entry, _ -> TestApps.icon(entry.label) }
        app.apps.refresh()
        val deadline = System.currentTimeMillis() + 10_000
        while (app.apps.apps.value.size < TestApps.samples.size + extra.size && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(TestApps.samples.size + extra.size, app.apps.apps.value.size)
        app.store.update { start ->
            var s = start.copy(items = emptyList(), pageCount = 1, firstRunDone = true, drawerOrder = emptyList())
            val clock = BuiltinKind.ClockDate
            s = LayoutOps.addAt(s, ItemContent.Builtin(clock, HomeController.defaultStyle(clock)), Spot(0, 0, 0), 4, 2)
            listOf("Phone", "Messages", "Browser", "Camera").forEachIndexed { i, l -> s = LayoutOps.addAt(s, content(l), Spot(DOCK_PAGE, i, 0), 1, 1) }
            s
        }
    }

    private fun activity(pkg: String, label: String, user: UserHandle): LauncherActivityInfo {
        val info = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.MainActivity"
            nonLocalizedLabel = label
            applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
        }
        val internalClass = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val ctor = internalClass.declaredConstructors.first { it.parameterTypes.firstOrNull() == ActivityInfo::class.java }
        val args = ctor.parameterTypes.map { t ->
            when (t) {
                ActivityInfo::class.java -> info
                UserHandle::class.java -> user
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }.toTypedArray()
        ctor.isAccessible = true
        val internal = ctor.newInstance(*args)
        val outer = LauncherActivityInfo::class.java.getDeclaredConstructor(android.content.Context::class.java, internalClass)
        outer.isAccessible = true
        return outer.newInstance(app, internal)
    }

    private fun content(label: String): ItemContent.App {
        val e = app.apps.apps.value.first { it.label == label }
        return ItemContent.App(e.key.component.flattenToString(), e.key.userSerial)
    }

    private fun settle() {
        repeat(6) {
            compose.waitForIdle()
            Thread.sleep(40)
        }
        compose.waitForIdle()
    }

    private lateinit var controller: HomeController

    /** An app in the Apps screen. */
    private val appCell = androidx.compose.ui.test.SemanticsMatcher("an app") {
        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("app-") == true
    }

    private fun launch(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java).also { s ->
        settle()
        s.onActivity { controller = it.controller }
    }

    private fun shot(name: String) {
        settle()
        val dir = System.getProperty("screenshots.dir") ?: return
        val image = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        val out = createBitmap(image.width, image.height)
        val canvas = Canvas(out)
        // The phone's wallpaper behind the window, blurred as Android would behind the Apps screen.
        val wallpaper = Wallpapers.render(WallpaperSpec(WallpaperStyle.Aurora, 0xFF6C4BFF.toInt(), 0xFFFF4D9A.toInt(), 0xFF1FC8FF.toInt()), image.width, image.height, app)
        // Android blurs the wallpaper behind the open Apps screen; a shrink-and-stretch stands in for that here.
        val small = Bitmap.createScaledBitmap(wallpaper, image.width / 24, image.height / 24, true)
        val blurred = if (controller.drawerProgress > 0f) Bitmap.createScaledBitmap(small, image.width, image.height, true) else wallpaper
        canvas.drawBitmap(blurred, 0f, 0f, null)
        canvas.drawBitmap(image, 0f, 0f, null)
        // Menus open in windows of their own: draw each one where Android puts it.
        Shadow.extract<ShadowWindowManagerImpl>(app.getSystemService(WindowManager::class.java)).views
            .filter { it.javaClass.name.endsWith("PopupLayout") && it.width > 0 }
            .forEach { menu ->
                val params = menu.layoutParams as WindowManager.LayoutParams
                canvas.save()
                canvas.translate(params.x.toFloat(), params.y.toFloat())
                menu.draw(canvas)
                canvas.restore()
            }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun swipeUpPart(fraction: Float, release: Boolean, durationMs: Long = 400) {
        compose.onAllNodes(isRoot()).onFirst().performTouchInput {
            val start = Offset(centerX, bottom * 0.9f)
            down(start)
            val steps = 12
            repeat(steps) { i -> moveTo(start - Offset(0f, height * fraction * (i + 1) / steps), delayMillis = durationMs / steps) }
            if (release) up()
        }
        compose.waitForIdle()
    }

    /**
     * The search bar at the bottom of the Apps screen sits right over the home screen's dock. A tap
     * anywhere on it only ever opens the search with the keyboard, and no tap on the Apps screen
     * reaches the dock or anything else on the home screen underneath.
     */
    @Test
    fun tappingTheSearchBarOnlyEverSearchesAndNothingUnderneathOpens() {
        val launched = mutableListOf<String>()
        app.apps.launchedForTest = { launched += it.component.packageName }
        try {
            launch().use { scenario ->
                // The dock is there to be hit: its icons are where the search bar will be.
                compose.onNodeWithText("Camera", useUnmergedTree = true).assertExists()
                swipeUpPart(0.6f, release = true)
                settle()
                assertEquals(1f, controller.drawerProgress, 0.001f)
                val imm = app.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                fun keyboardUp() = shadowOf(imm).isSoftInputVisible
                fun putKeyboardAway() = scenario.onActivity { a ->
                    imm.hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
                    a.window.decorView.findFocus()?.clearFocus()
                }
                val bar = compose.onNodeWithTag("appSearch").fetchSemanticsNode().boundsInRoot
                // Ten spots along the bar: both ends, the magnifier, above and below the text, the middle.
                val spots = listOf(0.02f to 0.5f, 0.06f to 0.15f, 0.08f to 0.85f, 0.2f to 0.5f, 0.35f to 0.08f, 0.5f to 0.5f, 0.65f to 0.92f, 0.8f to 0.5f, 0.92f to 0.12f, 0.98f to 0.5f)
                for ((fx, fy) in spots) {
                    putKeyboardAway()
                    settle()
                    assertFalse(keyboardUp())
                    compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(bar.left + bar.width * fx, bar.top + bar.height * fy)) }
                    settle()
                    assertTrue("a tap at ($fx, $fy) of the bar opened $launched", launched.isEmpty())
                    assertTrue("a tap at ($fx, $fy) of the bar didn't open the keyboard", keyboardUp())
                    compose.onNodeWithTag("appSearchField").assertIsFocused()
                    assertEquals("the Apps screen stays open", 1f, controller.drawerProgress, 0.001f)
                }

                // Empty space near the bottom of the Apps screen: just above the bar, beside it, and below it.
                putKeyboardAway()
                settle()
                val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
                val empty = listOf(
                    Offset(screen.width * 0.5f, bar.top - 4f),
                    Offset(screen.width * 0.97f, bar.center.y),
                    Offset(screen.width * 0.5f, (bar.bottom + screen.bottom) / 2f),
                    Offset(screen.width * 0.1f, screen.bottom - 2f),
                    Offset(screen.width * 0.9f, screen.bottom - 2f),
                )
                for (spot in empty) {
                    compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(spot) }
                    settle()
                    assertTrue("a tap at $spot opened $launched", launched.isEmpty())
                }
                assertEquals("the Apps screen stays open", 1f, controller.drawerProgress, 0.001f)

                // Closed again, the home screen and its dock work as before.
                scenario.onActivity { controller.closeDrawer() }
                settle()
                assertEquals(0f, controller.drawerProgress, 0.001f)
                compose.onNodeWithText("Camera", useUnmergedTree = true).performClick()
                settle()
                assertEquals(listOf(TestApps.samples.first { it.label == "Camera" }.pkg), launched)
            }
        } finally {
            app.apps.launchedForTest = null
        }
    }

    @Test
    fun theAppsScreenFollowsTheFingerAndSettles() {
        launch().use {
            // Halfway through a slow swipe, it's partly open, wherever the finger is.
            swipeUpPart(0.3f, release = false, durationMs = 900)
            val partway = controller.drawerProgress
            assertTrue("follows the finger: $partway", partway in 0.15f..0.4f)
            compose.onAllNodes(isRoot()).onFirst().performTouchInput { up() }
            settle()
            // Let go short of halfway, slowly: it closes again.
            assertEquals(0f, controller.drawerProgress)
            // A quick flick opens it all the way.
            swipeUpPart(0.25f, release = true, durationMs = 80)
            settle()
            assertEquals(1f, controller.drawerProgress)
            compose.onNodeWithTag("appPages").assertExists()
            // Pulling it down closes it, following the finger too.
            compose.onNodeWithTag("appPages").performTouchInput {
                down(Offset(centerX, height * 0.2f))
                repeat(12) { i -> moveTo(Offset(centerX, height * 0.2f + height * 0.6f * (i + 1) / 12), delayMillis = 30) }
                up()
            }
            settle()
            assertEquals(0f, controller.drawerProgress)
        }
    }

    @Test
    fun pagesFollowTheGridAndTheOrder() {
        launch().use {
            for (grid in DrawerGrid.entries) {
                app.store.updateTheme { it.copy(drawerGrid = grid) }
                compose.runOnIdle { controller.openDrawer() }
                settle()
                // A page holds exactly columns × rows apps.
                val onFirstPage = compose.onAllNodes(hasAnyAncestor(hasTestTag("appPages")) and appCell)
                    .fetchSemanticsNodes().count { node -> node.boundsInRoot.width > 1f } // the next page's apps are clipped to nothing
                assertEquals("grid ${grid.label}", grid.columns * grid.rows, onFirstPage)
                compose.onNodeWithTag("appPageDots").assertExists()
                if (grid == DrawerGrid.G4x5) shot("apps-screen-pages")
            }
            // Custom order is the saved order, new apps at the end; it was saved the first time.
            assertEquals(app.apps.apps.value.size, app.store.current.drawerOrder.size)
            // Alphabetical order: one list scrolling down, no pages.
            compose.onNodeWithTag("appSearch").assertExists()
            compose.onNode(androidx.compose.ui.test.hasContentDescription("More options")).performClick()
            settle()
            compose.onNodeWithText("Sort").assertExists()
            // One of the sample apps is called Settings too; the menu's row is the one you can tap.
            compose.onNode(hasText("Settings") and androidx.compose.ui.test.hasClickAction()).assertExists()
            shot("apps-screen-menu")
            compose.onNode(hasText("Alphabetical order", substring = true)).performClick()
            settle()
            assertEquals(DrawerSort.Alphabetical, app.store.current.theme.drawerSort)
            compose.onNodeWithTag("appList").assertExists()
            assertTrue(compose.onAllNodes(hasTestTag("appPages")).fetchSemanticsNodes().isEmpty())
            shot("apps-screen-alphabetical")
        }
    }

    @Test
    fun searchIsAtTheBottomAndFilters() {
        launch().use {
            compose.runOnIdle { controller.openDrawer() }
            settle()
            val search = compose.onNodeWithTag("appSearch").fetchSemanticsNode().boundsInRoot
            val pages = compose.onNodeWithTag("appPages").fetchSemanticsNode().boundsInRoot
            assertTrue("search bar below the apps", search.top >= pages.bottom - 1f)
            compose.onNode(hasSetTextAction()).performTextInput("ma")
            settle()
            compose.onNodeWithTag("searchResults").assertExists()
            compose.onNode(hasText("Maps") and hasAnyAncestor(hasTestTag("searchResults"))).assertExists()
            compose.onNode(hasText("Mail") and hasAnyAncestor(hasTestTag("searchResults"))).assertExists()
            assertTrue(compose.onAllNodes(hasText("Notes") and hasAnyAncestor(hasTestTag("searchResults"))).fetchSemanticsNodes().isEmpty())
            shot("apps-screen-search")
        }
    }

    @Test
    fun holdingAnAppOpensItsMenuAndDraggingTakesItHome() {
        launch().use {
            compose.runOnIdle { controller.openDrawer() }
            settle()
            // Hold: the menu, with App info.
            compose.onNodeWithTag("app-Maps").performTouchInput { longClick() }
            settle()
            compose.onNodeWithText("App info").assertExists()
            shot("apps-screen-app-menu")
            compose.runOnIdle { controller.drawerMenuApp = null }
            settle()
            // Hold and drag: the Apps screen gets out of the way and the app lands where the finger lets go.
            compose.onNodeWithTag("app-Notes").performTouchInput {
                down(center)
                advanceEventTime(800)
                repeat(10) { i -> moveTo(center + Offset(-(i + 1) * 8f, (i + 1) * 30f), delayMillis = 30) }
            }
            settle()
            assertEquals(0f, controller.drawerProgress)
            val grid = controller.gridBounds
            compose.onAllNodes(isRoot()).onFirst().performTouchInput {
                // The last row, first column of the home grid.
                moveTo(Offset(grid.left + grid.width / 8, grid.top + grid.height * 5.5f / 6), delayMillis = 40)
                up()
            }
            settle()
            val notes = app.store.current.items.firstOrNull { (it.content as? ItemContent.App)?.id == content("Notes").id }
            assertNotNull("Notes was put on the home screen", notes)
            assertEquals(0, notes!!.page)
            assertEquals(0, notes.x)
            assertEquals(5, notes.y)
        }
    }

    @Test
    fun iconsAreReadyBeforeTheFirstOpenAndNothingRebuilds() {
        launch().use {
            // Before the Apps screen ever opens, every icon it shows is drawn at its size, in the background.
            val theme = app.store.current.theme
            val px = (drawerIconSize(theme, androidx.compose.ui.unit.Dp(393f)).value * 2).toInt()
            fun missing() = app.apps.apps.value.filter { e ->
                app.icons.cached(e, null, theme.forApp(app.store.current.overrides[e.key.id]), px) == null
            }
            val deadline = System.currentTimeMillis() + 15_000
            while (missing().isNotEmpty() && System.currentTimeMillis() < deadline) settle()
            assertTrue("not drawn yet: ${missing().map { it.label }}", missing().isEmpty())
            assertTrue(controller.drawerProgress == 0f)
            // Open, go to page 2, close, open again: still on page 2, so the screen wasn't rebuilt.
            compose.runOnIdle { controller.openDrawer() }
            settle()
            compose.onNodeWithTag("appPages").performTouchInput { swipeLeft() }
            settle()
            compose.onNode(hasText("Zeta 05")).assertExists()
            compose.runOnIdle { controller.closeDrawer() }
            settle()
            compose.runOnIdle { controller.openDrawer() }
            settle()
            compose.onNode(hasText("Zeta 05")).assertExists()
        }
    }

    @Test
    fun followingTheFingerRebuildsNothing() {
        launch().use {
            compose.runOnIdle { controller.dragDrawer(0.05f) } // it starts showing: built once for that
            settle()
            val before = DrawerDebug.compositions
            // A whole swipe's worth of steps: only the slide and fade change, nothing is rebuilt.
            repeat(30) {
                compose.runOnIdle { controller.dragDrawer(0.03f) }
                compose.waitForIdle()
            }
            assertTrue(controller.drawerProgress > 0.9f)
            assertEquals("rebuilt while following the finger", before, DrawerDebug.compositions)
        }
    }
}
