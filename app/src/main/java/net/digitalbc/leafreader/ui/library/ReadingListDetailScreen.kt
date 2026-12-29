package net.digitalbc.leafreader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import net.digitalbc.leafreader.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.ui.brand.halftone
import net.digitalbc.leafreader.ui.theme.LeafDisplay
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.ComicRose
import net.digitalbc.leafreader.ui.theme.DeepInk
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.LeafAccent
import net.digitalbc.leafreader.ui.theme.LeafSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReadingListDetailScreen(
    listId: Long,
    viewModel: LibraryViewModel,
    onOpenComic: (Long) -> Unit,
    onBack: () -> Unit,
    offlineDownloads: Boolean = false,
) {
    val readingList by viewModel.observeReadingList(listId).collectAsStateWithLifecycle(initialValue = null)
    val memberFlow = remember(listId, viewModel.jellyfinBrowsePositionKey(null)) { viewModel.observeListMembers(listId) }
    val allMembers by memberFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val requestedDownloads by viewModel.downloadedOnly.collectAsStateWithLifecycle()
    val downloadedOnly = requestedDownloads || offlineDownloads
    val readable by viewModel.readableComics.collectAsStateWithLifecycle()
    val unreadOnly by viewModel.unreadOnly.collectAsStateWithLifecycle()
    val scopedMembers = if (downloadedOnly) allMembers.filter { member ->
        readable.any { it.id == member.comic?.id }
    } else allMembers
    val members = if (unreadOnly) scopedMembers.filter {
        it.comic?.let { comic -> comic.isUnread } ?: (it.remote?.played == false)
    } else scopedMembers
    val listComics = scopedMembers.mapNotNull { it.comic }
    val detail by viewModel.jellyfinDetail.collectAsStateWithLifecycle()
    var selectedMember by remember { mutableStateOf<LibraryViewModel.ListMember?>(null) }
    val allComics by viewModel.comics.collectAsStateWithLifecycle()
    val libraryColumns by viewModel.libraryColumns.collectAsStateWithLifecycle()

    val actualColumns = collectionColumns(libraryColumns)

    fun isRead(member: LibraryViewModel.ListMember) = member.comic?.isCompleted ?: (member.remote?.played == true)
    val readCount = scopedMembers.count(::isRead)
    val allCompleted = scopedMembers.isNotEmpty() && readCount == scopedMembers.size
    // Members the current account cannot open are kept in the list but never offered to play.
    val playable = scopedMembers.filter { (it.comic?.pageCount ?: 0) > 0 || (it.comic == null && it.remote != null) }
    val nextMember = playable.firstOrNull { !isRead(it) } ?: playable.firstOrNull()
    fun title(member: LibraryViewModel.ListMember) = member.comic?.title ?: member.remote?.item?.name
    val play = nextMember?.let {
        PlayTarget(title(it).orEmpty(), when {
            isRead(it) -> PlayKind.AGAIN
            (it.comic?.lastPage ?: 0) > 0 || readCount > 0 -> PlayKind.CONTINUE
            else -> PlayKind.START
        })
    }
    val snackbar = remember { SnackbarHostState() }
    var editingOrder by rememberSaveable { mutableStateOf(false) }

    var showAddComicsDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var addSearchQuery by remember { mutableStateOf("") }
    var selectedToAdd by remember { mutableStateOf(emptySet<Long>()) }

    var selectedComicForOptions by remember { mutableStateOf<ComicEntity?>(null) }

    if (detail != null) {
        JellyfinBrowserScreen(viewModel, onBack = { viewModel.closeJellyfinDetail() },
            onOpenComic = onOpenComic, onOpenLocal = { viewModel.closeJellyfinDetail() }, onOpenSettings = {})
        return
    }
    val unavailable = stringResource(R.string.list_unavailable_comic)
    if (editingOrder && allMembers.isNotEmpty()) {
        EditOrderScreen(allMembers.map { OrderRow(it.reference.referenceKey, title(it) ?: unavailable, it.comic?.coverPath, it.remote?.item) },
            onDone = { order, removed -> viewModel.saveListOrder(listId, order, removed); editingOrder = false },
            onCancel = { editingOrder = false },
            loadRemoteCover = { viewModel.loadJellyfinCover(it) })
        return
    }
    ReadAllUndo(viewModel, listReadOwner(listId), snackbar)
    selectedMember?.let { member ->
        AlertDialog(onDismissRequest = { selectedMember = null },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text(member.comic?.title ?: member.remote?.item?.name ?: "Unavailable comic") },
            text = {
                Column {
                    Text(if (member.comic != null) "Downloaded copy" else if (member.remote != null)
                        "Jellyfin · connection needed to read" else "Unavailable for the current account. Membership is preserved.")
                    TextButton(onClick = {
                        viewModel.editListMember(listId, member.reference.referenceKey, -1); selectedMember = null
                    }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text("Move earlier") }
                    TextButton(onClick = {
                        viewModel.editListMember(listId, member.reference.referenceKey, 1); selectedMember = null
                    }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text("Move later") }
                    TextButton(onClick = {
                        viewModel.editListMember(listId, member.reference.referenceKey); selectedMember = null
                    }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove from Leaf list") }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { selectedMember = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) { Text("Close") }
            })
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CollectionHeader(readingList?.name ?: stringResource(R.string.list_name_fallback),
            collectionSubtitle(readCount, scopedMembers.size, nextMember?.takeUnless(::isRead)?.let(::title)), onBack)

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
                        else R.string.showing_downloaded_count, members.size), onShowAll = {
                        viewModel.unreadOnly.value = false
                        viewModel.downloadedOnly.value = false
                    })
                }

                // Empty State or Comics Grid
                if (allMembers.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(stringResource(R.string.list_empty_title), fontFamily = LeafText, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text(stringResource(R.string.list_empty_body), fontFamily = LeafText, fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    itemsIndexed(members, key = { _, member -> member.reference.referenceKey }) { _, member ->
                        Box {
                            val comic = member.comic
                            val remote = member.remote
                            when {
                                comic != null -> ComicCard(comic = comic, columns = actualColumns,
                                    isEditMode = false, isSelected = false,
                                    onClick = { onOpenComic(comic.id) },
                                    onLongClick = { selectedComicForOptions = comic })
                                remote != null -> ComicCard(remote = remote, columns = actualColumns,
                                    onClick = { viewModel.openJellyfinDetail(remote.item) },
                                    onLongClick = { selectedMember = member },
                                    loadRemoteCover = { viewModel.loadJellyfinCover(it) })
                                else -> androidx.compose.material3.OutlinedButton(
                                    onClick = { selectedMember = member },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
                                    Text("Unavailable comic\nMembership preserved")
                                }
                            }
                            CoverBadge("#${member.reference.sortOrder + 1}", Modifier.align(Alignment.TopEnd).padding(6.dp), spoken = true)
                        }
                    }
                }
            }

            CollectionPill(
                hasComics = allMembers.isNotEmpty(),
                unreadOnly = unreadOnly, onUnreadOnly = { viewModel.unreadOnly.value = it },
                allRead = allCompleted,
                // Only copies on this device can be marked here, so a list with other members is not marked in part.
                canMarkAll = scopedMembers.isNotEmpty() && scopedMembers.size == listComics.size,
                onMarkAll = { read -> viewModel.markReadingListRead(listId, read, only = listComics.map { it.id }.toSet()) },
                play = play,
                onPlay = {
                    nextMember?.let { member ->
                        val comic = member.comic
                        if (comic != null) onOpenComic(comic.id)
                        else member.remote?.let { viewModel.openJellyfinDetail(it.item) }
                    }
                },
                onAdd = {
                    selectedToAdd = emptySet()
                    addSearchQuery = ""
                    showAddComicsDialog = true
                },
                onRemove = null,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { dismiss ->
                if (allMembers.isNotEmpty()) DropdownMenuItem(text = { Text(stringResource(R.string.list_edit_order)) },
                    leadingIcon = { Icon(Icons.Default.SwapVert, null) },
                    onClick = { dismiss(); editingOrder = true })
                if (!offlineDownloads && allMembers.any { it.reference.itemId != null }) DropdownMenuItem(
                    text = { Text(stringResource(R.string.list_downloaded_only)) },
                    leadingIcon = { if (downloadedOnly) Icon(Icons.Default.Check, null) },
                    modifier = Modifier.semantics { toggleableState = ToggleableState(downloadedOnly) },
                    onClick = { dismiss(); viewModel.downloadedOnly.value = !downloadedOnly })
                DropdownMenuItem(text = { Text(stringResource(R.string.list_rename)) },
                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                    onClick = { dismiss(); renameInput = readingList?.name.orEmpty(); showRenameDialog = true })
                DropdownMenuItem(text = { Text(stringResource(R.string.list_delete)) },
                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                    colors = MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error,
                        leadingIconColor = MaterialTheme.colorScheme.error),
                    onClick = { dismiss(); showDeleteDialog = true })
            }
            PillSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    // Long-Press Options Dialog for an Issue
    selectedComicForOptions?.let { comic ->
        val comicIndex = listComics.indexOfFirst { it.id == comic.id }
        val isRead = comic.isCompleted
        AlertDialog(
            onDismissRequest = { selectedComicForOptions = null },
            title = {
                Text(
                    text = comic.title,
                    fontFamily = LeafDisplay,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 1. Read / Continue
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable {
                                selectedComicForOptions = null
                                onOpenComic(comic.id)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (comic.lastPage > 0) "CONTINUE READING (PG ${comic.lastPage + 1})" else "READ COMIC",
                            fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    // 2. Mark as Read / Unread
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable {
                                viewModel.markComicRead(comic.id, !isRead)
                                selectedComicForOptions = null
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isRead) "MARK AS UNREAD" else "MARK AS READ",
                            fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    // 3. Move Up
                    if (comicIndex > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    viewModel.moveReadingListItem(listId, comic.id, -1)
                                    selectedComicForOptions = null
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                            Text(
                                text = "MOVE UP IN READING ORDER",
                                fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    // 4. Move Down
                    if (comicIndex >= 0 && comicIndex < listComics.size - 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    viewModel.moveReadingListItem(listId, comic.id, 1)
                                    selectedComicForOptions = null
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                            Text(
                                text = "MOVE DOWN IN READING ORDER",
                                fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    // 5. Remove from Reading List
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(ComicRose.copy(alpha = 0.2f))
                            .border(1.dp, ComicRose.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .clickable {
                                viewModel.removeComicFromReadingList(listId, comic.id)
                                selectedComicForOptions = null
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = ComicRose, modifier = Modifier.size(18.dp))
                        Text(
                            text = "REMOVE FROM LIST",
                            fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                            fontSize = 12.sp,
                            color = ComicRose,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedComicForOptions = null }) {
                    Text("CANCEL", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    // Rename Reading List Dialog
    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = {
                Text("Rename reading list", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface)
            },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("List Name", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        cursorColor = MaterialTheme.colorScheme.tertiary,
                        focusedIndicatorColor = MaterialTheme.colorScheme.tertiary,
                        unfocusedIndicatorColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameInput.isNotBlank()) {
                            viewModel.renameReadingList(listId, renameInput.trim())
                            showRenameDialog = false
                        }
                    }
                ) {
                    Text("SAVE", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.tertiary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("CANCEL", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    // Delete Reading List Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = {
                Text("Delete reading list?", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface)
            },
            text = {
                Text(
                    "Are you sure you want to delete this reading list? Comics inside the list will NOT be deleted from your library.",
                    fontFamily = LeafText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteReadingList(listId)
                        showDeleteDialog = false
                        onBack()
                    }
                ) {
                    Text("DELETE", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = ComicRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("CANCEL", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    // Add Comics to Reading List Multi-Select Dialog
    if (showAddComicsDialog) {
        val existingIds = remember(listComics) { listComics.map { it.id }.toSet() }
        val availableComics = remember(allComics, existingIds, addSearchQuery) {
            allComics.filter {
                !existingIds.contains(it.id) &&
                (addSearchQuery.isBlank() || it.title.contains(addSearchQuery.trim(), ignoreCase = true) ||
                 (it.series?.contains(addSearchQuery.trim(), ignoreCase = true) == true))
            }.sortedWith(
                compareBy<ComicEntity> { it.series ?: it.title }
                    .thenBy { it.issueNumber ?: Float.MAX_VALUE }
                    .thenBy { it.title }
            )
        }

        AlertDialog(
            onDismissRequest = { showAddComicsDialog = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Add comics to list", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface)
                    OutlinedTextField(
                        value = addSearchQuery,
                        onValueChange = { addSearchQuery = it },
                        placeholder = { Text("Search library...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            cursorColor = MaterialTheme.colorScheme.tertiary,
                            focusedIndicatorColor = MaterialTheme.colorScheme.tertiary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            text = {
                if (availableComics.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (addSearchQuery.isBlank()) "All comics are already in this list." else "No matching comics found.",
                            fontFamily = LeafText,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(availableComics, key = { it.id }) { comic ->
                            val isSelected = selectedToAdd.contains(comic.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSelected) LeafAccent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface)
                                    .border(1.dp, if (isSelected) LeafAccent else Color.Transparent, RoundedCornerShape(4.dp))
                                    .clickable {
                                        selectedToAdd = if (isSelected) selectedToAdd - comic.id else selectedToAdd + comic.id
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(if (isSelected) LeafAccent else MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, if (isSelected) LeafAccent else Ink, RoundedCornerShape(3.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = DeepInk, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = comic.title,
                                        fontFamily = LeafText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!comic.series.isNullOrBlank()) {
                                        Text(
                                            text = "${comic.series}${if (comic.issueNumber != null) " #${comic.issueNumber}" else ""}",
                                            fontFamily = LeafText,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedToAdd.isNotEmpty()) {
                            viewModel.addComicsToReadingList(listId, selectedToAdd.toList())
                            showAddComicsDialog = false
                        }
                    },
                    enabled = selectedToAdd.isNotEmpty(),
                ) {
                    Text(
                        "ADD (${selectedToAdd.size})",
                        fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                        color = if (selectedToAdd.isNotEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddComicsDialog = false }) {
                    Text("CANCEL", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}
