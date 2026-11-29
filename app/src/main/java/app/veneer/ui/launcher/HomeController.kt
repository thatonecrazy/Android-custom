package app.veneer.ui.launcher

import android.content.Context
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.mutableFloatStateOf
import app.veneer.ui.island.animationsOff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import android.content.Intent
import android.widget.Toast
import android.provider.MediaStore
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import app.veneer.VeneerApp
import app.veneer.apps.AppEntry
import app.veneer.apps.AppKey
import app.veneer.data.BuiltinKind
import app.veneer.data.DOCK_PAGE
import app.veneer.data.GestureAction
import app.veneer.data.HomeItem
import app.veneer.data.ItemContent
import app.veneer.data.LauncherState
import app.veneer.data.LayoutOps
import app.veneer.data.WidgetAlign
import app.veneer.data.WidgetDefaults
import app.veneer.data.WidgetStyle
import app.veneer.system.LockService
import app.veneer.system.SystemActions
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A home item being moved with a finger. */
data class DragState(
    val item: HomeItem,
    /** Where inside the item the finger landed. */
    val grabOffset: Offset,
    val itemSize: IntSize,
    val start: Offset,
    val pointer: Offset,
    val started: Boolean,
)

/** Which widget a style sheet edits: a home item, or one widget inside a stack. */
data class StyleTarget(val itemId: Long, val stackIndex: Int? = null)

/** UI state for the home screen that isn't saved: open overlays, menus and the item being dragged. */
class HomeController(val app: VeneerApp, private val touchSlop: Float) {

    val store = app.store

    /** How far the Apps screen is open: 0 closed, 1 open. It follows the finger while swiping. */
    var drawerProgress by mutableFloatStateOf(0f)
        private set

    /** Where the Apps screen is heading: open (1) or closed (0). */
    private var drawerTarget by mutableFloatStateOf(0f)

    /** True while the Apps screen is open or opening. Don't read this while composing; use [drawerShowing]. */
    val drawerOpen: Boolean get() = drawerTarget > 0f || drawerProgress > 0f

    /** [drawerOpen] for screens: it only changes when the Apps screen starts showing or is fully gone, not every frame. */
    val drawerShowing = derivedStateOf { drawerTarget > 0f || drawerProgress > 0f }

    /** True once the Apps screen is more than half open (its status bar icons apply). */
    val drawerMostlyOpen = derivedStateOf { drawerProgress > 0.5f }
    var drawerFocusSearch by mutableStateOf(false)
        private set

    /** The app whose menu is open in the Apps screen. */
    var drawerMenuApp by mutableStateOf<AppKey?>(null)

    /** The screen's coroutine scope, which has the frame clock the open and close animations run on. */
    var uiScope: CoroutineScope? = null
    private var settle: Job? = null
    var widgetPickerOpen by mutableStateOf(false)
    var homeMenuOpen by mutableStateOf(false)
    var menuItemId by mutableStateOf<Long?>(null)
    var editingApp by mutableStateOf<AppKey?>(null)
    var editingStyle by mutableStateOf<StyleTarget?>(null)
    var resizingItemId by mutableStateOf<Long?>(null)
    var openFolderId by mutableStateOf<Long?>(null)

    /** When set, the widget picker adds to this stack instead of the home screen. */
    var stackTargetId by mutableStateOf<Long?>(null)

    /** A photo widget waiting for the user to pick its picture. */
    var photoTarget by mutableStateOf<StyleTarget?>(null)

    /** The widget showing in each stack, by item id. */
    val stackPages = mutableStateMapOf<Long, Int>()

    var drag by mutableStateOf<DragState?>(null)
        private set

    var currentPage by mutableIntStateOf(0)
    var gridBounds: Rect = Rect.Zero
    var dockBounds: Rect = Rect.Zero

    private val _scrollToPage = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val scrollToPage: SharedFlow<Int> = _scrollToPage.asSharedFlow()

    val anyOverlayOpen: Boolean
        get() = drawerOpen || widgetPickerOpen || homeMenuOpen || menuItemId != null || editingApp != null ||
            editingStyle != null || resizingItemId != null || openFolderId != null

    fun openDrawer(focusSearch: Boolean = false) {
        drawerFocusSearch = focusSearch
        settleDrawer(1f)
    }

    fun closeDrawer() {
        drawerFocusSearch = false
        drawerMenuApp = null
        settleDrawer(0f)
    }

