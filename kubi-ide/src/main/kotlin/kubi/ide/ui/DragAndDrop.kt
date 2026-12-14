package kubi.ide.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kubi.framework.Place
import kubi.ide.DragPayload
import kubi.ide.IdeState
import kotlin.math.max

/** Tracks one drag from the palette or the editor to a drop target. */
internal class DragController(private val state: IdeState) {
    private class Target {
        var place: Place? = null
        var bounds: Rect = Rect.Zero
    }

    private val targets = LinkedHashMap<Any, Target>()

    var payload by mutableStateOf<DragPayload?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var hovered by mutableStateOf<Place?>(null)
        private set

    /** How far outside a target a drop still counts, in pixels. */
    var reach = 0f

    fun setPlace(token: Any, place: Place) {
        targets.getOrPut(token) { Target() }.place = place
    }

    fun setBounds(token: Any, bounds: Rect) {
        targets.getOrPut(token) { Target() }.bounds = bounds
    }

    fun remove(token: Any) {
        targets.remove(token)
    }

    fun start(payload: DragPayload, at: Offset) {
        this.payload = payload
        moveTo(at)
    }

    fun moveBy(amount: Offset) {
        if (payload != null) moveTo(pointer + amount)
    }

    fun drop() {
        val dragged = payload
        val place = hovered
        cancel()
        if (dragged != null && place != null) state.drop(dragged, place)
    }

    fun cancel() {
        payload = null
        hovered = null
    }

    private fun moveTo(position: Offset) {
        pointer = position
        hovered = targetAt(position)
    }

    /** The smallest target under the pointer, or failing that the closest one within reach. */
    private fun targetAt(position: Offset): Place? {
        val visible = targets.values.filter { it.place != null && !it.bounds.isEmpty }
        val under = visible.filter { it.bounds.contains(position) }
            .minByOrNull { it.bounds.width * it.bounds.height }
        if (under != null) return under.place
        return visible
            .map { it to distance(it.bounds, position) }
            .filter { it.second <= reach }
            .minByOrNull { it.second }
            ?.first?.place
    }

    private fun distance(bounds: Rect, point: Offset): Float {
        val x = max(max(bounds.left - point.x, point.x - bounds.right), 0f)
        val y = max(max(bounds.top - point.y, point.y - bounds.bottom), 0f)
        return Offset(x, y).getDistance()
    }
}

/** Marks this element as a place where a dragged block can be dropped. */
@Composable
internal fun Modifier.dropTarget(drag: DragController, place: Place): Modifier {
    val token = remember { Any() }
    drag.reach = with(LocalDensity.current) { 24.dp.toPx() }
    SideEffect { drag.setPlace(token, place) }
    DisposableEffect(token) { onDispose { drag.remove(token) } }
    return onGloballyPositioned { drag.setBounds(token, it.boundsInWindow()) }
}

/** Lets this element be dragged, carrying [payload]. */
@Composable
internal fun Modifier.dragSource(drag: DragController, payload: DragPayload): Modifier {
    val current by rememberUpdatedState(payload)
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onGloballyPositioned { holder[0] = it }
        .pointerInput(drag) {
            detectDragGestures(
                onDragStart = { offset ->
                    holder[0]?.let { drag.start(current, it.localToWindow(offset)) }
                },
                onDrag = { change, amount ->
                    change.consume()
                    drag.moveBy(amount)
                },
                onDragEnd = { drag.drop() },
                onDragCancel = { drag.cancel() },
            )
        }
}
