package net.digitalbc.leafreader.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.db.ReadingListEntity
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeriesGroup
import net.digitalbc.leafreader.data.library.CoverImageDecoder
import net.digitalbc.leafreader.ui.theme.*

/** What a held cover can do; everything here also has a place on the comic's details screen. */
internal class SavedComicActions(
    val onDetails: (JellyfinCatalogueEntry) -> Unit,
    val onAddToList: (JellyfinCatalogueEntry) -> Unit,
    val onDownload: (JellyfinCatalogueEntry) -> Unit,
    val onRemoveDownload: (JellyfinCatalogueEntry) -> Unit,
    val onRemove: (Set<String>) -> Unit,
)

/**
 * A series saved from Jellyfin, with the same header and pill as a series on this device.
 * [downloading] names the comic being fetched, or is null when nothing is downloading.
 */
@Composable
internal fun SavedSeriesScreen(
    group: JellyfinSeriesGroup,
    copies: Map<String, ComicEntity>,
    savedColumns: Int,
    unreadOnly: Boolean,
    onUnreadOnly: (Boolean) -> Unit,
    downloading: String?,
    /** The second argument is true when the Offline filter is on, so the caller never reaches for the server. */
    onPlay: (JellyfinCatalogueEntry, Boolean) -> Unit,
    onCancelDownload: () -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    actions: SavedComicActions,
    snackbar: SnackbarHostState,
    loadCover: suspend (JellyfinItem, Int) -> Bitmap?,
) {
    val entries = group.entries
    var offlineOnly by rememberSaveable(group.key) { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val statuses = entries.associate { it.item.id to shelfReadingStatus(it, copies[it.item.id]) }
    val visible = entries.filter { entry ->
        val copy = copies[entry.item.id]
        (!offlineOnly || copy != null) && (!unreadOnly || (copy?.isUnread ?: (entry.played == false)))
    }
    // With Offline only on, Play is drawn from the shown downloaded comics, or it is not offered at all.
    val playable = if (offlineOnly) visible.filter { it.item.id in copies } else entries
    val next = playable.firstOrNull { statuses[it.item.id]?.completed != true } ?: playable.firstOrNull()
    val columns = collectionColumns(savedColumns)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CollectionHeader(group.name, when {
            downloading != null -> stringResource(R.string.saved_series_downloading, downloading)
            entries.isEmpty() -> stringResource(R.string.collection_no_comics)
            else -> stringResource(R.string.collection_read_count, statuses.values.count { it.completed }, entries.size) +
                " · " + stringResource(R.string.saved_series_offline_count, entries.count { it.item.id in copies })
        }, onBack)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val coverWidthPx = with(LocalDensity.current) {
                CoverImageDecoder.widthBucket(((maxWidth - 32.dp - 12.dp * (columns - 1)) / columns).roundToPx())
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = rememberLazyGridState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp,
                    bottom = PillClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (entries.isNotEmpty() && (unreadOnly || offlineOnly)) item(span = { GridItemSpan(maxLineSpan) }) {
                    ShowingLine(stringResource(when {
                        unreadOnly && offlineOnly -> R.string.showing_unread_offline_count
                        unreadOnly -> R.string.showing_unread_count
                        else -> R.string.showing_offline_count
                    }, visible.size), onShowAll = { onUnreadOnly(false); offlineOnly = false })
                }
                if (entries.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), Arrangement.spacedBy(10.dp),
                        Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.saved_series_empty_title), fontFamily = LeafText, fontSize = 16.sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.saved_series_empty_body), fontFamily = LeafText, fontSize = 14.sp,
                            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(visible, key = { it.item.id }) { entry ->
                    SavedComic(entry, copies[entry.item.id], columns, coverWidthPx, downloading != null, actions, loadCover)
                }
            }
            PillBar(Modifier.align(Alignment.BottomCenter)) {
                if (entries.isNotEmpty()) {
                    PillAction(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.pill_unread),
                        stringResource(R.string.pill_unread_description), checked = unreadOnly) { onUnreadOnly(!unreadOnly) }
                    PillAction(Icons.Outlined.FileDownload, stringResource(R.string.pill_offline),
                        stringResource(R.string.pill_offline_description), checked = offlineOnly) { offlineOnly = !offlineOnly }
                }
                if (downloading != null) PillPlay(stringResource(R.string.cancel_download), busy = true, onCancelDownload)
                else if (next != null) {
                    val status = statuses.getValue(next.item.id)
                    PillPlay(stringResource(when {
                        next.item.id !in copies -> R.string.pill_play_download
                        status.completed -> R.string.pill_play_again
                        status.started -> R.string.pill_play_continue
                        else -> R.string.pill_play_start
                    }, next.item.name), busy = false) { onPlay(next, offlineOnly) }
                }
                PillAction(Icons.Default.Add, stringResource(R.string.pill_add), stringResource(R.string.library_add_comics),
                    onClick = onAdd)
                if (entries.isNotEmpty()) PillAction(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.pill_remove),
                    stringResource(R.string.pill_remove_description), onClick = { removing = true })
            }
            PillSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    val offline = stringResource(R.string.saved_series_offline)
    if (removing) RemoveComicsDialog(
        entries.map { OrderRow(it.item.id, it.item.name, copies[it.item.id]?.coverPath, it.item,
            detail = offline.takeIf { _ -> it.item.id in copies }) },
        note = stringResource(R.string.saved_series_remove_note), selectAll = true,
        loadRemoteCover = { loadCover(it, 400) },
        onRemove = { removing = false; actions.onRemove(it) }, onDismiss = { removing = false })
}

