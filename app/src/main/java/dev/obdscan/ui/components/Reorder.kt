package dev.obdscan.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange

/**
 * Short tap → [onTap]; long-press → [onDragStart], then every finger move → [onDrag] (y pixels)
 * until release → [onDragEnd]. A normal swipe still scrolls the list around it.
 */
fun Modifier.tapOrLongDrag(
    key: Any,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val long = awaitLongPressOrCancellation(down.id)
        if (long == null) {
            // Released before the long-press timeout: a tap, unless the list scrolled meanwhile.
            val up = currentEvent.changes.firstOrNull { it.id == down.id }
            if (up != null && up.changedToUp() && !up.isConsumed &&
                (up.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                up.consume(); onTap()
            }
            return@awaitEachGesture
        }
        onDragStart()
        drag(long.id) { change ->
            onDrag(change.positionChange().y)
            change.consume()
        }
        onDragEnd()
    }
}
