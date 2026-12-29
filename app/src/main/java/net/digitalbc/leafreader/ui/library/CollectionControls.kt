package net.digitalbc.leafreader.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import net.digitalbc.leafreader.ui.theme.*

internal enum class PlayKind { START, CONTINUE, AGAIN }

/** What the pill's play button opens. */
internal data class PlayTarget(val title: String, val kind: PlayKind)

/** Series and list covers: two or three across on a phone, the library's choice on wider screens. */
@Composable
internal fun collectionColumns(saved: Int): Int {
    val configuration = LocalConfiguration.current
    return when {
        configuration.screenWidthDp >= 600 -> saved.coerceIn(2, 6)
        // Three columns leave captions a few letters wide at large text sizes.
        configuration.fontScale > 1.3f -> 2
        else -> saved.coerceIn(2, 3)
    }
}

@Composable
internal fun CollectionHeader(title: String, subtitle: String?, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Surface(color = LeafPrimary, contentColor = PaperWhite, modifier = Modifier.fillMaxWidth(), shadowElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.collection_back))
            }
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontFamily = LeafDisplay, fontSize = 18.sp, lineHeight = 22.sp,
                    maxLines = if (subtitle == null && LocalConfiguration.current.fontScale > 1.3f) 2 else 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                if (subtitle != null) Text(subtitle, fontFamily = LeafText, fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = if (LocalConfiguration.current.fontScale > 1.3f) 2 else 1,
                    overflow = TextOverflow.Ellipsis, color = PaperWhite.copy(alpha = 0.8f))
            }
            action?.invoke()
        }
    }
}

/** "1 of 3 read · Next: Title", led by the volume where the series has one. */
@Composable
internal fun collectionSubtitle(read: Int, total: Int, next: String?, volume: String? = null): String = listOfNotNull(
    volume?.takeIf { it.isNotBlank() },
    if (total == 0) stringResource(R.string.collection_no_comics) else stringResource(R.string.collection_read_count, read, total),
    next?.let { stringResource(R.string.collection_next, it) },
).joinToString(" · ")

@Composable
internal fun CollectionPill(hasComics: Boolean, unreadOnly: Boolean, onUnreadOnly: (Boolean) -> Unit,
    allRead: Boolean, canMarkAll: Boolean, onMarkAll: (Boolean) -> Unit, play: PlayTarget?, onPlay: () -> Unit,
    onAdd: () -> Unit, onRemove: (() -> Unit)?, modifier: Modifier = Modifier,
    more: (@Composable (dismiss: () -> Unit) -> Unit)? = null) {
    PillBar(modifier) {
        if (hasComics) {
            val unreadDescription = stringResource(R.string.pill_unread_description)
            PillAction(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.pill_unread), unreadDescription,
                checked = unreadOnly, onClick = { onUnreadOnly(!unreadOnly) })
            PillAction(if (allRead) Icons.AutoMirrored.Filled.Undo else Icons.Outlined.CheckCircle,
                stringResource(if (allRead) R.string.pill_unread_all else R.string.pill_read_all),
                stringResource(if (allRead) R.string.pill_unread_all_description else R.string.pill_read_all_description),
                enabled = canMarkAll, onClick = { onMarkAll(!allRead) })
        }
        if (play != null) {
            val description = stringResource(when (play.kind) {
                PlayKind.START -> R.string.pill_play_start
                PlayKind.CONTINUE -> R.string.pill_play_continue
                PlayKind.AGAIN -> R.string.pill_play_again
            }, play.title)
            PillPlay(description, busy = false, onPlay)
        }
        PillAction(Icons.Default.Add, stringResource(R.string.pill_add), stringResource(R.string.library_add_comics), onClick = onAdd)
        if (onRemove != null && hasComics) PillAction(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.pill_remove),
            stringResource(R.string.pill_remove_description), onClick = onRemove)
        if (more != null) {
            var expanded by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth()) {
                    PillAction(Icons.Default.MoreHoriz, stringResource(R.string.pill_more),
                        stringResource(R.string.pill_more_description), onClick = { expanded = true })
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.widthIn(min = 250.dp),
                    shape = RoundedCornerShape(14.dp), containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                    more { expanded = false }
                }
            }
        }
    }
}

/** The pill's gold button. While [busy] it shows a spinner, and pressing it stops the work. */
@Composable
internal fun PillPlay(description: String, busy: Boolean, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 6.dp).size(60.dp).clip(CircleShape).background(LeafAccent)
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(26.dp).clearAndSetSemantics { }, color = DeepInk, strokeWidth = 3.dp)
        else Icon(Icons.Default.PlayArrow, null, Modifier.size(32.dp), tint = DeepInk)
    }
}

