package net.digitalbc.leafreader.ui.library

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import net.digitalbc.leafreader.ui.theme.*

internal data class OrderRow(val key: String, val title: String, val coverPath: String? = null, val remote: JellyfinItem? = null,
    val detail: String? = null)

/** Moves the row under the finger and keeps the list's own first-row anchoring from scrolling after it. */
private class RowDrag(val list: LazyListState, val order: SnapshotStateList<String>) {
    var key by mutableStateOf<String?>(null)
    var offset by mutableFloatStateOf(0f)

    fun settle() {
        val held = key ?: return
        val visible = list.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == held } ?: return
        val from = order.indexOf(held)
        // Until the last swap has been laid out, positions still describe the old order.
        if (from < 0 || current.index != from) return
        val center = (current.offset + current.size / 2 + offset).toInt()
        val target = visible.firstOrNull { it.key != held && center in it.offset until it.offset + it.size } ?: return
        val to = order.indexOf(target.key as? String)
        if (to < 0) return
        val first = list.firstVisibleItemIndex
        if (from == first || to == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        order.add(to, order.removeAt(from))
        offset += if (to > from) (current.offset - (target.offset + target.size - current.size)).toFloat()
            else (current.offset - target.offset).toFloat()
    }

    /** How far the held row reaches past the top (negative) or bottom (positive) of the list. */
    fun overshoot(): Float {
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return 0f
        val top = row.offset + offset
        return when {
            top < info.viewportStartOffset -> top - info.viewportStartOffset
            top + row.size > info.viewportEndOffset -> top + row.size - info.viewportEndOffset
            else -> 0f
        }
    }
}

/** Reorders or removes list members. Nothing changes in the list until Done. */
@Composable
internal fun EditOrderScreen(rows: List<OrderRow>, onDone: (order: List<String>, removed: Set<String>) -> Unit,
    onCancel: () -> Unit, loadRemoteCover: (suspend (JellyfinItem) -> Bitmap?)? = null) {
    val byKey = remember(rows) { rows.associateBy { it.key } }
    val order = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() })) { rows.map { it.key }.toMutableStateList() }
    val removed = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf() }
    val listState = rememberLazyListState()
    val drag = remember(listState, order) { RowDrag(listState, order) }
    fun move(key: String, by: Int): Boolean {
        val from = order.indexOf(key)
        if (from < 0 || from + by !in order.indices) return false
        order.add(from + by, order.removeAt(from))
        return true
    }
    BackHandler(onBack = onCancel)
    LaunchedEffect(drag.key) {
        while (drag.key != null) {
            withFrameNanos { }
            val step = drag.overshoot().coerceIn(-24f, 24f)
            if (step != 0f) { drag.offset += listState.scrollBy(step); drag.settle() }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = LeafPrimary, contentColor = PaperWhite, modifier = Modifier.fillMaxWidth(), shadowElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val colors = ButtonDefaults.textButtonColors(contentColor = PaperWhite)
                TextButton(onCancel, colors = colors, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.order_cancel)) }
                Text(stringResource(R.string.list_edit_order), Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                    fontFamily = LeafDisplay, fontSize = 18.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextButton({ onDone(order.toList(), removed.toSet()) }, colors = colors, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.order_done), fontWeight = FontWeight.Bold)
                }
            }
        }
        val width = Modifier.widthIn(max = 840.dp).fillMaxWidth().align(Alignment.CenterHorizontally).padding(horizontal = 16.dp)
        if (order.isEmpty()) Text(stringResource(R.string.order_nothing_left), width.padding(top = 24.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(width.weight(1f, fill = false).padding(top = 16.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant), state = listState) {
            items(order, key = { it }) { key ->
                val row = byKey[key] ?: return@items
                val held = drag.key == key
                Row(Modifier.zIndex(if (held) 1f else 0f)
                    .graphicsLayer { translationY = if (drag.key == key) drag.offset else 0f }
                    .then(if (held) Modifier.shadow(6.dp) else Modifier.animateItem())
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .fillMaxWidth().heightIn(min = 70.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton({ order.remove(key); removed.add(key) }, Modifier.size(48.dp)) {
                        Icon(Icons.Default.RemoveCircle, stringResource(R.string.order_remove, row.title),
                            tint = MaterialTheme.colorScheme.error)
                    }
                    OrderCover(row, loadRemoteCover)
                    Text(row.title, Modifier.weight(1f), fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val reorder = stringResource(R.string.order_reorder, row.title)
                    val up = stringResource(R.string.order_move_up)
                    val down = stringResource(R.string.order_move_down)
                    Box(Modifier.size(48.dp)
                        .semantics {
                            contentDescription = reorder
                            customActions = listOf(CustomAccessibilityAction(up) { move(key, -1) },
                                CustomAccessibilityAction(down) { move(key, 1) })
                        }
                        .onKeyEvent { event ->
                            event.type == KeyEventType.KeyDown && when (event.key) {
                                Key.DirectionUp -> move(key, -1)
                                Key.DirectionDown -> move(key, 1)
                                else -> false
                            }
                        }
                        .focusable()
                        .pointerInput(key) {
                            detectDragGestures(
                                onDragStart = { drag.key = key; drag.offset = 0f },
                                onDragEnd = { drag.key = null; drag.offset = 0f },
                                onDragCancel = { drag.key = null; drag.offset = 0f },
                            ) { change, amount -> change.consume(); drag.offset += amount.y; drag.settle() }
                        }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(stringResource(R.string.removed_comics_stay), width.navigationBarsPadding().padding(vertical = 12.dp),
            fontFamily = LeafText, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun OrderCover(row: OrderRow, load: (suspend (JellyfinItem) -> Bitmap?)?) {
    val remote = if (row.coverPath == null) rememberRemoteCover(row.remote,
        with(LocalDensity.current) { 36.dp.roundToPx() }, load = load) else null
    if (remote == null) SmallCover(row.coverPath)
    else Image(remote.asImageBitmap(), null, Modifier.size(36.dp, 50.dp).clip(RoundedCornerShape(3.dp)),
        contentScale = ContentScale.Crop)
}
