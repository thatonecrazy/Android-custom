package app.veneer.ui.launcher

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.veneer.apps.AppEntry
import app.veneer.apps.normalizeForSearch
import app.veneer.data.AppOverride
import app.veneer.data.DrawerGrid
import app.veneer.data.DrawerSort
import app.veneer.data.LauncherState
import app.veneer.data.ThemeConfig
import app.veneer.system.CurrentWallpaper
import app.veneer.system.SystemActions
import app.veneer.ui.island.blurredCopy
import app.veneer.ui.theme.LocalThemeFont
import app.veneer.ui.theme.Vivid
import app.veneer.util.Calculator
import app.veneer.veneer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import kotlin.math.roundToInt

/**
 * The Apps screen's two orders, worked out when the apps change (an install, removal or update),
 * not each time the screen opens.
 */
@Immutable
class DrawerLists(
    /** Your own order: apps you've placed keep their spot, new ones go at the end. */
    val custom: List<AppEntry>,
    val alphabetical: List<AppEntry>,
    /** The name shown for each app, by id: its new name if you gave it one. */
    val labels: Map<String, String>,
    /** Every app's id in the custom order, hidden ones included, for saving. */
    val order: List<String>,
)

/** Builds both orders. [order] is the saved custom order; apps missing from it go at the end, A to Z. */
fun drawerLists(apps: List<AppEntry>, overrides: Map<String, AppOverride>, order: List<String>, showHidden: Boolean): DrawerLists {
    val collator = Collator.getInstance()
    val labels = apps.associate { it.key.id to (overrides[it.key.id]?.label ?: it.label) }
    val byName = apps.sortedWith { a, b -> collator.compare(labels[a.key.id], labels[b.key.id]) }
    val byId = apps.associateBy { it.key.id }
    val known = order.filter { it in byId }
    val placed = known.toHashSet()
    val fullOrder = known + byName.map { it.key.id }.filter { it !in placed }
    fun shown(e: AppEntry) = showHidden || overrides[e.key.id]?.hidden != true
    return DrawerLists(
        custom = fullOrder.mapNotNull { byId[it] }.filter(::shown),
        alphabetical = byName.filter(::shown),
        labels = labels,
        order = fullOrder,
    )
}

/** Apps whose name contains [query], those starting with it first. */
fun searchApps(lists: DrawerLists, query: String): List<AppEntry> {
    val q = normalizeForSearch(query.trim())
    if (q.isEmpty()) return lists.alphabetical
    val matches = lists.alphabetical.filter { normalizeForSearch(lists.labels[it.key.id].orEmpty()).contains(q) }
    return matches.sortedBy { if (normalizeForSearch(lists.labels[it.key.id].orEmpty()).startsWith(q)) 0 else 1 }
}

/** How big icons are in the Apps screen for a screen [width] wide: the chosen size, smaller if a column is too narrow. */
fun drawerIconSize(theme: ThemeConfig, width: Dp): Dp =
    minOf(theme.iconSizeDp.dp, 60.dp, (width - 24.dp) / theme.drawerGrid.columns - 22.dp).coerceAtLeast(32.dp)

/** Whether Android can blur what's behind a window right now (Android 12+, and not turned off to save power). */
@Composable
fun rememberWindowBlur(): Boolean {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 31) return false
    val wm = remember { context.getSystemService(WindowManager::class.java) }
    var enabled by remember { mutableStateOf(runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)) }
    DisposableEffect(wm) {
        val listener = java.util.function.Consumer<Boolean> { enabled = it }
        runCatching { wm.addCrossWindowBlurEnabledListener(ContextCompat.getMainExecutor(context), listener) }
        onDispose { runCatching { wm.removeCrossWindowBlurEnabledListener(listener) } }
    }
    return enabled
}

/** Counts how often the Apps screen is rebuilt, so a test can check it isn't rebuilt while it follows a swipe. */
internal object DrawerDebug {
    @Volatile
    var compositions = 0
}

/**
 * The Apps screen, like Samsung's: your wallpaper blurred and dimmed behind a grid of apps in
 * pages (custom order) or one A to Z list, with search at the bottom. It's built once and kept,
 * so opening it is only a slide; [LauncherRoot] moves it with [HomeController.drawerProgress].
 */
