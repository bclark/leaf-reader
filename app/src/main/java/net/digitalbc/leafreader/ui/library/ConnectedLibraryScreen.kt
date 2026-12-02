package net.digitalbc.leafreader.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueView
import net.digitalbc.leafreader.data.settings.AppSettings

@Composable
fun ConnectedLibraryScreen(
    catalogue: JellyfinCatalogueViewModel,
    library: LibraryViewModel,
    settings: AppSettings,
    initialQuery: String = "",
    onOpenComic: (Long) -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by catalogue.state.collectAsStateWithLifecycle()
    val detail by library.jellyfinDetail.collectAsStateWithLifecycle()
    val revision by settings.jellyfinShelfChanges.collectAsStateWithLifecycle()
    val booksLibrary = state.library?.takeIf { it.collectionType.equals("books", true) }
    val shelfIds = remember(catalogue.positionScope, revision) { settings.jellyfinShelf().map { it.item.id }.toSet() }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var search by rememberSaveable { mutableStateOf(initialQuery) }
    var unread by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable(state.library?.id, search, unread) { mutableStateOf<String?>(null) }

    LaunchedEffect(catalogue.positionScope) { if (settings.hasJellyfinConfig) catalogue.ensure() }
    LaunchedEffect(query) {
        if (query.trim() != search) {
            delay(350)
            search = query.trim()
        }
    }
    LaunchedEffect(booksLibrary?.id, search, unread) {
        if (booksLibrary != null) catalogue.browse(JellyfinCatalogueView.SERIES, search, unread)
    }
    if (detail != null) {
        JellyfinBrowserScreen(library, onBack = library::closeJellyfinDetail,
            onOpenComic = onOpenComic, onOpenLocal = onBack, onOpenSettings = onOpenSettings)
        return
    }
    val current = query.trim() == search && booksLibrary != null && state.accountScope == catalogue.positionScope &&
        state.view == JellyfinCatalogueView.SERIES && state.search == search && state.unreadOnly == unread
    val groups = if (current) state.seriesGroups else emptyList()
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.jellyfin_browse_back))
            }
            Text(stringResource(R.string.jellyfin_browse), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.jellyfin_browse_settings)) }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text(stringResource(R.string.jellyfin_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search = query.trim(); focus.clearFocus() }),
            trailingIcon = {
                TextButton(onClick = { search = query.trim(); focus.clearFocus() }) {
                    Text(stringResource(R.string.jellyfin_browse_go))
                }
            },
        )
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                FilterChip(selected = unread, onClick = { unread = !unread },
                    label = { Text(stringResource(R.string.jellyfin_browse_unread)) })
            }
            val books = state.libraries.filter { it.collectionType.equals("books", true) }
            if (booksLibrary == null && books.isNotEmpty()) {
                item { Text(stringResource(R.string.jellyfin_browse_choose_library)) }
            }
            if (booksLibrary == null || books.size > 1) {
                items(books, key = { "library:${it.id}" }) { bookLibrary ->
                    TextButton(onClick = { catalogue.chooseLibrary(bookLibrary) },
                        enabled = bookLibrary != state.library) { Text(bookLibrary.name) }
                }
            }
            if (state.loading || (booksLibrary != null && !current && state.launchFailure == null) ||
                (state.indexing && groups.isEmpty())) item { CircularProgressIndicator(Modifier.size(28.dp)) }
            if (state.hasMore || state.indexing || (search.isBlank() && !state.indexComplete && state.library != null)) {
                item { Text(stringResource(R.string.jellyfin_browse_partial), style = MaterialTheme.typography.bodySmall) }
            }
            if (state.offline && groups.isNotEmpty()) {
                item { Text(stringResource(R.string.jellyfin_browse_saved), style = MaterialTheme.typography.bodySmall) }
            }
            when {
                state.error != null || state.indexError != null || state.launchFailure != null -> item {
                    Text(state.error ?: state.indexError ?: stringResource(R.string.jellyfin_browse_unavailable))
                    TextButton(onClick = { if (state.library == null || state.launchFailure != null) catalogue.ensureRetry()
                        else catalogue.retryView() }) { Text(stringResource(R.string.jellyfin_browse_retry)) }
                }
                state.loaded && booksLibrary == null && state.libraries.none { it.collectionType.equals("books", true) } ->
                    item { Text(stringResource(R.string.jellyfin_browse_no_books)) }
                current && state.loaded && !state.loading && !state.indexing && !state.hasMore && groups.isEmpty() ->
                    item { Text(stringResource(R.string.jellyfin_browse_no_matches)) }
            }
            groups.forEach { group ->
                item(key = "group:${group.key}") {
                    Row(Modifier.fillMaxWidth().then(if (search.isBlank())
                        Modifier.clickable { expanded = if (expanded == group.key) null else group.key } else Modifier)
                        .heightIn(min = 56.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(group.name, style = MaterialTheme.typography.titleMedium)
                            val unreadCount = group.entries.count { it.played == false }
                            Text(pluralStringResource(R.plurals.jellyfin_browse_unread_count, unreadCount, unreadCount),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (search.isBlank()) Text(if (expanded == group.key) "−" else "+")
                    }
                    HorizontalDivider()
                }
                if (expanded == group.key || search.isNotBlank()) items(group.entries, key = { "entry:${it.item.id}" }) { entry ->
                    val inLeaf = entry.item.id in shelfIds
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { library.openJellyfinDetail(entry.item, entry) }.padding(vertical = 8.dp)) {
                            Text(entry.item.name, style = MaterialTheme.typography.bodyLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(when {
                                    entry.played == null -> R.string.jellyfin_browse_unknown
                                    entry.played == true -> R.string.jellyfin_browse_read
                                    entry.item.playbackPositionTicks > 0 -> R.string.jellyfin_browse_in_progress
                                    else -> R.string.jellyfin_browse_unread
                                }), style = MaterialTheme.typography.bodySmall)
                                if (inLeaf) Text(stringResource(R.string.jellyfin_in_leaf), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(onClick = {
                            if (state.accountScope == catalogue.positionScope) settings.toggleJellyfinShelf(entry)
                        }) {
                            Text(stringResource(if (inLeaf) R.string.jellyfin_remove_from_leaf else R.string.jellyfin_add_to_leaf))
                        }
                    }
                    HorizontalDivider()
                }
            }
            if (current && state.hasMore) item {
                OutlinedButton(enabled = !state.loading && state.error == null, onClick = { catalogue.load(more = true) }) {
                    Text(stringResource(R.string.jellyfin_browse_more))
                }
            }
        }
    }
}