    /** Moves the Apps screen with the finger: [delta] is the share of the screen's height, positive opens. */
    fun dragDrawer(delta: Float) {
        settle?.cancel()
        drawerProgress = (drawerProgress + delta).coerceIn(0f, 1f)
        drawerTarget = drawerProgress
    }

    /**
     * The finger let go: open or close depending on how far and how fast it was moving ([velocity]
     * in screens per second, positive opens). [focusSearch] puts the cursor in search if it opens.
     */
    fun releaseDrawer(velocity: Float, focusSearch: Boolean = false) {
        val open = when {
            velocity > 1.2f -> true
            velocity < -1.2f -> false
            else -> drawerProgress > 0.5f
        }
        drawerFocusSearch = open && (focusSearch || drawerFocusSearch)
        settleDrawer(if (open) 1f else 0f, velocity)
    }

    private fun settleDrawer(target: Float, velocity: Float = 0f) {
        settle?.cancel()
        drawerTarget = target
        val scope = uiScope
        if (scope == null || animationsOff()) {
            drawerProgress = target
            return
        }
        settle = scope.launch {
            animate(drawerProgress, target, velocity, spring(dampingRatio = 1f, stiffness = 420f)) { value, _ ->
                drawerProgress = value.coerceIn(0f, 1f)
            }
        }
    }

    fun closeAll() {
        if (drawerOpen) closeDrawer()
        widgetPickerOpen = false
        homeMenuOpen = false
        menuItemId = null
        editingApp = null
        editingStyle = null
        resizingItemId = null
        openFolderId = null
        stackTargetId = null
        drag = null
    }

    /** Home pressed while already home: close whatever is open, or go back to the first page. */
    fun onHomePressed(alreadyOnHome: Boolean) {
        val hadOverlay = anyOverlayOpen
        closeAll()
        if (alreadyOnHome && !hadOverlay) _scrollToPage.tryEmit(0)
    }

    // --- Dragging -----------------------------------------------------------------------------

    fun onItemLongPress(item: HomeItem, grabOffset: Offset, pointerRoot: Offset, size: IntSize) {
        menuItemId = item.id
        drag = DragState(item, grabOffset, size, pointerRoot, pointerRoot, started = false)
    }

    /**
     * An app held in the Apps screen: its menu opens, and if the finger moves on, the Apps screen
     * gets out of the way and the app goes with the finger onto the home screen.
     */
    fun onDrawerLongPress(entry: AppEntry, grabOffset: Offset, pointerRoot: Offset, size: IntSize) {
        drawerMenuApp = entry.key
        val content = ItemContent.App(entry.key.component.flattenToString(), entry.key.userSerial)
        drag = DragState(HomeItem(NEW_ITEM_ID, NEW_ITEM_PAGE, 0, 0, 1, 1, content), grabOffset, size, pointerRoot, pointerRoot, started = false)
    }

    fun onPointerMove(position: Offset) {
        val d = drag ?: return
        if (!d.started) {
            if ((position - d.start).getDistance() > touchSlop) {
                menuItemId = null
                if (d.item.id == NEW_ITEM_ID) {
                    drawerMenuApp = null
                    closeDrawer()
                }
                drag = d.copy(pointer = position, started = true)
            }
        } else {
            drag = d.copy(pointer = position)
        }
    }

    fun onPointerUp() {
        val d = drag ?: return
        drag = null
        if (!d.started) return
        val spot = dropSpot(d, store.current) ?: return
        if (d.item.id == NEW_ITEM_ID) {
            store.update { LayoutOps.dropNew(it, d.item.content, spot) ?: it }
        } else {
            store.update { LayoutOps.drop(it, d.item.id, spot) ?: it }
        }
    }

    /** Whether the dragged item can land on [spot]: a free cell, or an app or folder to join. */
    fun canDrop(d: DragState, state: LauncherState, spot: LayoutOps.Spot): Boolean =
        if (d.item.id == NEW_ITEM_ID) LayoutOps.dropNew(state, d.item.content, spot) != null
        else LayoutOps.drop(state, d.item.id, spot) != null

    fun cancelDrag() {
        drag = null
    }

