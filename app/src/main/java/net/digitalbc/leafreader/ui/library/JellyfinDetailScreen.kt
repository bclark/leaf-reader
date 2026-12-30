package net.digitalbc.leafreader.ui.library

import android.graphics.Bitmap
import android.text.Html
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.Ochre
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.jellyfin.*
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import java.text.NumberFormat

/** A cover is decorative beside the title; an unavailable image never blocks details. */
@Composable
internal fun JellyfinCover(
    item: JellyfinItem,
    modifier: Modifier = Modifier,
    load: (suspend () -> Bitmap?)? = null,
) {
    val bitmap by produceState<Bitmap?>(null, item.id, item.imageTag, load) {
        value = null
        value = load?.invoke()
    }
    JellyfinCoverImage(bitmap, modifier)
}

@Composable
internal fun JellyfinCoverImage(bitmap: Bitmap?, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
internal fun JellyfinDetailScreen(
    state: JellyfinDetailState,
    onRead: () -> Unit,
    importing: Boolean,
    importProgress: Float?,
    importDetail: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onCheckCopy: () -> Unit = {},
    cover: @Composable (JellyfinItem, Modifier) -> Unit,
    onCreator: ((JellyfinPerson) -> Unit)? = null,
    onSync: (() -> Unit)? = null,
    syncing: Boolean = false,
    syncError: String? = null,
    onRemoveDownload: (() -> Unit)? = null,
    removingDownload: Boolean = false,
    confirmRemovalRequired: Boolean = true,
    inShelf: Boolean = false,
    onToggleShelf: (() -> Unit)? = null,
    onAddToList: (() -> Unit)? = null,
) {
    var confirmRemoval by remember(state.identity) { mutableStateOf(false) }
    if (confirmRemoval && onRemoveDownload != null) {
        AlertDialog(onDismissRequest = { confirmRemoval = false },
            title = { Text(stringResource(R.string.remove_download)) },
            text = { Text(stringResource(R.string.remove_download_explanation)) },
            confirmButton = {
                TextButton(onClick = { confirmRemoval = false; onRemoveDownload() },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text(stringResource(R.string.remove_download))
                }
            }, dismissButton = {
                TextButton(onClick = { confirmRemoval = false }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text(stringResource(R.string.cancel))
                }
            })
    }
    val item = state.details?.item ?: state.item
    val removeDownload = onRemoveDownload?.takeIf { state.localComic?.source == "jellyfin" }?.let { remove ->
        { if (confirmRemovalRequired) confirmRemoval = true else remove() }
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        CollectionHeader(stringResource(R.string.jellyfin_comic_details), subtitle = null, onBack = onBack) {
            DetailMenu(state, importing, onAddToList, onDownload, removeDownload, onSync,
                busy = syncing || removingDownload, inShelf, onToggleShelf)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter) {
            val largeText = LocalDensity.current.fontScale >= 1.5f
            val wide = maxWidth >= 600.dp && !largeText
            val inset = if (wide) 24.dp else 16.dp
            LazyColumn(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = inset, top = inset, end = inset, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                item(key = "hero") {
                    val art = Modifier.width(if (wide) 200.dp else 128.dp).aspectRatio(2f / 3f)
                    val actions: @Composable () -> Unit = {
                        DetailActions(state, importing, importProgress, importDetail, onRead, onCancel, onCheckCopy,
                            syncing, syncError, removingDownload, inShelf, onToggleShelf, stacked = largeText)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        if (largeText) {
                            cover(item, art)
                            DetailHeading(item, state, wide)
                        } else Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            cover(item, art)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                DetailHeading(item, state, wide)
                                if (wide) actions()
                            }
                        }
                        if (!wide) actions()
                    }
                }
                if (state.details?.fromCache == true) item { Text(stringResource(R.string.creator_saved_scope)) }
                if (state.loading) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Text(stringResource(R.string.jellyfin_loading_details))
                        }
                    }
                } else if (state.failure != null) {
                    item {
                        val description = when (state.failure) {
                            JellyfinFailureKind.AUTHENTICATION -> R.string.jellyfin_error_auth_expired_desc
                            JellyfinFailureKind.ACCESS_DENIED -> R.string.jellyfin_error_access_denied_desc
                            JellyfinFailureKind.NOT_FOUND -> R.string.jellyfin_detail_not_found
                            else -> R.string.jellyfin_detail_load_failed
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(description), color = MaterialTheme.colorScheme.error)
                            DetailSecondaryButton(R.string.jellyfin_retry, onClick = onRetry)
                        }
                    }
                }
                state.details?.let { details ->
                    if (details.overview != null || details.genres.isNotEmpty()) item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            details.overview?.let { overview ->
                                DetailSectionTitle(stringResource(R.string.jellyfin_synopsis))
                                SelectionContainer {
                                    Text(Html.fromHtml(overview, Html.FROM_HTML_MODE_COMPACT).toString().trim(),
                                        style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                            if (details.genres.isNotEmpty()) Text(details.genres.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (details.people.isNotEmpty()) item(key = "creators") {
                        DetailCredits(details.people, state.identity, onCreator,
                            columns = if (wide) 2 else 1, stacked = largeText)
                    }
                }
            }
        }
    }
    }
}