@Composable
fun AppDrawer(
    controller: HomeController,
    actions: LauncherActions,
    state: LauncherState,
    lists: DrawerLists,
    iconSize: Dp,
    windowBlur: Boolean,
    showHidden: Boolean,
    onShowHidden: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = state.theme
    val context = LocalContext.current
    val fg = Color(theme.drawerTextColor)
    val font = LocalThemeFont.current
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val grid = theme.drawerGrid
    val open by controller.drawerShowing
    SideEffect { DrawerDebug.compositions++ }

    fun close() {
        keyboard?.hide()
        controller.closeDrawer()
    }
    BackHandler(enabled = open) { if (query.isNotEmpty()) query = "" else close() }
    // Closed: start fresh next time, on the same page.
    LaunchedEffect(open) {
        if (!open) {
            query = ""
            keyboard?.hide()
        }
    }
    LaunchedEffect(controller.drawerFocusSearch) {
        if (controller.drawerFocusSearch) runCatching { focus.requestFocus() }
    }

    BoxWithConstraints(modifier.fillMaxSize().testTag("appsScreen")) {
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
        // Pulling the screen down closes it, following the finger; flinging decides.
        val pullToClose = remember(controller, heightPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    // Partly closed: moving up opens it again before the list scrolls.
                    if (available.y < 0 && controller.drawerProgress < 1f) {
                        controller.dragDrawer(-available.y / heightPx)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0) {
                        controller.dragDrawer(-available.y / heightPx)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (controller.drawerProgress < 1f) {
                        controller.releaseDrawer(-available.y / heightPx)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }
        val pull = Modifier.draggable(
            rememberDraggableState { dy -> controller.dragDrawer(-dy / heightPx) },
            Orientation.Vertical,
            onDragStopped = { v -> controller.releaseDrawer(-v / heightPx) },
        )

        // The wallpaper, blurred: Android blurs it behind the window when it can; otherwise a soft copy, when Veneer has one.
        if (theme.drawerBlur && !windowBlur) BlurredWallpaperCopy()
        // Its background takes every touch that misses the apps and the search bar, so none goes through.
        Box(Modifier.fillMaxSize().background(Color(theme.drawerBg)).solidToTouches())

        // Clear of the status bar, the navigation bar or gesture area at the bottom, and the keyboard.
        val clear = WindowInsets.systemBars
            .union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))
            .union(WindowInsets.ime)
        Column(Modifier.fillMaxSize().windowInsetsPadding(clear)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val pagerState = rememberPagerState { pagesFor(lists.custom.size, grid) }
                when {
                    query.isNotBlank() -> SearchResults(controller, actions, state, lists, query, iconSize, fg, pullToClose)
                    theme.drawerSort == DrawerSort.Custom -> AppPages(controller, actions, state, lists, pagerState, iconSize, fg, pull)
                    else -> AlphabeticalApps(controller, actions, state, lists, iconSize, fg, pullToClose)
                }
                if (query.isBlank() && theme.drawerSort == DrawerSort.Custom) {
                    PageDots(pagerState, fg, Modifier.align(Alignment.BottomCenter))
                }
            }
            SearchBar(
                query, { query = it }, fg, font, focus,
                count = lists.alphabetical.size,
                onGo = {
                    val first = searchApps(lists, query).firstOrNull()
                    if (first != null) {
                        actions.launch(first.key)
                        close()
                    } else if (query.isNotBlank()) {
                        SystemActions.webSearch(context, query)
                    }
                },
                menu = { dismiss ->
                    DrawerMenu(state, showHidden, onShowHidden, controller, actions, dismiss)
                },
            )
        }
    }
}

private fun pagesFor(count: Int, grid: DrawerGrid): Int = ((count + grid.columns * grid.rows - 1) / (grid.columns * grid.rows)).coerceAtLeast(1)

/** Custom order: pages of apps you swipe left and right through. */
@Composable
private fun AppPages(
    controller: HomeController,
    actions: LauncherActions,
    state: LauncherState,
    lists: DrawerLists,
    pagerState: PagerState,
    iconSize: Dp,
    fg: Color,
    modifier: Modifier,
) {
    val grid = state.theme.drawerGrid
    val pages = remember(lists.custom, grid) { lists.custom.chunked(grid.columns * grid.rows) }
    HorizontalPager(
        state = pagerState,
        // The pages next to the one showing stay ready, so swiping never waits for them.
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize().then(modifier).testTag("appPages"),
        key = { it },
    ) { page ->
        val apps = pages.getOrNull(page).orEmpty()
        AppGridPage(grid.columns, grid.rows, Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp)) {
            apps.forEach { entry ->
                DrawerApp(entry, lists.labels[entry.key.id].orEmpty(), controller, actions, state, iconSize, fg)
            }
        }
    }
}

/** A page of the Apps screen: apps in reading order on a fixed grid. */
@Composable
private fun AppGridPage(columns: Int, rows: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val cw = constraints.maxWidth / columns
        val ch = constraints.maxHeight / rows
        val placeables = measurables.map { it.measure(Constraints.fixed(cw, ch)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p -> p.place((i % columns) * cw, (i / columns) * ch) }
        }
    }
}

