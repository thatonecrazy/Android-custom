package app.veneer

import app.veneer.data.DRAWER_DIM
import app.veneer.data.HomeItem
import app.veneer.data.IslandConfig
import app.veneer.data.ItemContent
import app.veneer.data.LauncherState
import app.veneer.data.OLD_DRAWER_BG
import app.veneer.data.StateStore
import app.veneer.data.ThemeConfig
import app.veneer.data.VeneerJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Settings saved by Veneer 2.0 load in 2.1 with the home screen as it was. */
class SavedStateTest {

    private val items = listOf(
        HomeItem(1, 0, 0, 0, 1, 1, ItemContent.App("com.example.maps/.Main", 0)),
        HomeItem(2, 1, 2, 3, 1, 1, ItemContent.App("com.example.mail/.Main", 0)),
    )

    /** The same settings as 2.0 wrote them: fields since removed, and none of the new ones. */
    private fun savedBy20(): String {
        val now = LauncherState(
            theme = ThemeConfig(drawerBg = OLD_DRAWER_BG),
            pageCount = 2,
            items = items,
            savedThemes = listOf(ThemeConfig(drawerBg = OLD_DRAWER_BG, accent = 0xFF00AA88.toInt())),
            island = IslandConfig(enabled = true),
            nextId = 3,
            firstRunDone = true,
        )
        val json = VeneerJson.encodeToJsonElement(LauncherState.serializer(), now).jsonObject
        fun JsonObject.edit(remove: List<String>, add: Map<String, Int>) =
            JsonObject(toMutableMap().apply { remove.forEach { remove(it) }; add.forEach { (k, v) -> put(k, JsonPrimitive(v)) } })
        val theme = json.getValue("theme").jsonObject.edit(listOf("drawerGrid", "drawerSort", "drawerBlur"), mapOf("drawerColumns" to 5))
        val island = json.getValue("island").jsonObject.edit(listOf("nudgeXDp", "nudgeYDp", "tapAction", "longPressAction", "hideInFullScreen"), mapOf("offsetYDp" to 9, "offsetXDp" to 2))
            .let { JsonObject(it + ("idlePill" to JsonPrimitive(false))) }
        val old = JsonObject(json.toMutableMap().apply {
            put("theme", theme)
            put("island", island)
            put("savedThemes", kotlinx.serialization.json.JsonArray(listOf(theme)))
            remove("drawerOrder")
        })
        return old.toString()
    }

    @Test
    fun settingsFromTheLastVersionLoadWithTheHomeScreenAsItWas() {
        val dir = Files.createTempDirectory("veneer").toFile()
        val file = File(dir, "state.json").apply { writeText(savedBy20()) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val loaded = StateStore(file, scope).current
            assertEquals(items, loaded.items)
            assertEquals(2, loaded.pageCount)
            assertTrue("the island stays on", loaded.island.enabled)
            assertTrue(loaded.firstRunDone)
            // The old solid Apps screen background gives way to the dimmed, blurred wallpaper.
            assertEquals(DRAWER_DIM, loaded.theme.drawerBg)
            assertEquals(DRAWER_DIM, loaded.savedThemes.single().drawerBg)
            // New settings start at their defaults.
            assertEquals(ThemeConfig().drawerGrid, loaded.theme.drawerGrid)
            assertEquals(ThemeConfig().drawerSort, loaded.theme.drawerSort)
            assertEquals(IslandConfig().tapAction, loaded.island.tapAction)
            assertTrue(loaded.drawerOrder.isEmpty())
            // A 2.0 backup restores the same way.
            val store = StateStore(File(dir, "fresh.json"), scope)
            store.importJson(savedBy20())
            assertEquals(items.map { it.content }, store.current.items.map { it.content })
            assertEquals(DRAWER_DIM, store.current.theme.drawerBg)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun aBackgroundYouPickedIsKept() {
        val mine = 0xCC223344.toInt()
        val dir = Files.createTempDirectory("veneer").toFile()
        val file = File(dir, "state.json")
        file.writeText(VeneerJson.encodeToString(LauncherState.serializer(), LauncherState(theme = ThemeConfig(drawerBg = mine))))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            assertEquals(mine, StateStore(file, scope).current.theme.drawerBg)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