@Composable
private fun SavedComic(entry: JellyfinCatalogueEntry, copy: ComicEntity?, columns: Int, coverWidthPx: Int, busy: Boolean,
    actions: SavedComicActions, loadCover: suspend (JellyfinItem, Int) -> Bitmap?) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ComicCard(remote = entry, columns = columns, remoteCoverWidthPx = coverWidthPx,
            remoteDownloaded = copy != null, readingCopy = copy, issueBadge = true, markMissingDownload = false,
            onClick = { actions.onDetails(entry) },
            onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.saved_comic_actions),
            loadRemoteCover = { loadCover(it, coverWidthPx) })
        ActionMenu(menu, { menu = false }) {
            ActionMenuItem(R.string.jellyfin_comic_details, Icons.AutoMirrored.Filled.MenuBook) {
                menu = false; actions.onDetails(entry)
            }
            ActionMenuItem(R.string.add_to_reading_list, Icons.AutoMirrored.Filled.PlaylistAdd) {
                menu = false; actions.onAddToList(entry)
            }
            if (copy != null) ActionMenuItem(R.string.remove_download, Icons.Outlined.Delete, enabled = !busy) {
                menu = false; actions.onRemoveDownload(entry)
            } else ActionMenuItem(R.string.jellyfin_download_offline, Icons.Outlined.FileDownload, enabled = !busy) {
                menu = false; actions.onDownload(entry)
            }
            ActionMenuItem(R.string.jellyfin_remove_from_leaf, Icons.Outlined.RemoveCircleOutline, destructive = true) {
                menu = false; actions.onRemove(setOf(entry.item.id))
            }
        }
    }
}

@Composable
internal fun ActionMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(expanded, onDismissRequest = onDismiss, modifier = Modifier.widthIn(min = 250.dp),
        shape = RoundedCornerShape(14.dp), containerColor = MaterialTheme.colorScheme.surfaceVariant, content = content)

@Composable
internal fun ActionMenuItem(label: Int, icon: ImageVector, enabled: Boolean = true, destructive: Boolean = false,
    onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(text = { Text(stringResource(label), fontFamily = LeafText) }, onClick = onClick, enabled = enabled,
        leadingIcon = { Icon(icon, null) },
        colors = MenuDefaults.itemColors(textColor = color, leadingIconColor = color))
}

/** Puts one server comic in a reading list, or in a new one. Membership alone never downloads it. */
@Composable
internal fun AddToListDialog(lists: List<ReadingListEntity>, onAdd: (Long) -> Unit, onCreate: (String) -> Unit,
    onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.add_to_reading_list), fontFamily = LeafDisplay) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                lists.forEach { list ->
                    TextButton(onClick = { onAdd(list.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                        Text(list.name, Modifier.fillMaxWidth(), fontFamily = LeafText, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text(stringResource(R.string.new_list_name)) })
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.tertiary)) {
                Text(stringResource(R.string.create_list_and_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurface)) { Text(stringResource(R.string.order_cancel)) }
        })
}