@Composable
private fun PageDots(pagerState: PagerState, fg: Color, modifier: Modifier) {
    if (pagerState.pageCount < 2) return
    Row(modifier.padding(bottom = 6.dp).testTag("appPageDots"), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        repeat(pagerState.pageCount) { i ->
            val selected = i == pagerState.currentPage
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(if (selected) 8.dp else 6.dp)
                    .clip(CircleShape)
                    .background(if (selected) fg else fg.copy(alpha = 0.4f)),
            )
        }
    }
}

/** Alphabetical order: every app A to Z in one list you scroll down. */
@Composable
private fun AlphabeticalApps(
    controller: HomeController,
    actions: LauncherActions,
    state: LauncherState,
    lists: DrawerLists,
    iconSize: Dp,
    fg: Color,
    pullToClose: NestedScrollConnection,
) {
    val grid = state.theme.drawerGrid
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cellHeight = (maxHeight - 36.dp) / grid.rows
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = rememberLazyGridState(),
            modifier = Modifier.fillMaxSize().nestedScroll(pullToClose).padding(horizontal = 12.dp).testTag("appList"),
        ) {
            items(lists.alphabetical, key = { it.key.id }) { entry ->
                Box(Modifier.height(cellHeight)) {
                    DrawerApp(entry, lists.labels[entry.key.id].orEmpty(), controller, actions, state, iconSize, fg)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SearchResults(
    controller: HomeController,
    actions: LauncherActions,
    state: LauncherState,
    lists: DrawerLists,
    query: String,
    iconSize: Dp,
    fg: Color,
    pullToClose: NestedScrollConnection,
) {
    val context = LocalContext.current
    val theme = state.theme
    val results = remember(lists, query) { searchApps(lists, query) }
    val math = remember(query) { if (Calculator.looksLikeMath(query)) Calculator.evaluate(query) else null }
    LazyVerticalGrid(
        columns = GridCells.Fixed(theme.drawerGrid.columns),
        modifier = Modifier.fillMaxSize().nestedScroll(pullToClose).padding(horizontal = 12.dp).testTag("searchResults"),
    ) {
        if (math != null) {
            item(span = { GridItemSpan(maxLineSpan) }) { CalculatorResult(query, math, fg, Color(theme.accent)) }
        }
        items(results, key = { it.key.id }) { entry ->
            Box(Modifier.padding(vertical = 10.dp)) {
                DrawerApp(entry, lists.labels[entry.key.id].orEmpty(), controller, actions, state, iconSize, fg)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { SystemActions.webSearch(context, query) }
                    .padding(horizontal = 12.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Color(theme.accent))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Search the web for \"${query.trim()}\"",
                    color = fg,
                    style = TextStyle(fontFamily = LocalThemeFont.current, fontSize = 15.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The search field at the bottom, with the ⋮ menu beside it. */
@Composable
private fun SearchBar(
    query: String,
    onQuery: (String) -> Unit,
    fg: Color,
    font: androidx.compose.ui.text.font.FontFamily,
    focus: FocusRequester,
    count: Int,
    onGo: () -> Unit,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(fg.copy(alpha = 0.14f))
                // A tap anywhere on the bar (the magnifier, the edges, above or below the text) starts typing.
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Search apps") {
                    runCatching { focus.requestFocus() }
                    keyboard?.show()
                }
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("appSearch"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = fg.copy(alpha = 0.75f))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search $count apps", color = fg.copy(alpha = 0.6f), style = TextStyle(fontFamily = font, fontSize = 16.sp), maxLines = 1)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = font, fontSize = 16.sp, color = fg),
                    cursorBrush = SolidColor(fg),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("appSearchField"),
                )
            }
            if (query.isNotEmpty()) {
                Icon(Icons.Filled.Close, contentDescription = "Clear", tint = fg.copy(alpha = 0.75f), modifier = Modifier.size(20.dp).clickable { onQuery("") })
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = fg) }
            FriendlyMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) { menu { menuOpen = false } }
        }
    }
}

/** ⋮: Sort (custom or A to Z), hidden apps, and the Apps screen's settings. */
@Composable
private fun DrawerMenu(
    state: LauncherState,
    showHidden: Boolean,
    onShowHidden: (Boolean) -> Unit,
    controller: HomeController,
    actions: LauncherActions,
    dismiss: () -> Unit,
) {
    val store = controller.app.store
    val sort = state.theme.drawerSort
    Text("Sort", style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp))
    DrawerSort.entries.forEach { option ->
        MenuRow(
            option.label + if (option == sort) "  ✓" else "",
            if (option == DrawerSort.Custom) Icons.Filled.ViewModule else Icons.Filled.SortByAlpha,
            Vivid.Blue,
        ) {
            store.updateTheme { it.copy(drawerSort = option) }
            dismiss()
        }
    }
    MenuRow(if (showHidden) "Don't show hidden apps" else "Show hidden apps", Icons.Filled.Visibility, Vivid.Amber) {
        onShowHidden(!showHidden)
        dismiss()
    }
    MenuRow("Settings", Icons.Filled.Settings, Vivid.Pink) {
        dismiss()
        controller.closeDrawer()
        actions.openCustomize("drawer")
    }
}

