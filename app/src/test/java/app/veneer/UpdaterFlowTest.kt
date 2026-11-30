package app.veneer

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.veneer.system.ApkFacts
import app.veneer.system.Http
import app.veneer.system.HttpAnswer
import app.veneer.system.InstallResultReceiver
import app.veneer.system.Release
import app.veneer.system.UpdateCheckJob
import app.veneer.system.UpdateProblem
import app.veneer.system.UpdateProblems
import app.veneer.system.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.SocketException
import java.net.UnknownHostException

/**
 * Updating from inside Veneer, from "Check now" to Android's install window, and every way it can
 * fail: each failure says what happened and offers the fix.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class UpdaterFlowTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: VeneerApp = ApplicationProvider.getApplicationContext()

    /** A made-up GitHub: answers in order, and remembers what was asked. */
    private class FakeGitHub : Http {
        val answers = ArrayDeque<(Map<String, String>) -> HttpAnswer>()
        val asked = mutableListOf<Pair<String, Map<String, String>>>()
        override fun get(url: String, headers: Map<String, String>): HttpAnswer {
            asked += url to headers
            val next = answers.removeFirstOrNull() ?: error("nothing more to answer for $url")
            return next(headers)
        }
    }

    private val github = FakeGitHub()
    private val installed = mutableListOf<File>()
    private lateinit var updater: Updater

    private fun latestJson(version: String, apk: Boolean = true, size: Long = APK.size.toLong()) = """
        {"tag_name":"v$version","name":"Veneer $version",
         "body":"Smoother island and a see-through lock screen player\n\nMore details.\n",
         "html_url":"https://github.com/thatonecrazy/Android-custom/releases/tag/v$version",
         "published_at":"2026-11-30T10:00:00Z",
         "assets":[${if (apk) """{"name":"Veneer-$version.apk","size":$size,"browser_download_url":"https://example.invalid/Veneer-$version.apk"}""" else ""}]}
    """.trimIndent()

    private fun answer(code: Int, body: String = "", headers: Map<String, String> = emptyMap()): (Map<String, String>) -> HttpAnswer =
        { HttpAnswer(code, headers.mapKeys { it.key.lowercase() }, body.length.toLong(), { ByteArrayInputStream(body.toByteArray()) }) }

    private fun file(bytes: ByteArray, length: Long = bytes.size.toLong(), stream: () -> InputStream = { ByteArrayInputStream(bytes) }): (Map<String, String>) -> HttpAnswer =
        { HttpAnswer(200, emptyMap(), length, stream) }

    private val newer get() = "${updater.currentVersion.split('.').first().toInt() + 90}.0"

    @Before
    fun setUp() {
        app.updater.autoCheck = false
        updater = Updater(app, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)).apply {
            http = github
            io = Dispatchers.Unconfined
            online = { true }
            installer = { installed += it }
            inspect = { ApkFacts(app.packageName, currentBuild + 1, newer, sameKey = true) }
        }
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
    }

    private val state get() = updater.state.value
    private val problem get() = (state as Updater.State.Failed).problem

    @Test
    fun checkNowFindsTheNewVersionAndShowsWhenItLooked() {
        github.answers += answer(200, latestJson(newer), mapOf("ETag" to "\"abc\""))
        updater.checkNow()
        val available = state as Updater.State.Available
        assertEquals(newer, available.release.version)
        assertEquals(newer, updater.latest.value?.version)
        assertTrue("remembers when it looked", updater.checkedAt.value > 0)
        assertEquals("Smoother island and a see-through lock screen player", available.release.headline)

        // Asking again sends GitHub's tag back; "nothing changed" doesn't count against the hourly limit.
        github.answers += answer(304)
        updater.checkNow()
        assertEquals("\"abc\"", github.asked.last().second["If-None-Match"])
        assertEquals(newer, (state as Updater.State.Available).release.version)
    }

    @Test
    fun theSameVersionIsUpToDateAndStillShowsTheNewest() {
        github.answers += answer(200, latestJson(updater.currentVersion))
        updater.checkNow()
        assertEquals(updater.currentVersion, (state as Updater.State.UpToDate).latest?.version)
    }

    @Test
    fun withoutInternetItSaysSoAndOffersToCheckAgain() {
        updater.online = { false }
        updater.checkNow()
        assertEquals("No internet connection", problem.title)
        assertEquals(UpdateProblem.Fix.CheckAgain, problem.fix)
        assertTrue(github.asked.isEmpty())

        updater.online = { true }
        github.answers += { throw UnknownHostException("Unable to resolve host \"api.github.com\"") }
        updater.checkNow()
        assertEquals("No internet connection", problem.title)
    }

    @Test
    fun gitHubsHourlyLimitIsExplainedNotHidden() {
        val reset = (System.currentTimeMillis() / 1000) + 1800
        github.answers += answer(403, """{"message":"API rate limit exceeded"}""", mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "$reset"))
        updater.checkNow()
        assertEquals("GitHub asked Veneer to wait", problem.title)
        assertTrue(problem.detail.contains("60 update checks an hour"))
        assertTrue(problem.detail.contains("Try again after"))
    }

    @Test
    fun aReleaseStillUploadingIsNotUpToDate() {
        github.answers += answer(200, latestJson(newer, apk = false))
        updater.checkNow()
        assertEquals("Veneer $newer is still being published", problem.title)
        github.answers += answer(503)
        updater.checkNow()
        assertEquals("GitHub isn't answering right now", problem.title)
    }

    @Test
    fun anAutomaticCheckThatFailsLeavesTheScreenAlone() {
        github.answers += answer(200, latestJson(newer))
        updater.checkNow()
        updater.online = { false }
        kotlinx.coroutines.runBlocking { updater.check(automatic = true) }
        assertTrue("still ready to install", state is Updater.State.Available)
    }

    @Test
    fun anAutomaticCheckNotifiesOncePerVersion() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        val notifications = shadowOf(manager)
        github.answers += answer(200, latestJson(newer))
        kotlinx.coroutines.runBlocking { updater.check(automatic = true) }
        val posted = notifications.allNotifications.single()
        assertEquals("Veneer $newer is ready", posted.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertEquals("Download and install", posted.actions.single().title.toString())

        manager.cancelAll()
        github.answers += answer(200, latestJson(newer))
        kotlinx.coroutines.runBlocking { updater.check(automatic = true) }
        assertTrue("not twice for the same version", notifications.allNotifications.isEmpty())
    }

    @Test
    fun downloadAndInstallShowsProgressThenAndroidsWindow() {
        github.answers += answer(200, latestJson(newer))
        updater.checkNow()
        // The file arrives in pieces; each time Veneer asks for more, the progress shown so far is noted.
        val progress = mutableListOf<Float>()
        github.answers += file(APK) {
            object : InputStream() {
                val bytes = ByteArrayInputStream(APK)
                override fun read(): Int = bytes.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    (state as? Updater.State.Downloading)?.let { progress += it.progress }
                    return bytes.read(b, off, minOf(len, 8 * 1024))
                }
            }
        }
        updater.startUpdate()
        assertEquals("from nothing up to the whole file", listOf(0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f), progress)
        assertEquals(1, installed.size)
        assertTrue(state is Updater.State.Installing)

        // Android asks for confirmation: its window opens, and the page offers to open it again.
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        app.updaterForTest = updater
        InstallResultReceiver().onReceive(
            app,
            Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, confirm),
        )
        assertEquals(confirm.action, shadowOf(app).nextStartedActivity?.action)
        assertNotNull((state as Updater.State.Installing).confirm)

        // Cancelled in Android's window: nothing changed, and it's ready to try again without downloading twice.
        updater.onInstallResult(PackageInstaller.STATUS_FAILURE_ABORTED, null)
        assertTrue((state as Updater.State.Available).note!!.contains("cancelled"))
        updater.startUpdate()
        assertEquals("the same file, not downloaded again", 2, installed.size)
        assertEquals(installed[0], installed[1])
        app.updaterForTest = null
    }

    @Test
    fun withoutPermissionToInstallItWaitsForTheSwitchThenCarriesOn() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        github.answers += answer(200, latestJson(newer))
        updater.checkNow()
        github.answers += file(APK)
        updater.startUpdate()
        assertTrue(state is Updater.State.NeedsPermission)
        assertTrue(installed.isEmpty())
        assertEquals(UpdateProblem.Fix.AllowInstalls, UpdateProblems.installsNotAllowed.fix)

        // Back from Android's settings with the switch on.
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        updater.continueIfAllowed()
        assertEquals(1, installed.size)
        assertTrue(state is Updater.State.Installing)
    }

    @Test
    fun aDownloadThatBreaksOffOffersRetry() {
        github.answers += answer(200, latestJson(newer, size = 1000))
        updater.checkNow()
        github.answers += file(ByteArray(400), length = 1000)
        updater.startUpdate()
        assertEquals("The download was incomplete", problem.title)
        assertEquals(UpdateProblem.Fix.Retry, problem.fix)

        github.answers += file(ByteArray(1000)) {
            object : InputStream() {
                var n = 0
                override fun read(): Int = if (n++ < 300) 0 else throw SocketException("Connection reset")
            }
        }
        updater.startUpdate()
        assertEquals("The download didn't finish", problem.title)
        assertEquals(UpdateProblem.Fix.Retry, problem.fix)

        github.answers += file(ByteArray(1000))
        updater.startUpdate()
        assertEquals(1, installed.size)
    }

    @Test
    fun anUpdateSignedWithAnotherKeyIsNeverHandedToAndroid() {
        updater.inspect = { ApkFacts(app.packageName, updater.currentBuild + 1, newer, sameKey = false) }
        github.answers += answer(200, latestJson(newer))
        updater.checkNow()
        github.answers += file(APK)
        updater.startUpdate()
        assertEquals("App not installed: signed with a different key", problem.title)
        assertTrue(problem.detail.contains("uninstall Veneer"))
        assertTrue(installed.isEmpty())

        // Or a different app, or not a newer build: also stopped, with the reason.
        updater.inspect = { ApkFacts("com.example.other", 99, "1.0", sameKey = true) }
        github.answers += file(APK)
        File(app.cacheDir, "updates").deleteRecursively()
        updater.startUpdate()
        assertEquals("That download isn't Veneer", problem.title)
    }

    @Test
    fun androidsReasonsForAppNotInstalledAreSpelledOut() {
        fun reason(status: Int, message: String?) = UpdateProblems.installFailed(status, message)
        val key = reason(PackageInstaller.STATUS_FAILURE_CONFLICT, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: Package app.veneer.launcher signatures do not match")
        assertEquals("App not installed: signed with a different key", key.title)
        assertTrue(key.said!!.contains("signatures do not match"))
        assertEquals("App not installed: Android blocked it", reason(PackageInstaller.STATUS_FAILURE_BLOCKED, null).title)
        assertTrue(reason(PackageInstaller.STATUS_FAILURE_BLOCKED, null).detail.contains("Auto Blocker"))
        assertEquals("App not installed: not enough space", reason(PackageInstaller.STATUS_FAILURE_STORAGE, null).title)
        assertEquals(UpdateProblem.Fix.Retry, reason(PackageInstaller.STATUS_FAILURE_INVALID, "INSTALL_PARSE_FAILED_NOT_APK").fix)
        assertEquals("App not installed: your Veneer is newer", reason(PackageInstaller.STATUS_FAILURE_CONFLICT, "INSTALL_FAILED_VERSION_DOWNGRADE").title)
        assertEquals("App not installed", reason(PackageInstaller.STATUS_FAILURE, null).title)
        assertEquals(UpdateProblem.Fix.InstallAgain, reason(PackageInstaller.STATUS_FAILURE, null).fix)

        // The same words reach the screen.
        github.answers += answer(200, latestJson(newer))
        updater.checkNow()
        github.answers += file(APK)
        updater.startUpdate()
        updater.onInstallResult(PackageInstaller.STATUS_FAILURE_BLOCKED, "Blocked by Play Protect")
        assertEquals("App not installed: Android blocked it", problem.title)
        assertEquals("Blocked by Play Protect", problem.said)
    }

    @Test
    fun theDailyCheckIsScheduledWhileAutomaticChecksAreOn() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        app.updater.autoCheck = true
        val job = jobs.getPendingJob(UpdateCheckJob.ID)
        assertNotNull(job)
        assertTrue(job!!.isPeriodic)
        assertEquals(Updater.DAY_MS, job.intervalMillis)
        assertTrue("runs only when online", job.networkType != android.app.job.JobInfo.NETWORK_TYPE_NONE)
        assertTrue("survives a restart", job.isPersisted)
        app.updater.autoCheck = false
        assertNull(jobs.getPendingJob(UpdateCheckJob.ID))
    }

    private fun shot(name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        val image = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theUpdatesPageShowsBothVersionsCheckNowAndEachStep() {
        app.updaterForTest = updater
        github.answers += answer(200, latestJson(newer))
        val open = Intent(app, CustomizeActivity::class.java).putExtra(CustomizeActivity.EXTRA_SECTION, "updates")
        ActivityScenario.launch<CustomizeActivity>(open).use {
            compose.waitForIdle()
            // Opening the page checked right away.
            compose.onNodeWithText("Veneer ${updater.currentVersion}").assertExists()
            compose.onNodeWithText("Veneer $newer").assertExists()
            compose.onNodeWithTag("checkNow").assertIsDisplayed()
            compose.onNodeWithText("Veneer $newer is ready").assertExists()
            compose.onNodeWithTag("downloadAndInstall").assertExists()
            shot("updates-available")

            updater.setStateForPreview(Updater.State.Downloading(updater.latest.value!!, 0.42f, 1_680_000, 4_000_000))
            compose.waitForIdle()
            compose.onNodeWithText("1.7 MB of 4.0 MB").assertExists()
            shot("updates-downloading")

            updater.setStateForPreview(Updater.State.NeedsPermission(updater.latest.value!!))
            compose.waitForIdle()
            compose.onNodeWithTag("allowInstalls").assertExists()
            shot("updates-allow-installs")

            updater.setStateForPreview(
                Updater.State.Failed(UpdateProblems.installFailed(PackageInstaller.STATUS_FAILURE_BLOCKED, "INSTALL_FAILED_USER_RESTRICTED: Install blocked"), updater.latest.value),
            )
            compose.waitForIdle()
            compose.onNodeWithText("App not installed: Android blocked it").assertExists()
            compose.onNodeWithTag("updateFix").assertExists()
            compose.onNodeWithTag("updateDownloadPage").assertExists()
            shot("updates-app-not-installed")

            updater.online = { false }
            compose.onNodeWithTag("checkNow").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("No internet connection").assertExists()
            shot("updates-no-internet")

            updater.online = { true }
            github.answers += answer(200, latestJson(updater.currentVersion))
            compose.onNodeWithTag("updateFix").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("You have the newest version").assertExists()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("updatesAuto"))
            compose.onNodeWithText("Check automatically").assertExists()
            shot("updates-up-to-date")
        }
        app.updaterForTest = null
    }

    private companion object {
        /** Stands in for the APK: what's in it doesn't matter, since reading it is faked. */
        val APK = ByteArray(64 * 1024) { (it % 251).toByte() }
    }
}