@Composable
internal fun RowScope.PillAction(icon: ImageVector, label: String, description: String, checked: Boolean? = null,
    enabled: Boolean = true, onClick: () -> Unit) {
    val on = checked == true
    val action = if (checked != null) Modifier.toggleable(on, enabled = enabled, role = Role.Switch) { onClick() }
        else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(if (on) pillSelectedColor() else Color.Transparent)
        .then(action).semantics(mergeDescendants = true) { contentDescription = description }
        .heightIn(min = 56.dp).padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
        PillLabel(icon, label, on, enabled)
    }
}

/** How long a bulk mark stays undoable once it is waiting for a screen that can show it. */
private const val ReadUndoWindowMs = 2 * 60_000L

/**
 * Offers Undo for the latest "Read all" on any screen that hosts it (the library, a series, a list). Leaving a
 * screen only cancels the snackbar showing it: the offer stays with the view model and is shown in full by the
 * next hosting screen, and its message names the series or list it belongs to.
 */
@Composable
internal fun ReadAllUndo(viewModel: LibraryViewModel, host: SnackbarHostState) {
    val undo by viewModel.readUndo.collectAsStateWithLifecycle()
    val action = stringResource(R.string.collection_undo)
    val read = stringResource(R.string.collection_marked_read)
    val unread = stringResource(R.string.collection_marked_unread)
    val readNamed = stringResource(R.string.collection_marked_read_named, undo?.label.orEmpty())
    val unreadNamed = stringResource(R.string.collection_marked_unread_named, undo?.label.orEmpty())
    LaunchedEffect(undo) {
        val current = undo ?: return@LaunchedEffect
        if (System.currentTimeMillis() - current.at > ReadUndoWindowMs) {
            viewModel.consumeReadUndo(current)
            return@LaunchedEffect
        }
        val text = when {
            current.label.isEmpty() -> if (current.read) read else unread
            else -> if (current.read) readNamed else unreadNamed
        }
        // Long, because nothing asked for confirmation first. Cancellation (leaving the screen) throws.
        val result = host.showSnackbar(text, action, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoReadAll(current) else viewModel.consumeReadUndo(current)
    }
}

@Composable
internal fun RemoveComicsDialog(comics: List<ComicEntity>, onRemove: (Set<Long>) -> Unit, onDismiss: () -> Unit) =
    RemoveComicsDialog(comics.map { OrderRow(it.id.toString(), it.title, it.coverPath) },
        note = stringResource(R.string.removed_comics_stay),
        onRemove = { keys -> onRemove(keys.map { it.toLong() }.toSet()) }, onDismiss = onDismiss)

@Composable
internal fun RemoveComicsDialog(comics: List<OrderRow>, note: String, onRemove: (Set<String>) -> Unit, onDismiss: () -> Unit,
    selectAll: Boolean = false, loadRemoteCover: (suspend (JellyfinItem) -> Bitmap?)? = null) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.remove_comics_title), fontFamily = LeafDisplay) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (selectAll) TextButton(onClick = {
                    picked = if (picked.size == comics.size) emptySet() else comics.map { it.key }.toSet()
                }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.tertiary)) {
                    Text(stringResource(if (picked.size == comics.size) R.string.remove_clear_all
                        else R.string.library_select_all), fontFamily = LeafText, fontWeight = FontWeight.Bold)
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(comics, key = { it.key }) { comic ->
                        val on = comic.key in picked
                        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) {
                            picked = if (on) picked - comic.key else picked + comic.key
                        }.heightIn(min = 64.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OrderCover(comic, loadRemoteCover)
                            Column(Modifier.weight(1f)) {
                                Text(comic.title, fontFamily = LeafText, fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                comic.detail?.let { Text(it, fontFamily = LeafText, fontSize = 12.sp) }
                            }
                            Checkbox(on, onCheckedChange = null, colors = CheckboxDefaults.colors(
                                checkedColor = LeafAccent, checkmarkColor = DeepInk))
                        }
                    }
                }
                Text(note, fontFamily = LeafText, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { onRemove(picked) }, enabled = picked.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.remove_comics_count, picked.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurface)) { Text(stringResource(R.string.order_cancel)) }
        })
}

@Composable
internal fun SmallCover(path: String?) {
    Box(Modifier.size(36.dp, 50.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surface)) {
        rememberCover(path)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** The small label on a cover: an issue number, or a place in the reading order. */
@Composable
internal fun CoverBadge(text: String, modifier: Modifier = Modifier, spoken: Boolean = false) {
    Text(text, modifier.clip(RoundedCornerShape(3.dp)).background(DeepInk.copy(alpha = 0.88f))
        .padding(horizontal = 6.dp, vertical = 2.dp).then(if (spoken) Modifier else Modifier.clearAndSetSemantics { }),
        color = PaperWhite, fontFamily = LeafText, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}