    /** Which grid cell or dock slot the dragged item would land in. */
    fun dropSpot(d: DragState, state: LauncherState): LayoutOps.Spot? {
        val t = state.theme
        val p = d.pointer
        val item = d.item
        if (t.dockEnabled && !dockBounds.isEmpty && dockBounds.contains(p)) {
            if (item.spanX != 1 || item.spanY != 1) return null
            val cw = dockBounds.width / t.dockColumns
            val col = ((p.x - dockBounds.left) / cw).toInt().coerceIn(0, t.dockColumns - 1)
            return LayoutOps.Spot(DOCK_PAGE, col, 0)
        }
        if (gridBounds.isEmpty || p.y > gridBounds.bottom + 24f) return null
        val cw = gridBounds.width / t.gridColumns
        val ch = gridBounds.height / t.gridRows
        val (col, row) = if (item.spanX == 1 && item.spanY == 1) {
            ((p.x - gridBounds.left) / cw).toInt() to ((p.y - gridBounds.top) / ch).toInt()
        } else {
            val topLeft = p - d.grabOffset
            ((topLeft.x - gridBounds.left) / cw + 0.5f).toInt() to ((topLeft.y - gridBounds.top) / ch + 0.5f).toInt()
        }
        return LayoutOps.Spot(
            currentPage,
            col.coerceIn(0, t.gridColumns - item.spanX.coerceAtMost(t.gridColumns)),
            row.coerceIn(0, t.gridRows - item.spanY.coerceAtMost(t.gridRows)),
        )
    }

    // --- Editing ------------------------------------------------------------------------------

    fun addToHome(entry: AppEntry) {
        store.update { LayoutOps.add(it, ItemContent.App(entry.key.component.flattenToString(), entry.key.userSerial), preferredPage = currentPage) }
    }

    fun addBuiltin(kind: BuiltinKind) {
        val content = ItemContent.Builtin(kind, defaultStyle(kind))
        val stack = stackTargetId
        stackTargetId = null
        if (stack != null) {
            store.update { LayoutOps.addToStack(it, stack, content) ?: it }
            stackPages[stack] = Int.MAX_VALUE // jump to the new widget
        } else {
            store.update { LayoutOps.add(it, content, kind.defaultSpanX, kind.defaultSpanY, currentPage) }
        }
    }

    /** Places a hosted widget on the home screen, or into [stack] when one was picked. */
    fun addSystemWidget(appWidgetId: Int, provider: String, spanX: Int, spanY: Int, stack: Long?) {
        val content = ItemContent.Widget(appWidgetId, provider)
        if (stack != null && store.current.items.any { it.id == stack }) {
            store.update { LayoutOps.addToStack(it, stack, content) ?: it }
            stackPages[stack] = Int.MAX_VALUE
        } else {
            store.update { LayoutOps.add(it, content, spanX, spanY, currentPage) }
        }
    }

    fun removeItem(id: Long, onWidgetRemoved: (Int) -> Unit) {
        val item = store.current.items.firstOrNull { it.id == id } ?: return
        widgetIds(item.content).forEach(onWidgetRemoved)
        store.update { LayoutOps.remove(it, id) }
    }

    /** Changes the style of one of Veneer's widgets, on its own or inside a stack. */
    fun updateBuiltinStyle(target: StyleTarget, transform: (WidgetStyle) -> WidgetStyle) = store.update { s ->
        val item = s.items.firstOrNull { it.id == target.itemId } ?: return@update s
        when (val c = item.content) {
            is ItemContent.Builtin -> LayoutOps.updateContent(s, item.id, c.copy(style = transform(c.style)))
            is ItemContent.Stack -> {
                val index = target.stackIndex ?: return@update s
                val child = c.widgets.getOrNull(index) as? ItemContent.Builtin ?: return@update s
                LayoutOps.updateStackChild(s, item.id, index, child.copy(style = transform(child.style)))
            }
            else -> s
        }
    }

    fun removeFromStack(itemId: Long, index: Int, onWidgetRemoved: (Int) -> Unit) {
        var removed: ItemContent? = null
        store.update { s -> LayoutOps.removeFromStack(s, itemId, index).also { removed = it.second }.first }
        removed?.let { widgetIds(it).forEach(onWidgetRemoved) }
        stackPages[itemId] = (index - 1).coerceAtLeast(0)
    }

    /** Splits a folder back into separate apps on the home screen. */
    fun ungroupFolder(itemId: Long) {
        store.update { s ->
            val folder = s.items.firstOrNull { it.id == itemId }?.content as? ItemContent.Folder ?: return@update s
            var next = s
            folder.apps.drop(1).forEach { app -> next = LayoutOps.removeFromFolder(next, itemId, app.id, toHome = true, page = currentPage) }
            next
        }
    }

