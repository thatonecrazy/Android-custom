package app.veneer.ui.launcher

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import app.veneer.data.forApp
import app.veneer.icons.iconSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.veneer.apps.AppKey
import app.veneer.data.BarIcons
import app.veneer.data.ItemContent
import app.veneer.data.LayoutOps
import app.veneer.system.NotificationDotsService
import app.veneer.system.WidgetPhotos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import app.veneer.ui.common.EdgeGlowOverlay
import app.veneer.ui.common.EdgeGlowTriggers
import app.veneer.ui.common.EditAppScreen
import app.veneer.ui.theme.LauncherTheme

@Composable
fun LauncherRoot(controller: HomeController, actions: LauncherActions) {
    val app = controller.app
    val state by app.store.state.collectAsStateWithLifecycle()
    val apps by app.apps.apps.collectAsStateWithLifecycle()
    val loaded by app.apps.loaded.collectAsStateWithLifecycle()
    val importedFonts by app.fonts.imported.collectAsStateWithLifecycle()
    val theme = state.theme
    val font = remember(theme.fontId, importedFonts) { app.fonts.family(theme.fontId) }
    val appMap = remember(apps) { apps.associateBy { it.key.id } }
    // The open and close animations run on this screen's frame clock.
    controller.uiScope = rememberCoroutineScope()

    // The Apps screen's lists: sorted when apps change (an install, removal or update), not on every open.
    var showHidden by remember { mutableStateOf(false) }
    val lists = remember(apps, state.overrides, state.drawerOrder, showHidden) { drawerLists(apps, state.overrides, state.drawerOrder, showHidden) }
    // New apps join the end of your custom order, and keep that place from then on.
    LaunchedEffect(lists.order, loaded) {
        if (loaded && apps.isNotEmpty() && lists.order != app.store.current.drawerOrder) {
            app.store.update { it.copy(drawerOrder = lists.order) }
        }
    }
    // Every icon the Apps screen shows is drawn ahead of time, at the size it shows it, so none pops in.
    val screenWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }.takeIf { it > 0.dp } ?: 400.dp
    val drawerIcon = drawerIconSize(theme, screenWidth)
    val drawerIconPx = with(LocalDensity.current) { drawerIcon.roundToPx() }
    LaunchedEffect(apps, state.overrides, theme.iconSpec(), theme.iconPack, drawerIconPx) {
        withContext(Dispatchers.Default) {
            for (entry in apps) {
                val o = state.overrides[entry.key.id]
                if (o?.hidden == true) continue
                runCatching { app.icons.appIcon(entry, o?.icon, theme.forApp(o), drawerIconPx) }
            }
        }
    }

    // First launch: build a starter home screen once the app list is known.
    LaunchedEffect(loaded, state.firstRunDone) {
        if (loaded && !state.firstRunDone) controller.setupDefaultLayout()
    }

    // Drop shortcuts to apps that were uninstalled, on the home screen and inside folders.
    LaunchedEffect(appMap, loaded) {
        if (!loaded || appMap.isEmpty()) return@LaunchedEffect
        val placed = app.store.current.items.flatMap { item ->
            when (val c = item.content) {
                is ItemContent.App -> listOf(c.id)
                is ItemContent.Folder -> c.apps.map { it.id }
                else -> emptyList()
            }
        }
        val gone = placed.filter { id ->
            if (appMap.containsKey(id)) return@filter false
            val key = AppKey.parse(id) ?: return@filter true
            app.apps.userSerialIsMain(key.userSerial) && !app.apps.isInstalled(key)
        }.toSet()
        if (gone.isNotEmpty()) app.store.update { LayoutOps.removeApps(it, gone) }
    }

    val notificationCounts by NotificationDotsService.counts.collectAsStateWithLifecycle()

    // Opening Veneer looks for a new version (at most every half hour): the first time once the home
    // screen has settled, then each time the home screen comes back.
    var firstStart by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        app.updater.checkOnOpen(afterMs = if (firstStart) 8_000L else 1_500L)
        firstStart = false
    }

    // Picking the picture for a photo widget.
    val context = LocalContext.current
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = controller.photoTarget
        controller.photoTarget = null
        if (uri != null && target != null) app.scope.launch {
            val name = WidgetPhotos.save(context, uri) ?: return@launch
            controller.updateBuiltinStyle(target) { it.copy(image = name) }
        }
    }
    LaunchedEffect(controller.photoTarget) {
        if (controller.photoTarget != null) pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    EdgeGlowTriggers(theme)

    // Status bar: hidden or shown, with light or dark icons. Its own small piece, so the Apps screen
    // passing halfway (where the icons switch) doesn't rebuild the rest.
    StatusBarLook(controller, theme)

    // The wallpaper blurs as the Apps screen opens, using Android's own blur behind the window when it can.
    val view = LocalView.current
    val windowBlur = rememberWindowBlur()
    val blurPx = with(LocalDensity.current) { 34.dp.roundToPx() }
    LaunchedEffect(view, windowBlur, theme.drawerBlur) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT < 31 || !windowBlur) return@LaunchedEffect
        snapshotFlow { if (theme.drawerBlur) (controller.drawerProgress * blurPx).roundToInt() else 0 }
            .distinctUntilChanged()
            .collect { radius -> runCatching { window.setBackgroundBlurRadius(radius) } }
    }

    // The home screen is the bottom of the stack: back only closes things.
    BackHandler { controller.closeAll() }

    LauncherTheme(theme, font) {
      CompositionLocalProvider(LocalNotificationCounts provides notificationCounts, LocalAppLooks provides state.overrides) {
        Box(
            Modifier
                .fillMaxSize()
                .trackDrags(controller),
        ) {
            if (theme.wallpaperDim > 0f) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = theme.wallpaperDim.coerceIn(0f, 0.9f))))
            }
            // The home screen fades as the Apps screen comes up with the finger. While the Apps screen
            // shows, the home screen underneath is switched off, for touch and for TalkBack: a tap that
            // misses everything on the Apps screen never opens an app from the dock or the home screen.
            val showing by controller.drawerShowing
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - controller.drawerProgress }
                    .then(if (showing) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                HomeScreen(controller, actions, state, appMap)
            }
            if (showing) Box(Modifier.fillMaxSize().solidToTouches())
            // Built once and kept: opening only slides and fades it, so nothing reloads.
            if (loaded) {
                AppDrawer(
                    controller, actions, state, lists, drawerIcon, windowBlur, showHidden, { showHidden = it },
                    Modifier
                        .graphicsLayer {
                            // Read here, while drawing, so following the finger never rebuilds anything.
                            val p = controller.drawerProgress
                            alpha = p
                            // Fully closed it moves off the screen, so it can't take a touch.
                            translationY = if (p <= 0f) size.height else (1f - p) * size.height * 0.12f
                        }
                        // Closed, it's invisible to TalkBack too.
                        .then(if (showing) Modifier else Modifier.clearAndSetSemantics { }),
                )
            }
            DragGhost(controller, state, appMap)
            FolderPopup(controller, actions, state, appMap)
            if (controller.widgetPickerOpen) WidgetPicker(controller, actions)
            if (controller.homeMenuOpen) HomeMenuSheet(controller, actions)
            controller.editingStyle?.let { WidgetStyleSheet(controller, it) }
            controller.resizingItemId?.let { ResizeDialog(controller, it) }
            EdgeGlowOverlay()
            controller.editingApp?.let { key ->
                val entry = appMap[key.id]
                if (entry != null) {
                    EditAppScreen(entry) { controller.editingApp = null }
                } else {
                    LaunchedEffect(key) { controller.editingApp = null }
                }
            }
        }
      }
    }
}

/** The status bar as the home screen and the Apps screen want it: hidden, light or dark icons. */
@Composable
private fun StatusBarLook(controller: HomeController, theme: app.veneer.data.ThemeConfig) {
    val view = LocalView.current
    val appsShowing by controller.drawerMostlyOpen
    val darkIcons = if (appsShowing) Color(theme.drawerBg).luminance() > 0.5f else theme.statusBarIcons == BarIcons.Dark
    LaunchedEffect(theme.hideStatusBar, darkIcons) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = darkIcons
        bars.isAppearanceLightNavigationBars = darkIcons
        if (theme.hideStatusBar) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            bars.show(WindowInsetsCompat.Type.statusBars())
        }
    }
}
