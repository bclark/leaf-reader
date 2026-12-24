package net.digitalbc.leafreader.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.ui.brand.BookStatusBadgeIcon
import net.digitalbc.leafreader.ui.brand.comicShadow
import net.digitalbc.leafreader.ui.brand.halftone
import net.digitalbc.leafreader.ui.theme.LeafDisplay
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.ComicRose
import net.digitalbc.leafreader.ui.theme.CreamMuted
import net.digitalbc.leafreader.ui.theme.DeepInk
import net.digitalbc.leafreader.ui.theme.DeepInkSurface
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.LeafAccent
import net.digitalbc.leafreader.ui.theme.LeafPrimary
import net.digitalbc.leafreader.ui.theme.LeafSecondary
import net.digitalbc.leafreader.ui.theme.Ochre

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

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp.dp
    val availableColumns = remember(screenWidthDp) {
        when {
            screenWidthDp >= 600.dp -> listOf(2, 3, 4, 6)
            screenWidthDp >= 380.dp -> listOf(2, 3, 4)
            else -> listOf(2, 3)
        }
    }
    // At more than 1.3x text on a compact width, three or more columns leave captions and "List options" a few
    // letters wide, so they truncate or break mid-word; two columns stay readable. Wider layouts are unchanged.
    val largeTextCompact = configuration.fontScale > 1.3f && screenWidthDp < 600.dp
    val actualColumns = libraryColumns.coerceIn(2, if (largeTextCompact) 2 else availableColumns.last())

    val allCompleted = scopedMembers.isNotEmpty() && scopedMembers.size == listComics.size && listComics.all { it.isCompleted }
    val nextUnread = listComics.firstOrNull { it.pageCount > 0 && !it.isCompleted }
        ?: listComics.firstOrNull()

    val continueButtonText = when {
        allCompleted && listComics.isNotEmpty() -> "Read from start: ${listComics.first().title}"
        nextUnread != null && nextUnread.lastPage > 0 -> "Continue: ${nextUnread.title}"
        nextUnread != null -> "Start: ${nextUnread.title}"
        else -> null
    }

    var showAddComicsDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var addSearchQuery by remember { mutableStateOf("") }
    var selectedToAdd by remember { mutableStateOf(emptySet<Long>()) }

    var selectedComicForOptions by remember { mutableStateOf<ComicEntity?>(null) }
    var comicToRemove by remember { mutableStateOf<ComicEntity?>(null) }

    if (detail != null) {
        JellyfinBrowserScreen(viewModel, onBack = { viewModel.closeJellyfinDetail() },
            onOpenComic = onOpenComic, onOpenLocal = { viewModel.closeJellyfinDetail() }, onOpenSettings = {})
        return
    }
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
        // App Bar
        Surface(
            color = LeafPrimary,
            modifier = Modifier.fillMaxWidth(),
            shadowElevation = 3.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = readingList?.name ?: "Reading list",
                        fontFamily = LeafDisplay,
                        fontSize = 18.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Custom reading list",
                        fontFamily = LeafText,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        letterSpacing = 0.sp,
                        color = CreamMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable {
                                renameInput = readingList?.name.orEmpty()
                                showRenameDialog = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Rename list",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ComicRose.copy(alpha = 0.85f))
                            .clickable { showDeleteDialog = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete list",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.matchParentSize().halftone(LeafSecondary, alpha = 0.05f))

            LazyVerticalGrid(
                columns = GridCells.Fixed(actualColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
                horizontalArrangement = Arrangement.spacedBy(if (actualColumns >= 4) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (actualColumns >= 4) 14.dp else 18.dp),
            ) {
                item(span = { GridItemSpan(actualColumns) }) {
                    Column {
                        androidx.compose.material3.FilterChip(selected = downloadedOnly, enabled = !offlineDownloads,
                            onClick = { viewModel.downloadedOnly.value = !downloadedOnly },
                            label = { Text("Downloaded only") }, modifier = Modifier.heightIn(min = 48.dp))
                        UnreadOnlyControl(unreadOnly, { viewModel.unreadOnly.value = it })
                        Text("${allMembers.size} list members · ${members.size} shown")
                    }
                }
                // Hero Card Header (Compact, Uncluttered Status Row)
                item(span = { GridItemSpan(actualColumns) }) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DeepInkSurface),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .comicShadow(offset = 3.dp, color = Color(0xB3000000)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Left Column: Unified Read Count Badge + Slim Progress Bar
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val completedCount = listComics.count { it.isCompleted }
                                val statusText = if (members.isEmpty()) {
                                    "0 shown"
                                } else if (scopedMembers.size != listComics.size) {
                                    "${scopedMembers.size} members · local status partial"
                                } else {
                                    "$completedCount of ${scopedMembers.size} read"
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(
                                            1.dp,
                                            if (allCompleted) LeafAccent.copy(alpha = 0.65f) else Ochre.copy(alpha = 0.6f),
                                            RoundedCornerShape(4.dp),
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = statusText,
                                        fontFamily = LeafText, fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        letterSpacing = 0.sp,
                                    )
                                }

                                if (listComics.isNotEmpty()) {
                                    val completedCount = listComics.count { it.isCompleted }
                                    val progressFraction = completedCount.toFloat() / scopedMembers.size.coerceAtLeast(1)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(1.5.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(progressFraction)
                                                .background(if (allCompleted) LeafAccent else Ochre),
                                        )
                                    }
                                }
                            }

                            // Bulk actions apply only when every visible member is a local copy.
                            if (listComics.isNotEmpty() && scopedMembers.size == listComics.size && !downloadedOnly) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // Mark Read/Unread Book-Status Icon Button
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(
                                                1.dp,
                                                if (allCompleted) ComicRose.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                                RoundedCornerShape(6.dp),
                                            )
                                            .clickable { viewModel.markReadingListRead(listId, !allCompleted) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BookStatusBadgeIcon(
                                            isAllCompleted = allCompleted,
                                            bookTint = if (allCompleted) ComicRose else MaterialTheme.colorScheme.onSurface,
                                            badgeColor = if (allCompleted) ComicRose else MaterialTheme.colorScheme.tertiary,
                                            badgeGlyphTint = Ink,
                                        )
                                    }

                                    // Compact Start / Continue Action Pill
                                    val targetComic = if (allCompleted) listComics.first() else (nextUnread ?: listComics.first())
                                    val shortActionLabel = when {
                                        allCompleted -> "Restart"
                                        targetComic.lastPage > 0 -> "Continue"
                                        else -> "Start"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Ochre)
                                            .border(1.5.dp, Ink, RoundedCornerShape(6.dp))
                                            .clickable { onOpenComic(targetComic.id) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                Icons.Default.PlayArrow,
                                                contentDescription = continueButtonText ?: shortActionLabel,
                                                tint = Ink,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = shortActionLabel,
                                                fontFamily = LeafText, fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                color = Ink,
                                                letterSpacing = 0.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Empty State or Comics Grid
                if (members.isEmpty()) {
                    item(span = { GridItemSpan(actualColumns) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (unreadOnly) "No unread members" else if (downloadedOnly) "No downloaded members" else "This list is empty",
                                    fontFamily = LeafDisplay,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (downloadedOnly) "Turn off Downloaded only to see every member. Your list is unchanged." else "Tap + ADD COMICS in the bottom corner to curate your reading order.",
                                    fontFamily = LeafText,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(members, key = { _, member -> member.reference.referenceKey }) { _, member ->
                        Column {
                            Text("#${member.reference.sortOrder + 1}", fontFamily = LeafDisplay,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            TextButton(onClick = { selectedMember = member },
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                            ) { Text("List options") }
                        }
                    }
                }
            }

            ExtendedFloatingActionButton(
                onClick = {
                    selectedToAdd = emptySet()
                    addSearchQuery = ""
                    showAddComicsDialog = true
                },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = DeepInk,
                shape = RoundedCornerShape(4.dp),
                elevation = FloatingActionButtonDefaults.elevation(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(20.dp),
                icon = {
                    Icon(Icons.Default.Add, contentDescription = "Add comics", tint = DeepInk)
                },
                text = {
                    Text(
                        text = "Add comics",
                        fontFamily = LeafText, fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = DeepInk,
                        letterSpacing = 0.sp,
                    )
                },
            )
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

    // Confirmation Dialog for Quick Remove (X)
    comicToRemove?.let { comic ->
        AlertDialog(
            onDismissRequest = { comicToRemove = null },
            title = {
                Text("Remove from reading list?", fontFamily = LeafDisplay, color = MaterialTheme.colorScheme.onSurface)
            },
            text = {
                Text(
                    "Remove \"${comic.title}\" from this reading list? The comic remains in your library.",
                    fontFamily = LeafText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeComicFromReadingList(listId, comic.id)
                        comicToRemove = null
                    }
                ) {
                    Text("REMOVE", fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = ComicRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { comicToRemove = null }) {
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
