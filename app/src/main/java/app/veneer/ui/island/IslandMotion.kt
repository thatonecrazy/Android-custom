package app.veneer.ui.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * How the island changes shape: one smooth motion with no overshoot, about 300 ms in all. The
 * old contents fade out ([CONTENT_OUT_MS]), the island grows or shrinks ([RESIZE_MS]), and the new
 * contents fade in over the end of it.
 */
internal object IslandMotion {
    const val CONTENT_OUT_MS = 60
    const val RESIZE_MS = 240
    const val CONTENT_IN_DELAY_MS = 120L
    const val CONTENT_IN_MS = 120

    /** The drop-down unfolding, and folding away. */
    const val PANEL_MS = 300

    /** Growing: quick to start, gentle to land. */
    val grow: Easing = FastOutSlowInEasing

    /** Shrinking: the same curve played backwards, so folding is the opening in reverse. */
    val shrink: Easing = Easing { t -> 1f - FastOutSlowInEasing.transform(1f - t) }
}

/**
 * The island's size while it changes. [visible] is the shape on screen, frame by frame; [bounds]
 * is the room the island takes, which is what sizes its window. The room changes only twice per
 * change: to the bigger size as soon as the island starts to grow, and to the smaller one once it
 * has finished shrinking. So the window is resized once, and the island moves inside it at the
 * screen's full speed, instead of the window being resized on every frame (which made the
 * island stutter and flicker).
 */
@Stable
internal class IslandSize {
    private var anim: Animatable<IntSize, AnimationVector2D>? = null
    private var target: IntSize? = null
    private var from by mutableStateOf(IntSize.Zero)
    private var to by mutableStateOf(IntSize.Zero)
    private var moving by mutableStateOf(false)

    /** The room the island takes: the larger of where it's coming from and going to while it moves. */
    val bounds: IntSize get() = if (moving) IntSize(max(from.width, to.width), max(from.height, to.height)) else to

    /** While measuring: [size] is what the contents need now. Returns the size to show this frame. */
    fun measured(size: IntSize, scope: CoroutineScope, instant: Boolean): IntSize {
        val a = anim ?: return Animatable(size, IntSize.VectorConverter, IntSize(1, 1)).also {
            anim = it
            target = size
            to = size
        }.value
        if (size != target) {
            target = size
            val start = a.value
            from = start
            to = size
            moving = !instant
            val growing = size.width.toLong() * size.height >= start.width.toLong() * start.height
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                if (instant) {
                    a.snapTo(size)
                } else {
                    a.animateTo(size, tween(IslandMotion.RESIZE_MS, easing = if (growing) IslandMotion.grow else IslandMotion.shrink))
                    // Only the latest change gets here: an earlier one was cancelled by it.
                    moving = false
                }
            }
        }
        return a.value
    }
}

/**
 * The outside of the island: takes [IslandSize.bounds] as its room, so its window keeps one size
 * while the island moves, and keeps the island at [anchor] (against the camera's edge).
 */
internal fun Modifier.islandRoom(size: IslandSize, anchor: Alignment): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val room = size.bounds
    val w = constraints.constrainWidth(max(room.width, placeable.width))
    val h = constraints.constrainHeight(max(room.height, placeable.height))
    layout(w, h) {
        placeable.place(anchor.align(IntSize(placeable.width, placeable.height), IntSize(w, h), layoutDirection))
    }
}

/**
 * The visible island: measures its contents at the size they need and shows them in a shape that
 * moves smoothly to that size, revealing them from [anchor] outwards.
 */
internal fun Modifier.islandShape(size: IslandSize, scope: CoroutineScope, instant: Boolean, anchor: Alignment): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val shown = size.measured(IntSize(placeable.width, placeable.height), scope, instant)
    val w = constraints.constrainWidth(shown.width)
    val h = constraints.constrainHeight(shown.height)
    layout(w, h) {
        placeable.place(anchor.align(IntSize(placeable.width, placeable.height), IntSize(w, h), layoutDirection))
    }
}

/**
 * Lays out its contents at their own size but takes no room itself: for the old contents fading
 * out on top of the island while its new contents decide its size. They stay against [anchor].
 */
internal fun Modifier.withoutRoom(anchor: Alignment): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity, maxHeight = Constraints.Infinity))
    val w = constraints.minWidth
    val h = constraints.minHeight
    layout(w, h) {
        // Where the anchor point is in a box of no size, then the contents lined up on it.
        val x = when (anchor) {
            Alignment.TopCenter, Alignment.BottomCenter, Alignment.Center -> -placeable.width / 2
            Alignment.CenterEnd -> -placeable.width
            else -> 0
        }
        val y = when (anchor) {
            Alignment.BottomCenter -> -placeable.height
            Alignment.CenterStart, Alignment.CenterEnd, Alignment.Center -> -placeable.height / 2
            else -> 0
        }
        placeable.place(x, y)
    }
}