/**
 * One app in the Apps screen. Tap opens it; hold opens its menu, and moving the finger on
 * carries it onto the home screen.
 */
@Composable
private fun DrawerApp(
    entry: AppEntry,
    label: String,
    controller: HomeController,
    actions: LauncherActions,
    state: LauncherState,
    iconSize: Dp,
    fg: Color,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val override = state.overrides[entry.key.id]
    val hidden = override?.hidden == true
    // Where the app is, kept without listening to every frame of the slide.
    val where = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val menuOpen = controller.drawerMenuApp == entry.key
    Box(
        Modifier
            .fillMaxSize()
            .onPlaced { where[0] = it }
            .pointerInput(entry.key) {
                detectTapGestures(
                    onTap = {
                        val r = where[0]?.takeIf { it.isAttached }?.boundsInWindow()
                        actions.launch(entry.key, r?.let { android.graphics.Rect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt()) })
                        controller.closeDrawer()
                    },
                    onLongPress = { offset ->
                        val c = where[0]?.takeIf { it.isAttached } ?: return@detectTapGestures
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        controller.onDrawerLongPress(entry, offset, c.localToRoot(offset), c.size)
                    },
                )
            }
            .testTag("app-${entry.label}"),
        contentAlignment = Alignment.Center,
    ) {
        AppTile(
            entry, label, override?.icon, iconSize,
            showLabel = state.theme.showDrawerLabels, labelColor = if (hidden) fg.copy(alpha = 0.5f) else fg,
        )
        // Only the app that was held builds a menu.
        if (menuOpen) {
            FriendlyMenu(expanded = true, onDismissRequest = { controller.drawerMenuApp = null }) {
                ShortcutMenuRows(entry.key, controller) {
                    controller.drawerMenuApp = null
                    controller.closeDrawer()
                }
                MenuRow("Add to home screen", Icons.Filled.AddCircle, Vivid.Green) {
                    controller.drawerMenuApp = null
                    controller.addToHome(entry)
                    controller.closeDrawer()
                }
                MenuRow("Edit icon and name", Icons.Filled.Edit, Vivid.Violet) {
                    controller.drawerMenuApp = null
                    controller.editingApp = entry.key
                }
                MenuRow(if (hidden) "Unhide" else "Hide from the Apps screen", Icons.Filled.VisibilityOff, Vivid.Amber) {
                    controller.drawerMenuApp = null
                    context.veneer.store.updateOverride(entry.key.id) { it.copy(hidden = !hidden) }
                }
                MenuRow("App info", Icons.Filled.Info, Vivid.Blue) {
                    controller.drawerMenuApp = null
                    controller.app.apps.openAppInfo(entry.key)
                }
                MenuRow("Uninstall", Icons.Filled.Delete, Vivid.Coral) {
                    controller.drawerMenuApp = null
                    controller.app.apps.uninstall(entry.key)
                }
            }
        }
    }
}

/** When Android can't blur behind the window, the wallpaper copy Veneer keeps, blurred, stands in. */
@Composable
private fun BlurredWallpaperCopy() {
    val context = LocalContext.current
    val changes by CurrentWallpaper.changes.collectAsState()
    val picture by produceState<ImageBitmap?>(null, changes) {
        value = withContext(Dispatchers.IO) { CurrentWallpaper.load(context, 360)?.asImageBitmap()?.let { blurredCopy(it) } }
    }
    picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}

/** The answer to a sum typed into search. Tap to copy it. */
@Composable
private fun CalculatorResult(query: String, value: Double, fg: Color, accent: Color) {
    val clipboard = LocalContext.current.getSystemService(android.content.ClipboardManager::class.java)
    val text = Calculator.format(value)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(accent.copy(alpha = 0.18f))
            .clickable { clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Result", text)) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(query.trim(), color = fg.copy(alpha = 0.7f), style = TextStyle(fontSize = 14.sp, fontFamily = LocalThemeFont.current))
            Text("= $text", color = fg, style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = LocalThemeFont.current))
        }
        Text("Tap to copy", color = accent, style = TextStyle(fontSize = 12.sp))
    }
}
