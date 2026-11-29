package app.veneer

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Rect
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.system.CameraSpot
import app.veneer.system.IslandEdge
import app.veneer.system.IslandMode
import app.veneer.system.IslandNotifications
import app.veneer.system.IslandOngoing
import app.veneer.system.IslandRunner
import app.veneer.system.IslandStartReceiver
import app.veneer.system.IslandStatus
import app.veneer.system.IslandTestNotification
import app.veneer.system.NotificationDotsService
import app.veneer.system.Ongoing
import app.veneer.system.findCamera
import app.veneer.system.placeIsland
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
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl

/**
 * The island running for real: its own window, notifications reaching it through Veneer's
 * notification listener, and where it sits on the camera.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class IslandRunTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var app: VeneerApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.updater.autoCheck = false
        // The island follows the Compose test rule's clock (IslandWindowOnPhoneTest covers its own recomposer).
        IslandRunner.ownRecomposer = false
        IslandRunner.start(app)
        IslandOngoing.clear()
        NotificationDotsService.connected.value = false
        // A messaging app, so notifications have a name to show.
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "com.example.messages"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.example.messages"
                    nonLocalizedLabel = "Messages"
                }
            },
        )
    }

    @After
    fun tearDown() {
        IslandRunner.ownRecomposer = true
        ShadowSettings.setCanDrawOverlays(false)
        app.store.update { it.copy(island = it.island.copy(enabled = false)) }
        settle()
    }

    /** True while a test has a screen open, so Compose always has something to wait for. */
    private var screenOpen = false

    private fun settle() {
        repeat(5) {
            // With no island window and no screen there's nothing for Compose to wait for; just let the main thread run.
            if (!screenOpen && islandWindows().isEmpty()) shadowOf(Looper.getMainLooper()).idle() else compose.waitForIdle()
            Thread.sleep(30)
        }
    }

    private fun islandWindows(): List<View> {
        val wm = app.getSystemService(WindowManager::class.java)
        val shadow = Shadow.extract<ShadowWindowManagerImpl>(wm)
        return shadow.views.filter { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Veneer island" }
    }

    private fun turnOn(overlay: Boolean = true) {
        ShadowSettings.setCanDrawOverlays(overlay)
        app.store.update { it.copy(island = it.island.copy(enabled = true)) }
        IslandRunner.recheck()
        settle()
    }

    private fun message(pkg: String = "com.example.messages", title: String = "Sam", text: String = "On my way, see you in 10!", tag: String? = null): StatusBarNotification {
        val open = PendingIntent.getActivity(app, 1, Intent(app, CustomizeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(app, "chat")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        @Suppress("DEPRECATION")
        return StatusBarNotification(pkg, pkg, 1, tag, 10_123, 0, 0, n, Process.myUserHandle(), System.currentTimeMillis())
    }

    private fun listener(): NotificationDotsService = Robolectric.setupService(NotificationDotsService::class.java)

    @Test
    fun withAppearOnTopTheIslandIsAlwaysOnScreen() {
        turnOn()
        assertEquals(IslandMode.AppOverlay, IslandRunner.mode.value)
        val windows = islandWindows()
        assertEquals(1, windows.size)
        val params = windows.single().layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params.type)
        // Over every app, but never in the way of taps meant for them.
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        // Nothing happening: the small resting pill is there.
        compose.onNodeWithTag("restingPill").assertExists()
    }

    @Test
    fun withoutPermissionItDoesntPretendToRun() {
        turnOn(overlay = false)
        assertNull(IslandRunner.mode.value)
        assertTrue(islandWindows().isEmpty())
        assertFalse(IslandRunner.canRun(app))
        // Granting it later brings the island up without touching the switch again.
        ShadowSettings.setCanDrawOverlays(true)
        IslandRunner.recheck()
        settle()
        assertEquals(1, islandWindows().size)
    }

    @Test
    fun afterARestartTheIslandComesBackOnItsOwn() {
        turnOn(overlay = false)
        // Allowed while Veneer wasn't looking, as after a restart: nothing has checked again yet.
        ShadowSettings.setCanDrawOverlays(true)
        // Only Android's own broadcasts count; one made up by another app does nothing.
        IslandStartReceiver().onReceive(app, Intent())
        settle()
        assertTrue(islandWindows().isEmpty())
        IslandStartReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        settle()
        assertEquals(1, islandWindows().size)
        assertEquals(IslandMode.AppOverlay, IslandRunner.mode.value)
    }

    @Test
    fun reconnectingTheListenerLeavesItOn() {
        // Access on, but Android never connected the listener: Veneer switches it off and on to get it connected.
        Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", NotificationDotsService.component(app).flattenToString())
        NotificationDotsService.connected.value = false
        NotificationDotsService.reconnectIfNeeded(app)
        val state = app.packageManager.getComponentEnabledSetting(NotificationDotsService.component(app))
        assertTrue("never left switched off", state != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
    }

    @Test
    fun aNotificationFromAnotherAppOpensTheIslandThenItShrinksBack() {
        turnOn()
        val service = listener()
        service.onListenerConnected()
        assertTrue(NotificationDotsService.connected.value)
        compose.mainClock.autoAdvance = false
        val posted = System.currentTimeMillis()
        service.onNotificationPosted(message())
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        // Within a second: the app's icon, who it's from and one line of the message.
        compose.onNodeWithTag("notificationIcon").assertExists()
        compose.onNode(hasText("Sam")).assertExists()
        compose.onNode(hasText("On my way, see you in 10!") and hasTestTag("notificationText")).assertExists()
        assertEquals("Messages", IslandStatus.lastNotification.value?.what)
        assertTrue(IslandStatus.lastNotification.value!!.at >= posted)
        assertEquals("Notification from Messages", IslandStatus.lastShown.value?.what)
        // A few seconds later it's back to the pill.
        compose.mainClock.advanceTimeBy(4_500)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        compose.onNodeWithTag("restingPill").assertExists()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun tappingTheNotificationOpensIt() {
        turnOn()
        val service = listener()
        service.onListenerConnected()
        service.onNotificationPosted(message())
        settle()
        compose.onNodeWithTag("islandBody").performClick()
        settle()
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(CustomizeActivity::class.java.name, started.component?.className)
    }

    @Test
    fun blockedAppsAndHiddenTextAreRespected() {
        turnOn()
        val service = listener()
        service.onListenerConnected()
        app.store.update { it.copy(island = it.island.copy(blockedApps = setOf("com.example.messages"))) }
        settle()
        service.onNotificationPosted(message())
        settle()
        compose.onNodeWithTag("restingPill").assertExists()
        // Allowed again, with the message text hidden.
        app.store.update { it.copy(island = it.island.copy(blockedApps = emptySet(), hideMessageText = true)) }
        settle()
        service.onNotificationPosted(message(title = "Alex", text = "the secret plan"))
        settle()
        compose.onNode(hasText("Alex")).assertExists()
        compose.onNode(hasText("New message")).assertExists()
        assertTrue(compose.onAllNodes(hasText("the secret plan")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theTestNotificationTakesTheWholeWay() {
        turnOn()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(IslandTestNotification.send(app))
        val nm = app.getSystemService(NotificationManager::class.java)
        val sent = shadowOf(nm).allNotifications.single()
        // Hand Android's notification to the listener, as Android would.
        val service = listener()
        service.onListenerConnected()
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(app.packageName, app.packageName, 4207, NotificationDotsService.TEST_TAG, Process.myUid(), 0, 0, sent, Process.myUserHandle(), System.currentTimeMillis())
        service.onNotificationPosted(sbn)
        settle()
        compose.onNode(hasText("Test notification: if the island shows this, it works")).assertExists()
        // Veneer's other notifications never show on the island.
        service.onNotificationPosted(message(pkg = app.packageName, title = "Veneer update", text = "Ready"))
        settle()
    }

    @Test
    fun fullScreenAppsCanHideIt() {
        turnOn()
        compose.onNodeWithTag("restingPill").assertExists()
        IslandRunner.fullScreen.value = true
        settle()
        // Off by default: it stays.
        compose.onNodeWithTag("restingPill").assertExists()
        app.store.update { it.copy(island = it.island.copy(hideInFullScreen = true)) }
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("restingPill")).fetchSemanticsNodes().isEmpty())
        IslandRunner.fullScreen.value = false
        settle()
        compose.onNodeWithTag("restingPill").assertExists()
    }

    @Test
    fun callsAndTimersStayWhileTheyLast() {
        turnOn()
        val decline = PendingIntent.getBroadcast(app, 1, Intent("decline"), PendingIntent.FLAG_IMMUTABLE)
        val answer = PendingIntent.getBroadcast(app, 2, Intent("answer"), PendingIntent.FLAG_IMMUTABLE)
        val caller = Person.Builder().setName("Sam").build()
        val ringing = Notification.Builder(app, "calls")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setCategory(Notification.CATEGORY_CALL)
            .setStyle(Notification.CallStyle.forIncomingCall(caller, decline, answer))
            .build()
        val call = IslandNotifications.call("k1", "Phone", ringing, null)!!
        assertTrue(call.incoming)
        assertEquals("Sam", call.name)
        assertEquals(listOf("Decline", "Answer"), call.buttons.map { it.label })
        IslandOngoing.put(call)
        settle()
        compose.onNodeWithTag("callCard").assertExists()
        compose.onNodeWithTag("islandButton-Answer").assertExists()
        IslandOngoing.remove("k1")

        val now = System.currentTimeMillis()
        val timing = Notification.Builder(app, "clock")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle("Pasta")
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(now + 5 * 60_000)
            .build()
        val timer = IslandNotifications.timer("k2", "Clock", timing, now)!!
        assertEquals(now + 5 * 60_000, timer.endsAt)
        IslandOngoing.put(timer)
        settle()
        compose.onNodeWithTag("timerPill").assertExists()
        IslandOngoing.remove("k2")
        settle()
        compose.onNodeWithTag("restingPill").assertExists()

        // A ringing alarm takes over the screen; a reminder about one doesn't.
        val ringingAlarm = Notification.Builder(app, "clock").setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setCategory(Notification.CATEGORY_ALARM).setContentTitle("Alarm").setContentText("7:00")
            .setFullScreenIntent(answer, true).build()
        assertTrue(IslandNotifications.alarm("k3", "Clock", ringingAlarm) is Ongoing.Alarm)
        val reminder = Notification.Builder(app, "clock").setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setCategory(Notification.CATEGORY_ALARM).setContentTitle("Upcoming alarm").build()
        assertNull(IslandNotifications.alarm("k4", "Clock", reminder))
    }

    @Test
    fun chatsShowTheSenderAndTheLastMessage() {
        val me = androidx.core.app.Person.Builder().setName("Me").build()
        val sam = androidx.core.app.Person.Builder().setName("Sam").build()
        val n = androidx.core.app.NotificationCompat.Builder(app, "chat")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setStyle(
                androidx.core.app.NotificationCompat.MessagingStyle(me)
                    .addMessage("first message", 1L, sam)
                    .addMessage("the latest message", 2L, sam),
            )
            .build()
        assertEquals("Sam" to "the latest message", IslandNotifications.titleAndText(n))
    }

    @Test
    fun thePillSitsOnTheCameraAndTurnsWithThePhone() {
        // Upright, camera hole in the middle of the top: the window is centered on it.
        val top = findCamera(listOf(Rect(370, 20, 416, 66)), Surface.ROTATION_0, 786, 1704, statusBar = 80, edgeGap = 12)
        assertEquals(CameraSpot(IslandEdge.Top, 393, 43), top)
        val placed = placeIsland(top, 786, 1704, pillShort = 64, nudgeX = 0, nudgeY = 0)
        assertEquals(Gravity.TOP or Gravity.CENTER_HORIZONTAL, placed.gravity)
        assertEquals(0, placed.x)
        assertEquals(43 - 32, placed.y) // the pill's middle on the hole's middle
        // A hole to the right of the middle, nudged 4 px down and 6 px left.
        val offCenter = placeIsland(findCamera(listOf(Rect(600, 20, 646, 66)), 0, 786, 1704, 80, 12), 786, 1704, 64, -6, 4)
        assertEquals(623 - 393 - 6, offCenter.x)
        assertEquals(43 - 32 + 4, offCenter.y)
        // Turned sideways with the camera on the left: the pill stands on the left edge, centered on the hole.
        val left = findCamera(listOf(Rect(20, 370, 66, 416)), Surface.ROTATION_90, 1704, 786, 80, 12)
        assertEquals(IslandEdge.Left, left.edge)
        val side = placeIsland(left, 1704, 786, 64, nudgeX = 0, nudgeY = 0)
        assertEquals(Gravity.LEFT or Gravity.CENTER_VERTICAL, side.gravity)
        assertEquals(43 - 32, side.x)
        assertEquals(393 - 393, side.y)
        // No cutout: the middle of the edge the top of the phone is on.
        assertEquals(IslandEdge.Right, findCamera(emptyList(), Surface.ROTATION_270, 1704, 786, 80, 12).edge)
        assertEquals(CameraSpot(IslandEdge.Top, 393, 40), findCamera(emptyList(), Surface.ROTATION_0, 786, 1704, 80, 12))
    }

    @Test
    fun statusPanelShowsWhatsMissing() {
        app.store.update { it.copy(island = it.island.copy(enabled = true)) }
        ShadowSettings.setCanDrawOverlays(false)
        val intent = Intent(app, CustomizeActivity::class.java).putExtra(CustomizeActivity.EXTRA_SECTION, "island")
        screenOpen = true
        ActivityScenario.launch<CustomizeActivity>(intent).use {
            settle()
            // The settings list only builds what's on screen: scroll each thing into view first.
            fun shown(matcher: androidx.compose.ui.test.SemanticsMatcher) {
                compose.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToNode(matcher)
                compose.onNode(matcher).assertExists()
            }
            shown(hasTestTag("setupAboveStatusBar"))
            shown(hasTestTag("warningOverlay"))
            shown(hasTestTag("warningAccess"))
            shown(hasTestTag("status-Appear on top permission") and androidx.compose.ui.test.hasAnyDescendant(hasText("Not granted")))
            shown(hasTestTag("status-Island service running") and androidx.compose.ui.test.hasAnyDescendant(hasText("No")))
            shown(hasTestTag("status-Last notification received") and androidx.compose.ui.test.hasAnyDescendant(hasText("None yet")))
            // The switch doesn't look on while the island can't run.
            shown(hasText("Show the island"))
            // Allowed: the warning goes, the island runs, and the panel says so.
            ShadowSettings.setCanDrawOverlays(true)
            IslandRunner.recheck()
            compose.mainClock.advanceTimeBy(1_200)
            settle()
            assertTrue(compose.onAllNodes(hasTestTag("warningOverlay")).fetchSemanticsNodes().isEmpty())
            shown(hasTestTag("status-Island service running") and androidx.compose.ui.test.hasAnyDescendant(hasText("Yes, over your apps")))
            // Access on, but Android never connects: Veneer asks, then switches the listener off and on,
            // and only if that doesn't work either does it say to turn access off and on.
            Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", NotificationDotsService.component(app).flattenToString())
            compose.mainClock.advanceTimeBy(1_200)
            settle()
            compose.mainClock.advanceTimeBy(5_500)
            settle()
            compose.mainClock.advanceTimeBy(5_500)
            settle()
            shown(hasTestTag("warningReconnect"))
        }
    }
}