/** Everything that is not reading: hidden entirely when the comic offers none of it right now. */
@Composable
private fun DetailMenu(state: JellyfinDetailState, importing: Boolean, onAddToList: (() -> Unit)?, onDownload: () -> Unit,
    onRemoveDownload: (() -> Unit)?, onSync: (() -> Unit)?, busy: Boolean, inShelf: Boolean, onToggleShelf: (() -> Unit)?) {
    val settled = !state.checkingLocal && !state.localCopyFailure
    val local = settled && state.localComic != null
    val canDownload = settled && !local && !importing && state.failure == null && state.details?.item?.isImportable == true
    if (onAddToList == null && onToggleShelf == null && !canDownload && !(local && (onRemoveDownload != null || onSync != null))) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.jellyfin_manage_comic))
        }
        ActionMenu(open, { open = false }) {
            onAddToList?.let { ActionMenuItem(R.string.add_to_reading_list, Icons.AutoMirrored.Filled.PlaylistAdd) { open = false; it() } }
            if (canDownload) ActionMenuItem(R.string.jellyfin_download_offline, Icons.Outlined.FileDownload) { open = false; onDownload() }
            if (local) {
                onRemoveDownload?.let { ActionMenuItem(R.string.remove_download, Icons.Outlined.Delete, enabled = !busy) { open = false; it() } }
                onSync?.let { ActionMenuItem(R.string.sync_reading_position, Icons.Default.Sync, enabled = !busy) { open = false; it() } }
            }
            onToggleShelf?.let {
                if (inShelf) ActionMenuItem(R.string.jellyfin_remove_from_leaf, Icons.Outlined.RemoveCircleOutline,
                    destructive = true) { open = false; it() }
                else ActionMenuItem(R.string.jellyfin_add_to_leaf, Icons.Default.Add) { open = false; it() }
            }
        }
    }
}

@Composable
private fun DetailSecondaryButton(label: Int, modifier: Modifier = Modifier, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant)) { Text(stringResource(label)) }

@Composable
private fun DetailActions(
    state: JellyfinDetailState,
    importing: Boolean,
    progress: Float?,
    importDetail: String?,
    onRead: () -> Unit,
    onCancel: () -> Unit,
    onCheckCopy: () -> Unit,
    syncing: Boolean,
    syncError: String?,
    removingDownload: Boolean,
    inShelf: Boolean,
    onToggleShelf: (() -> Unit)?,
    stacked: Boolean,
) {
    val comic = state.localComic
    val add = onToggleShelf?.takeIf { !inShelf }
    val note = MaterialTheme.typography.bodyMedium
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            state.checkingLocal -> DetailBusy(R.string.jellyfin_checking_copy)
            state.localCopyFailure -> {
                Text(stringResource(R.string.jellyfin_copy_unavailable), color = MaterialTheme.colorScheme.error)
                DetailSecondaryButton(R.string.jellyfin_check_copy, onClick = onCheckCopy)
            }
            importing && comic == null -> {
                Text(importDetail ?: stringResource(R.string.importing))
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary)
                else LinearProgressIndicator(progress = { progress }, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.fillMaxWidth())
                DetailSecondaryButton(R.string.cancel_download, onClick = onCancel)
            }
            comic != null || (state.details != null && state.failure == null && state.details.item.isImportable) -> {
                val label = when {
                    comic == null -> R.string.jellyfin_read
                    comic.isCompleted -> R.string.detail_read_again
                    comic.lastPage > 0 || comic.lastSlot > 0 -> R.string.detail_continue
                    else -> R.string.jellyfin_read
                }
                val read: @Composable (Modifier) -> Unit = { modifier ->
                    Button(onClick = onRead, enabled = !removingDownload, modifier = modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ochre, contentColor = Ink)) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(label))
                    }
                }
                if (add == null || stacked) {
                    read(Modifier.fillMaxWidth())
                    add?.let { DetailSecondaryButton(R.string.jellyfin_add_to_leaf, Modifier.fillMaxWidth(), it) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    read(Modifier.weight(1f))
                    DetailSecondaryButton(R.string.jellyfin_add_to_leaf, Modifier.weight(1f), add)
                }
                Text(listOfNotNull(
                    stringResource(if (comic != null) R.string.detail_on_device else R.string.detail_downloads_first),
                    if (inShelf) stringResource(R.string.detail_in_library) else null).joinToString(" "),
                    style = note, color = quiet)
            }
            state.details != null && state.failure == null -> Text(stringResource(R.string.jellyfin_detail_unsupported))
            // The server is out of reach, but a comic saved earlier can still be added or removed.
            add != null && !state.loading -> DetailSecondaryButton(R.string.jellyfin_add_to_leaf, onClick = add)
        }
        if (comic != null) syncError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (comic != null && (syncing || removingDownload)) DetailBusy(R.string.loading)
    }
}