    /** Runs whatever the user picked for a home screen gesture. */
    fun perform(action: GestureAction, gesture: String, context: Context, actions: LauncherActions) {
        when (action) {
            GestureAction.None -> Unit
            GestureAction.AppList -> openDrawer()
            GestureAction.Search -> openDrawer(focusSearch = true)
            GestureAction.Notifications -> SystemActions.expandNotifications(context)
            GestureAction.QuickSettings -> SystemActions.expandQuickSettings(context)
            GestureAction.Customize -> actions.openCustomize()
            GestureAction.LockScreen -> if (!LockService.lock()) {
                Toast.makeText(context, "Turn on \"Veneer screen lock\" to lock with a gesture", Toast.LENGTH_LONG).show()
                LockService.openSettings(context)
            }
            GestureAction.OpenApp -> {
                val id = store.current.theme.gestureApps[gesture]
                val key = id?.let { AppKey.parse(it) }
                if (key != null) actions.launch(key) else actions.openCustomize("home")
            }
        }
    }

    fun addPage() {
        store.update { LayoutOps.addPage(it) }
        _scrollToPage.tryEmit(store.current.pageCount - 1)
    }

    fun removePage(page: Int, onWidgetRemoved: (Int) -> Unit) {
        store.current.items.filter { it.page == page }.forEach { item ->
            (item.content as? ItemContent.Widget)?.let { onWidgetRemoved(it.appWidgetId) }
        }
        store.update { LayoutOps.removePage(it, page) }
    }

    /** Fills an empty home screen with a clock, a search bar and the phone's main apps. */
    fun setupDefaultLayout() {
        val apps = app.apps
        val dockIntents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY),
        )
        val homeIntents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            Intent(android.provider.Settings.ACTION_SETTINGS),
        )
        val used = HashSet<String>()
        fun resolve(intents: List<Intent>) = intents.mapNotNull { apps.appForIntent(it) }.filter { used.add(it.key.id) }
        val dockApps = resolve(dockIntents)
        val ownEntry = apps.apps.value.firstOrNull { it.packageName == app.packageName }?.also { used.add(it.key.id) }
        val homeApps = (resolve(homeIntents) + listOfNotNull(ownEntry)).take(4)

        store.update { s0 ->
            if (s0.firstRunDone) return@update s0
            var s = s0
            val t = s.theme
            s = LayoutOps.addAt(
                s, ItemContent.Builtin(BuiltinKind.ClockDate, defaultStyle(BuiltinKind.ClockDate)),
                LayoutOps.Spot(0, 0, 0), t.gridColumns, 2,
            )
            homeApps.forEachIndexed { i, e ->
                s = LayoutOps.addAt(
                    s, ItemContent.App(e.key.component.flattenToString(), e.key.userSerial),
                    LayoutOps.Spot(0, i % t.gridColumns, t.gridRows - 2 - i / t.gridColumns), 1, 1,
                )
            }
            s = LayoutOps.addAt(
                s, ItemContent.Builtin(BuiltinKind.Search, defaultStyle(BuiltinKind.Search)),
                LayoutOps.Spot(0, 0, t.gridRows - 1), t.gridColumns, 1,
            )
            dockApps.take(t.dockColumns).forEachIndexed { i, e ->
                s = LayoutOps.addAt(s, ItemContent.App(e.key.component.flattenToString(), e.key.userSerial), LayoutOps.Spot(DOCK_PAGE, i, 0), 1, 1)
            }
            LayoutOps.reflow(s.copy(firstRunDone = true))
        }
    }

    companion object {
        fun defaultStyle(kind: BuiltinKind): WidgetStyle = WidgetDefaults.style(kind)

        /** An app being dragged out of the Apps screen isn't on the home screen yet. */
        const val NEW_ITEM_ID = -1L
        const val NEW_ITEM_PAGE = -1000

        /** Every hosted widget id inside an item, so they can be released when it goes away. */
        fun widgetIds(content: ItemContent): List<Int> = when (content) {
            is ItemContent.Widget -> listOf(content.appWidgetId)
            is ItemContent.Stack -> content.widgets.flatMap(::widgetIds)
            else -> emptyList()
        }
    }
}
