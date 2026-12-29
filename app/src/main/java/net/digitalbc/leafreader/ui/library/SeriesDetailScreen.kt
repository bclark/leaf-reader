package net.digitalbc.leafreader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import net.digitalbc.leafreader.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.ui.brand.comicShadow
import net.digitalbc.leafreader.ui.brand.halftone
import net.digitalbc.leafreader.ui.theme.LeafDisplay
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.ComicRose
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.LeafSecondary
import net.digitalbc.leafreader.ui.theme.Ochre

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SeriesDetailScreen(
    seriesName: String,
    volume: String?,
    viewModel: LibraryViewModel,
    onOpenComic: (Long) -> Unit,
    onBack: () -> Unit,
    offlineDownloads: Boolean = false,
) {
    val allComics by viewModel.comics.collectAsStateWithLifecycle()
    val seriesReadComics by viewModel.seriesReadComics.collectAsStateWithLifecycle(initialValue = emptyList())
    val readable by viewModel.readableComics.collectAsStateWithLifecycle()
    val requestedDownloads by viewModel.downloadedOnly.collectAsStateWithLifecycle()
    val downloadedOnly = requestedDownloads || offlineDownloads
    val unreadOnly by viewModel.unreadOnly.collectAsStateWithLifecycle()
    val libraryColumns by viewModel.libraryColumns.collectAsStateWithLifecycle()

    val actualColumns = collectionColumns(libraryColumns)

    val scopedComics = remember(allComics, seriesReadComics, seriesName, volume, downloadedOnly, readable) {
        // Membership comes from the whole library, like the stack and mark-read; the screen still shows visible comics.
        val members = seriesMembers(seriesReadComics.ifEmpty { allComics }, seriesName, volume).map { it.id }.toSet()
        allComics.filter {
            it.id in members && (!downloadedOnly || readable.any { copy -> copy.id == it.id })
        }.sortedWith(
            compareBy<ComicEntity> { it.issueNumber ?: Float.MAX_VALUE }
                .thenBy { it.title }
        )
    }

    val seriesComics = if (unreadOnly) scopedComics.filter { it.isUnread } else scopedComics
    val allCompleted = scopedComics.isNotEmpty() && scopedComics.all { it.isCompleted }
    val nextUnread = scopedComics.firstOrNull { it.pageCount > 0 && !it.isCompleted }
        ?: scopedComics.firstOrNull()

    val play = nextUnread?.let {
        PlayTarget(it.title, when {
            allCompleted -> PlayKind.AGAIN
            it.lastPage > 0 || scopedComics.any { comic -> comic.isCompleted } -> PlayKind.CONTINUE
            else -> PlayKind.START
        })
    }
    val snackbar = remember { SnackbarHostState() }
    ReadAllUndo(viewModel, seriesReadOwner(seriesName, volume), snackbar)
    var showRemoveDialog by remember { mutableStateOf(false) }

    var showAddComicsDialog by remember { mutableStateOf(false) }
    var selectedToAdd by remember { mutableStateOf(emptySet<Long>()) }

    var selectedComicForOptions by remember { mutableStateOf<ComicEntity?>(null) }
    var comicToRemove by remember { mutableStateOf<ComicEntity?>(null) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CollectionHeader(seriesName, collectionSubtitle(scopedComics.count { it.isCompleted }, scopedComics.size,
            nextUnread?.title.takeUnless { allCompleted }, volume), onBack)

        Box(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.matchParentSize().halftone(LeafSecondary, alpha = 0.05f))

            LazyVerticalGrid(
                columns = GridCells.Fixed(actualColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp,
                    bottom = PillClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Everything here is offline when the screen was opened from Offline, so that is not a filter to clear.
                if (unreadOnly || (downloadedOnly && !offlineDownloads)) item(span = { GridItemSpan(maxLineSpan) }) {
                    ShowingLine(stringResource(if (unreadOnly) R.string.showing_unread_count
                        else R.string.showing_downloaded_count, seriesComics.size), onShowAll = {
                        viewModel.unreadOnly.value = false
                        viewModel.downloadedOnly.value = false
                    })
                }

                items(seriesComics, key = { it.id }) { comic ->
                    SeriesComicItem(
                        comic = comic,
                        columns = actualColumns,
                        onClick = { onOpenComic(comic.id) },
                        onLongClick = { selectedComicForOptions = comic },
                    )
                }
            }

            CollectionPill(
                hasComics = scopedComics.isNotEmpty(),
                unreadOnly = unreadOnly, onUnreadOnly = { viewModel.unreadOnly.value = it },
                allRead = allCompleted, canMarkAll = true,
                onMarkAll = { read ->
                    // The count in the header covers these comics; marking reaches the same ones.
                    viewModel.markSeriesRead(seriesName, volume, read, only = scopedComics.map { it.id }.toSet())
                },
                play = play, onPlay = { nextUnread?.let { onOpenComic(it.id) } },
                onAdd = { showAddComicsDialog = true },
                onRemove = { showRemoveDialog = true },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            PillSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (showRemoveDialog) RemoveComicsDialog(scopedComics, onRemove = { ids ->
        viewModel.updateComicsSeries(ids.toList(), null, null)
        showRemoveDialog = false
        if (scopedComics.all { it.id in ids }) onBack()
    }, onDismiss = { showRemoveDialog = false })

    if (showAddComicsDialog) {
        val availableComics = remember(allComics, scopedComics) {
            val seriesComicIds = scopedComics.map { it.id }.toSet()
            allComics.filter { it.id !in seriesComicIds }
        }

        AlertDialog(
            onDismissRequest = {
                showAddComicsDialog = false
                selectedToAdd = emptySet()
            },
            title = { Text("Add Comics to $seriesName", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Select downloaded comics in your library to add to this series.",
                        fontFamily = LeafText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (availableComics.isEmpty()) {
                        Text(
                            "All downloaded comics in your library are already in this series.",
                            fontFamily = LeafText,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.heightIn(max = 280.dp),
                        ) {
                            items(availableComics, key = { it.id }) { comic ->
                                val isSelected = comic.id in selectedToAdd
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isSelected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.tertiary else LeafSecondary.copy(alpha = 0.4f),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .clickable {
                                            selectedToAdd = if (isSelected) selectedToAdd - comic.id else selectedToAdd + comic.id
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp, 50.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        val cover = rememberCover(comic.coverPath)
                                        if (cover != null) {
                                            Image(cover, comic.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        }
                                    }
                                    Text(
                                        text = comic.title.uppercase(),
                                        fontFamily = LeafText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (isSelected) Ochre else MaterialTheme.colorScheme.surface)
                                            .border(1.5.dp, if (isSelected) Ochre else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(3.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) {
                                            Icon(Icons.Default.Check, contentDescription = "Selected", tint = Ink, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (selectedToAdd.isNotEmpty()) {
                    TextButton(onClick = {
                        viewModel.updateComicsSeries(selectedToAdd.toList(), seriesName, volume)
                        showAddComicsDialog = false
                        selectedToAdd = emptySet()
                    }) {
                        Text("ADD (${selectedToAdd.size})", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddComicsDialog = false
                    selectedToAdd = emptySet()
                }) {
                    Text("CANCEL", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    selectedComicForOptions?.let { comic ->
        val isRead = comic.isCompleted
        AlertDialog(
            onDismissRequest = { selectedComicForOptions = null },
            title = {
                Text(comic.title, fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, LeafSecondary.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                            .clickable {
                                val id = comic.id
                                selectedComicForOptions = null
                                onOpenComic(id)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Text(if (comic.lastPage > 0) "CONTINUE READING" else "READ COMIC", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, LeafSecondary.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                            .clickable {
                                val id = comic.id
                                selectedComicForOptions = null
                                viewModel.markComicRead(id, !isRead)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            if (isRead) Icons.Default.Close else Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            if (isRead) "MARK AS UNREAD" else "MARK AS READ",
                            fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, ComicRose.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .clickable {
                                val target = comic
                                selectedComicForOptions = null
                                comicToRemove = target
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = ComicRose, modifier = Modifier.size(18.dp))
                        Text("REMOVE FROM SERIES", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, fontSize = 13.sp, color = ComicRose)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedComicForOptions = null }) {
                    Text("CLOSE", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    comicToRemove?.let { comic ->
        AlertDialog(
            onDismissRequest = { comicToRemove = null },
            title = { Text("Remove from series?", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface) },
            text = { Text("Remove \"${comic.title}\" from $seriesName? The comic will remain in your library as a standalone comic.", color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateComicsSeries(listOf(comic.id), null, null)
                    comicToRemove = null
                }) {
                    Text("REMOVE", color = ComicRose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { comicToRemove = null }) { Text("CANCEL", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeriesComicItem(
    comic: ComicEntity,
    columns: Int = 2,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val appearance = LocalLibraryAppearance.current
    val readingLabel = stringResource(if (comic.isCompleted) R.string.library_status_read else if (comic.lastPage > 0) R.string.library_status_started else R.string.library_status_unread)
    val pct = if (comic.pageCount > 0) ((comic.lastPage + 1f) / comic.pageCount).coerceIn(0f, 1f) else 0f
    val details = if (comic.lastPage > 0 && !comic.isCompleted && comic.pageCount > 0) stringResource(
        R.string.collection_page_progress, (pct * 100).toInt(), comic.lastPage + 1, comic.pageCount)
        else pluralStringResource(R.plurals.library_page_count, comic.pageCount, comic.pageCount)
    val started = comic.lastPage > 0
    val borderWidth = if (columns >= 4) 2.dp else 3.dp
    val shadowOffset = if (columns >= 4) 3.dp else 5.dp

    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button).semantics { contentDescription = "${comic.title}. $details"; stateDescription = readingLabel }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.7f)
                .comicShadow(offset = shadowOffset, color = Color(0xB3000000))
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(borderWidth, Color.Transparent, RoundedCornerShape(4.dp)),
        ) {
            val cover = rememberCover(comic.coverPath)
            if (cover != null) {
                Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                GeneratedCover(comic.title, columns = columns)
            }

            comic.issueNumber?.let { number ->
                val label = if (number % 1f == 0f) number.toInt().toString() else number.toString()
                CoverBadge(stringResource(R.string.collection_issue, label),
                    Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 12.dp))
            }
            CoverReadingIndicator(comic.isCompleted, started, pct)
        }
        if (appearance.showTitles) CoverTitle(comic.title, columns)
        if (appearance.showDetails) Text(
            details,
            fontFamily = LeafText,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (columns >= 4) 8.5.sp else 9.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics { },
        )
    }
}