@Composable
private fun DetailBusy(label: Int) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(label))
}

@Composable
private fun DetailHeading(item: JellyfinItem, state: JellyfinDetailState, wide: Boolean) {
    val details = state.details
    val comic = state.localComic
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.name, fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = if (wide) 30.sp else 24.sp,
            lineHeight = if (wide) 36.sp else 29.sp, modifier = Modifier.semantics { heading() })
        val meta = listOfNotNull(item.seriesName?.takeIf { it.isNotBlank() },
            details?.indexNumber?.let { stringResource(R.string.detail_issue, NumberFormat.getIntegerInstance().format(it)) },
            item.productionYear?.toString())
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = quiet)
        val percentage = details?.playedPercentage
        when {
            comic != null && comic.isCompleted -> Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                Text(stringResource(R.string.detail_read_state), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold)
            }
            comic != null && comic.pageCount > 0 && (comic.lastPage > 0 || comic.lastSlot > 0) -> {
                val page = comic.lastPage.coerceIn(0, comic.pageCount - 1) + 1
                Text(stringResource(R.string.detail_page, page, comic.pageCount), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { page.toFloat() / comic.pageCount }, color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth().clearAndSetSemantics { })
            }
            comic != null -> if (comic.pageCount > 0) Text(pluralStringResource(R.plurals.library_page_count,
                comic.pageCount, comic.pageCount), style = MaterialTheme.typography.bodyMedium)
            details == null -> Unit
            else -> when {
                item.played -> stringResource(R.string.jellyfin_read_on_server)
                percentage != null -> stringResource(R.string.jellyfin_server_percent,
                    NumberFormat.getPercentInstance().format(percentage / 100.0))
                item.playbackPositionTicks > 0L -> stringResource(R.string.jellyfin_in_progress_on_server)
                else -> null
            }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun DetailSectionTitle(title: String) = Text(title, style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

internal val JellyfinPerson.isCoverArtistCredit: Boolean
    get() = listOfNotNull(type, role).any { value ->
        value.lowercase().filterNot { it.isWhitespace() || it == '-' || it == '_' } == "coverartist"
    }

@Composable
private fun DetailCredits(people: List<JellyfinPerson>, identity: JellyfinItemIdentity?,
    onCreator: ((JellyfinPerson) -> Unit)?, columns: Int, stacked: Boolean) {
    val (covers, story) = remember(people) { people.partition { it.isCoverArtistCredit } }
    var expanded by rememberSaveable(identity) { mutableStateOf(false) }
    Column {
        DetailSectionTitle(stringResource(R.string.jellyfin_creators))
        Spacer(Modifier.height(8.dp))
        story.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { CreditRow(it, onCreator, stacked, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (covers.isNotEmpty()) {
            val description = stringResource(if (expanded) R.string.jellyfin_detail_expanded else R.string.jellyfin_detail_collapsed)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = description }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.jellyfin_cover_artists_count, covers.size), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Icon(Icons.Filled.ExpandMore, null, Modifier.rotate(if (expanded) 180f else 0f))
            }
            AnimatedVisibility(expanded) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    covers.forEach { person ->
                        val label = stringResource(R.string.creator_find_accessibility, person.name, creatorRole(person))
                        // 48dp to touch, 36dp to see.
                        Box((if (onCreator == null) Modifier else Modifier
                            .clickable(role = Role.Button) { onCreator(person) }
                            .semantics { contentDescription = label }).heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center) {
                            Text(person.name, (if (onCreator == null) Modifier else Modifier.clearAndSetSemantics { })
                                .padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditRow(person: JellyfinPerson, onCreator: ((JellyfinPerson) -> Unit)?, stacked: Boolean, modifier: Modifier) {
    val role = creatorRole(person)
    val label = stringResource(R.string.creator_find_accessibility, person.name, role)
    Column(modifier) {
        HorizontalDivider()
        Row((if (onCreator == null) Modifier else Modifier.clickable(role = Role.Button) { onCreator(person) }
            .semantics { contentDescription = label }).fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // The button's own label already carries the role and name; keep the visible text out of the merged node.
            val quiet = if (onCreator == null) Modifier else Modifier.clearAndSetSemantics { }
            val roleText: @Composable (Modifier) -> Unit = {
                Text(role, it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Names wrap instead of clipping (LEAF-22).
            val name: @Composable (Modifier) -> Unit = {
                Text(person.name, it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            }
            if (stacked) Column(Modifier.weight(1f).padding(vertical = 8.dp).then(quiet)) { roleText(Modifier); name(Modifier) }
            else Row(Modifier.weight(1f).padding(vertical = 8.dp).then(quiet), verticalAlignment = Alignment.CenterVertically) {
                roleText(Modifier.width(72.dp)); Spacer(Modifier.width(8.dp)); name(Modifier.weight(1f))
            }
            if (onCreator != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun creatorRole(person: JellyfinPerson): String = when (
    (person.role?.takeIf { it.isNotBlank() } ?: person.type).orEmpty().lowercase()
) {
    "writer", "author" -> stringResource(R.string.creator_role_writer)
    "artist", "penciller", "penciler" -> stringResource(R.string.creator_role_artist)
    "colorist", "colourist", "colors", "colours" -> stringResource(R.string.creator_role_colorist)
    "inker" -> stringResource(R.string.creator_role_inker)
    "letterer" -> stringResource(R.string.creator_role_letterer)
    "editor" -> stringResource(R.string.creator_role_editor)
    "coverartist", "cover artist", "cover_artist", "cover-artist" -> stringResource(R.string.creator_role_cover_artist)
    else -> person.role?.takeIf { it.isNotBlank() } ?: stringResource(R.string.creator_role_creator)
}

@Preview(name = "Detail • Phone dark", widthDp = 390, heightDp = 844,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Detail • Tablet light", widthDp = 840, heightDp = 1000, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Detail • Large creator text", widthDp = 390, heightDp = 844, fontScale = 2f)
@Composable
internal fun JellyfinDetailPreview() {
    ComicReaderTheme(mode = ThemeMode.SYSTEM) {
        val syntheticCover = remember { Bitmap.createBitmap(IntArray(96 * 144) { pixel ->
            if (pixel % 96 < 48) 0xFF1C3A27.toInt() else 0xFFD4AF37.toInt()
        }, 96, 144, Bitmap.Config.ARGB_8888) }
        val item = JellyfinItem("synthetic", "The Paper Forest — Volume 1", false,
            container = "cbz", seriesName = "The Paper Forest", productionYear = 2026)
        JellyfinDetailScreen(
            JellyfinDetailState(item, JellyfinItemIdentity("fixture", "fixture", item.id), false,
                JellyfinItemDetails(JellyfinItemIdentity("fixture", "fixture", item.id), item,
                    overview = "A synthetic preview: a cartographer follows a forgotten trail through a forest of stories.",
                    people = listOf(JellyfinPerson("Alexandria Fernández Example", "Writer"),
                        JellyfinPerson("B. Example", "Artist")),
                    genres = listOf("Adventure"), indexNumber = 1, playedPercentage = 25.0)),
            {}, false, null, null, {}, {}, {}, {},
            cover = { _, modifier -> JellyfinCoverImage(syntheticCover, modifier) },
            onCreator = {},
        )
    }
}

@Preview(name = "Local Continue • Large text", widthDp = 390, heightDp = 844, fontScale = 2f)
@Preview(name = "Local Continue • Tablet", widthDp = 840, heightDp = 1000)
@Composable
internal fun JellyfinLocalReadPreview() {
    ComicReaderTheme(mode = ThemeMode.DARK) {
        val item = JellyfinItem("synthetic", "The Paper Forest", false)
        val comic = net.digitalbc.leafreader.data.db.ComicEntity(
            id = 42, title = item.name, filePath = "/synthetic.cbz", coverPath = null,
            format = "cbz", pageCount = 20, lastPage = 4, lastSlot = 2,
            dateAdded = 0L, lastOpened = 1L,
        )
        JellyfinDetailScreen(
            state = JellyfinDetailState(item, JellyfinItemIdentity("fixture", "fixture", item.id),
                loading = false, failure = JellyfinFailureKind.UNAVAILABLE, localComic = comic),
            onRead = {}, importing = false, importProgress = null, importDetail = null,
            onBack = {}, onRetry = {}, onDownload = {}, onCancel = {},
            cover = { value, modifier -> JellyfinCover(value, modifier) },
        )
    }
}

@Preview(name = "Detail • Large text error", widthDp = 390, heightDp = 844, fontScale = 2f)
@Composable
internal fun JellyfinDetailErrorPreview() {
    ComicReaderTheme(mode = ThemeMode.DARK) {
        val item = JellyfinItem("synthetic", "A comic with unavailable metadata", false)
        JellyfinDetailScreen(JellyfinDetailState(item, null, false, failure = JellyfinFailureKind.AUTHENTICATION),
            {}, false, null, null, {}, {}, {}, {},
            cover = { comic, modifier -> JellyfinCover(comic, modifier) })
    }
}
