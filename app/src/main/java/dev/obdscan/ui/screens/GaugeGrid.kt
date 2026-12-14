package dev.obdscan.ui.screens

import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.key
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.obdscan.data.GaugeLayout
import dev.obdscan.obd.Pid
import dev.obdscan.obd.Pids
import dev.obdscan.ui.theme.GlassCard

/**
 * Two-column gauge grid the user arranges:
 *  - long-press and release: switch the gauge between dial and half-height number tile;
 *  - long-press and drag: move it; the others make room while you drag, the order is saved on release.
 */
@Composable
fun GaugeGrid(
    ids: List<Int>,
    compact: Set<Int>,
    value: (Int) -> Double?,
    onToggleSize: (Int) -> Unit,
    onReorder: (List<Int>) -> Unit,
    tile: @Composable (pid: Pid, value: Double?, compact: Boolean) -> Unit,
) {
    // Local copy while dragging; follows [ids] otherwise.
    var order by remember { mutableStateOf(ids) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    if (dragging == null && order != ids) order = ids
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    var pointer by remember { mutableStateOf(Offset.Zero) }      // finger, root coordinates
    var grab by remember { mutableStateOf(Offset.Zero) }         // finger inside the tile
    var moved by remember { mutableStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val latestOrder by rememberUpdatedState(order)
    val latestIds by rememberUpdatedState(ids)

    // All tiles are children of one Layout, emitted in a fixed order and placed by [order]: moving a
    // gauge only changes where it is placed, so the drag gesture on it is never interrupted.
    val gap = 12.dp
    val shownIds = ids.filter { Pids.byId[it] != null }
    Layout(content = {
        shownIds.forEach { id ->
            key(id) {
                val pid = Pids.byId.getValue(id)
                val isDragged = dragging == id
                GlassCard(
                    Modifier.padding(vertical = 6.dp)
                        .zIndex(if (isDragged) 1f else 0f)
                        .onGloballyPositioned { bounds[id] = it.boundsInRoot() }
                        .graphicsLayer {
                            if (isDragged) {
                                val b = bounds[id] ?: return@graphicsLayer
                                translationX = pointer.x - grab.x - b.left
                                translationY = pointer.y - grab.y - b.top
                                scaleX = 1.05f; scaleY = 1.05f
                                alpha = 0.92f
                            }
                        }
                        .pointerInput(id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { local ->
                                    val b = bounds[id] ?: Rect.Zero
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dragging = id; grab = local; moved = 0f
                                    pointer = Offset(b.left + local.x, b.top + local.y)
                                },
                                onDrag = { change, delta ->
                                    change.consume()
                                    pointer += delta
                                    moved += delta.getDistance()
                                    // Finger over another gauge → take its place.
                                    val target = bounds.entries.firstOrNull { (other, r) -> other != id && r.contains(pointer) }?.key
                                    if (target != null) {
                                        val cur = latestOrder
                                        order = GaugeLayout.move(cur, cur.indexOf(id), cur.indexOf(target))
                                    }
                                },
                                onDragEnd = {
                                    if (moved < 12.dp.toPx()) onToggleSize(id) else onReorder(latestOrder)
                                    dragging = null
                                },
                                onDragCancel = { dragging = null; order = latestIds },
                            )
                        },
                ) { tile(pid, value(id), id in compact) }
            }
        }
    }) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val colW = (constraints.maxWidth - gapPx) / 2
        val placeables = shownIds.zip(measurables).associate { (id, m) ->
            id to m.measure(Constraints.fixedWidth(colW))
        }
        // Rows of two in the current (possibly mid-drag) order.
        val rows = order.filter { it in placeables }.chunked(2)
        val height = rows.sumOf { row -> row.maxOf { placeables.getValue(it).height } }
        layout(constraints.maxWidth, height) {
            var y = 0
            rows.forEach { row ->
                row.forEachIndexed { i, id -> placeables.getValue(id).place(i * (colW + gapPx), y) }
                y += row.maxOf { placeables.getValue(it).height }
            }
        }
    }
}
