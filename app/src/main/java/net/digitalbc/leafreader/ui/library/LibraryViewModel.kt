package net.digitalbc.leafreader.ui.library

import android.net.Uri
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import net.digitalbc.leafreader.ComicReaderApp
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.db.ReadingListEntity
import net.digitalbc.leafreader.data.library.LibraryRepository
import net.digitalbc.leafreader.data.settings.AppSettings
import net.digitalbc.leafreader.data.smb.SmbEntry
import net.digitalbc.leafreader.data.smb.SmbBrowserState
import net.digitalbc.leafreader.data.smb.SmbBrowserLogic
import net.digitalbc.leafreader.data.smb.SmbClient
import net.digitalbc.leafreader.data.smb.SmbErrors
import net.digitalbc.leafreader.data.smb.SmbImportPhase
import net.digitalbc.leafreader.data.smb.SmbImportProgress
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinBreadcrumb
import net.digitalbc.leafreader.data.jellyfin.JellyfinBrowserLogic
import net.digitalbc.leafreader.data.jellyfin.JellyfinBrowserState
import net.digitalbc.leafreader.data.jellyfin.JellyfinException
import net.digitalbc.leafreader.data.jellyfin.JellyfinFailureKind
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import net.digitalbc.leafreader.data.jellyfin.JellyfinAuth
import net.digitalbc.leafreader.data.jellyfin.JellyfinItemDetails
import net.digitalbc.leafreader.data.jellyfin.JellyfinItemIdentity
import net.digitalbc.leafreader.data.jellyfin.JellyfinLibraryEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinView
import net.digitalbc.leafreader.data.jellyfin.JellyfinItemsResult
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class LibraryFilter(val label: String) {
    SERIES("SERIES"),
    READING_LISTS("LISTS"),
    ALL("ALL"),
    OFFLINE("OFFLINE"),
}

sealed interface LibraryItem {
    data class SingleComic(val comic: ComicEntity) : LibraryItem

    data class SeriesStack(
        val seriesName: String,
        val volume: String?,
        val issues: List<ComicEntity>,
        val topCoverComic: ComicEntity,
        val totalIssues: Int,
        val unreadIssues: Int,
        val progressFraction: Float,
    ) : LibraryItem

    data class ReadingListItem(
        val readingList: ReadingListEntity,
        val previewComics: List<ComicEntity>,
        val itemCount: Int,
    ) : LibraryItem
}

data class LibraryRows(
    val filter: LibraryFilter? = null,
    val query: String = "",
    val unreadOnly: Boolean = false,
    val items: List<LibraryItem> = emptyList(),
    val selectableComicIds: Set<Long> = emptySet(),
    val recentlyAdded: Boolean = false,
)

data class JellyfinDetailState(
    val item: JellyfinItem,
    val identity: JellyfinItemIdentity?,
    val loading: Boolean = true,
    val details: JellyfinItemDetails? = null,
    val failure: JellyfinFailureKind? = null,
    val localComic: ComicEntity? = null,
    val checkingLocal: Boolean = false,
    val localCopyFailure: Boolean = false,
    val readyComicId: Long? = null,
    val catalogueEntry: JellyfinCatalogueEntry? = null,
)

/** One local picker batch. Only retained repository successes appear in [importedComicIds]. */
data class FileImportState(
    val operationId: Long,
    val requestedCount: Int,
    val finished: Boolean = false,
    val importedComicIds: List<Long> = emptyList(),
    val failedCount: Int = 0,
    val cancelled: Boolean = false,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: LibraryRepository,
    private val settings: AppSettings,
    private val loadJellyfinDetails: suspend (JellyfinItemIdentity) -> Result<JellyfinItemDetails> = repository::getJellyfinItemDetails,
    private val jellyfinAuth: () -> JellyfinAuth? = repository::getJellyfinAuth,
    private val loadLocalJellyfinComic: suspend (JellyfinItemIdentity) -> Result<ComicEntity?> = repository::getReadableJellyfinComic,
    private val loadJellyfinViews: suspend () -> Result<List<JellyfinView>> = repository::listJellyfinViews,
    private val loadJellyfinLandingItems: suspend (String) -> Result<JellyfinItemsResult> = {
        repository.listJellyfinItems(it, syncReadingProgress = false)
    },
    private val defaultDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default,
    private val importFile: suspend (Uri, (Float) -> Unit, () -> Boolean) -> Result<Long> = repository::importComic,
    private val importDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val importTitle: suspend (Uri) -> String? = repository::importTitle,
    private val listSmbDirectory: suspend (String) -> Result<List<SmbEntry>> = repository::listSmbDirectory,
) : ViewModel() {

    private var importJob: Job? = null
    private val fileImportIds = AtomicLong()
    private val _fileImportState = MutableStateFlow<FileImportState?>(null)
    val fileImportState: StateFlow<FileImportState?> = _fileImportState.asStateFlow()

    fun consumeFileImportResult(operationId: Long) {
        _fileImportState.update { state ->
            if (state?.operationId == operationId && state.finished) null else state
        }
    }

    /** Search query for filtering comics in the library. */
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val downloadedOnly = MutableStateFlow(false)
    val unreadOnly = MutableStateFlow(false)
    val progressConflicts = repository.progressConflicts
    private val _resolvingProgress = MutableStateFlow(false)
    val resolvingProgress = _resolvingProgress.asStateFlow()
    private val _progressChoiceError = MutableStateFlow<String?>(null)
    val progressChoiceError = _progressChoiceError.asStateFlow()

    private val _removingDownload = MutableStateFlow(false)
    val removingDownload = _removingDownload.asStateFlow()

    val confirmDownloadRemoval: Boolean get() = settings.confirmDownloadRemoval

    internal fun downloadRemoteSelection(selected: List<RemoteListSelection>, failureMessage: String) {
        if (_importing.value || _removingDownload.value) return
        val auth = jellyfinAuth()
        if (selected.any { it.identity.serverId != auth?.serverId || it.identity.userId != auth.userId }) {
            _message.value = failureMessage
            return
        }
        val plan = planRemoteCopies(selected, _downloadedCopies.value)
        importJellyfinItems(plan.downloads.map { it.entry.item })
    }

    internal fun removeRemoteSelection(selected: List<RemoteListSelection>, failureMessage: String) {
        if (_importing.value || _removingDownload.value) return
        val auth = jellyfinAuth()
        if (selected.any { it.identity.serverId != auth?.serverId || it.identity.userId != auth.userId }) {
            _message.value = failureMessage
            return
        }
        val removals = planRemoteCopies(selected, _downloadedCopies.value).removals
        if (removals.isEmpty()) return
        _removingDownload.value = true
        viewModelScope.launch {
            try {
                for (selection in removals) {
                    if (jellyfinAuth() != auth) { _message.value = failureMessage; break }
                    repository.removeJellyfinDownload(selection.identity).onFailure { error ->
                        if (error is CancellationException) throw error
                        _message.value = failureMessage
                    }
                }
            } finally { _removingDownload.value = false }
        }
    }

    fun removeJellyfinDownload(identity: JellyfinItemIdentity, failureMessage: String) {
        if (_removingDownload.value || _jellyfinDetail.value?.identity != identity) return
        _removingDownload.value = true
        viewModelScope.launch {
            try {
                repository.removeJellyfinDownload(identity).fold(onSuccess = {
                    _jellyfinDetail.update { state ->
                        if (state?.identity == identity) state.copy(localComic = null, readyComicId = null) else state
                    }
                    if (_jellyfinDetail.value?.identity == identity) refreshJellyfinLocalCopy()
                }, onFailure = { _message.value = failureMessage })
            } finally { _removingDownload.value = false }
        }
    }

    fun clearProgressChoiceError() { _progressChoiceError.value = null }

    fun deferProgressConflict(key: String) {
        repository.deferProgressConflict(key)
        clearProgressChoiceError()
    }

    fun reviewProgressConflicts() {
        repository.reviewProgressConflicts()
        clearProgressChoiceError()
    }

    fun resolveProgressConflict(
        conflict: net.digitalbc.leafreader.data.jellyfin.JellyfinProgressConflict,
        choice: net.digitalbc.leafreader.data.jellyfin.JellyfinProgressChoice,
        failureMessage: String,
    ) = runProgressOperation(failureMessage) { repository.resolveJellyfinProgress(conflict, choice) }

    fun checkProgress(identity: net.digitalbc.leafreader.data.jellyfin.JellyfinItemIdentity, failureMessage: String) =
        runProgressOperation(failureMessage) { repository.checkJellyfinProgress(identity) }

    private fun runProgressOperation(failureMessage: String, request: suspend () -> Result<Unit>) {
        if (_resolvingProgress.value) return
        _resolvingProgress.value = true
        _progressChoiceError.value = null
        viewModelScope.launch {
            try { request().onFailure { _progressChoiceError.value = failureMessage } }
            finally { _resolvingProgress.value = false }
        }
    }
    private val _coverSelections = MutableStateFlow<Map<String, String>>(emptyMap())
    val coverSelections = _coverSelections.asStateFlow()

    fun rememberCoverSelection(key: String, comicId: String) {
        _coverSelections.update { it + (key to comicId) }
    }
    val readableComics = repository.readableComics
    // Bulk Series actions include comics hidden by the current search query.
    internal val seriesReadComics = repository.comics

    private val _libraryFilter = MutableStateFlow(LibraryFilter.SERIES)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    fun refreshLibraryPreferences() {
        _libraryColumns.value = settings.libraryColumns
        _defaultRightToLeft.value = settings.defaultRightToLeft
    }

    private val _recentlyAdded = MutableStateFlow(false)
    val recentlyAdded = _recentlyAdded.asStateFlow()
    private var libraryFilterBeforeRecent: LibraryFilter? = null

    fun setLibraryFilter(filter: LibraryFilter) {
        libraryFilterBeforeRecent = null
        _recentlyAdded.value = false
        _libraryFilter.value = filter
    }

    fun toggleRecentlyAdded() {
        if (_recentlyAdded.value) {
            setLibraryFilter(libraryFilterBeforeRecent ?: LibraryFilter.ALL)
        } else {
            libraryFilterBeforeRecent = _libraryFilter.value
            _libraryFilter.value = LibraryFilter.ALL
            _recentlyAdded.value = true
        }
    }

    /** Opens the newest comics, where a finished delivery is on top. */
    fun showDelivered() {
        _delivery.value = null
        if (!_recentlyAdded.value) toggleRecentlyAdded()
    }

    fun dismissDelivery() {
        _delivery.update { if (it?.landed == true) null else it }
    }

    fun retryDelivery() {
        val retry = retryFailed ?: return
        retryFailed = null
        retry()
    }

    /** Ends a batch: the wren lands, unless the batch was cancelled or brought nothing to report. */
    private fun land(cancelled: Boolean, retry: (() -> Unit)?) {
        retryFailed = retry.takeUnless { cancelled }
        _delivery.update { it?.takeUnless { cancelled }?.copy(landed = true, title = null, fraction = 1f, detail = null) }
        if (cancelled) _message.value = "Import cancelled."
    }

    val comics: StateFlow<List<ComicEntity>> = combine(repository.comics, _searchQuery) { list, query ->
        list to query.trim()
    }.mapLatest { (list, query) ->
        withContext(defaultDispatcher) {
            if (query.isBlank()) list else list.filter { it.title.contains(query, ignoreCase = true) ||
                it.series?.contains(query, ignoreCase = true) == true }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val readingLists: StateFlow<List<ReadingListEntity>> =
        repository.readingLists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val libraryRows: StateFlow<LibraryRows> = combine(
        repository.comics, repository.readingLists, repository.allReadingListItems, _searchQuery, _libraryFilter,
    ) { rows, lists, items, query, filter ->
        LibraryProjectionInput(rows, lists, items, query, filter)
    }.combine(unreadOnly) { input, unread -> input.copy(unreadOnly = unread) }
        .combine(_recentlyAdded) { input, recent -> input.copy(recentlyAdded = recent) }
        .combine(readableComics) { input, readable -> input to readable }
        .mapLatest { (input, readable) ->
        withContext(defaultDispatcher) {
            val items = projectLibrary(input.copy(readableIds = readable.map { it.id }.toSet()))
            val selectableIds = items.flatMap { item ->
                when (item) {
                    is LibraryItem.SingleComic -> listOf(item.comic.id)
                    is LibraryItem.SeriesStack -> item.issues.map { it.id }
                    is LibraryItem.ReadingListItem -> emptyList()
                }
            }.toSet()
            LibraryRows(input.filter, input.query, input.unreadOnly, items, selectableIds, input.recentlyAdded)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryRows())

    val libraryItems: StateFlow<List<LibraryItem>> = libraryRows.map { it.items }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Global default reading direction applied to newly imported comics. */
    private val _defaultRightToLeft = MutableStateFlow(settings.defaultRightToLeft)
    val defaultRightToLeft: StateFlow<Boolean> = _defaultRightToLeft.asStateFlow()

    /** Number of columns displayed in the library grid. */
    private val _libraryColumns = MutableStateFlow(settings.libraryColumns)
    val libraryColumns: StateFlow<Int> = _libraryColumns.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _importProgress = MutableStateFlow<Float?>(0f)
    val importProgress: StateFlow<Float?> = _importProgress.asStateFlow()

    private val _delivery = MutableStateFlow<Delivery?>(null)
    /** What the wren is carrying. A finished Files or SMB batch stays, landed, until it is dismissed. */
    val delivery: StateFlow<Delivery?> = _delivery.asStateFlow()
    private var retryFailed: (() -> Unit)? = null

    private val _importDetail = MutableStateFlow<String?>(null)
    val importDetail: StateFlow<String?> = _importDetail.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _smbBrowser = MutableStateFlow(SmbBrowserState.empty())
    val smbBrowser: StateFlow<SmbBrowserState> = _smbBrowser.asStateFlow()
    private var smbListingJob: Job? = null
    private var smbConnectionKey: Triple<String, String, String>? = null

    fun toggleSmbSelection(path: String) { _smbBrowser.update { SmbBrowserLogic.toggle(it, path) } }
    fun selectAllSmb() { _smbBrowser.update(SmbBrowserLogic::selectAll) }
    fun clearSmbSelection() { _smbBrowser.update(SmbBrowserLogic::clearSelection) }
    fun cancelSmbBrowse() {
        smbListingJob?.cancel()
        _smbBrowser.update(SmbBrowserLogic::cancel)
    }

    private val _isEditMode = MutableStateFlow(false)
    val isEditMode: StateFlow<Boolean> = _isEditMode.asStateFlow()

    private val _selectedComicIds = MutableStateFlow(emptySet<Long>())
    val selectedComicIds: StateFlow<Set<Long>> = _selectedComicIds.asStateFlow()

    val hasSmbConfig: Boolean get() = settings.hasSmbConfig

    private val _jellyfinBrowser = MutableStateFlow(JellyfinBrowserState.empty())
    val jellyfinBrowser: StateFlow<JellyfinBrowserState> = _jellyfinBrowser.asStateFlow()
    private var jellyfinListingJob: Job? = null

    val hasJellyfinConfig: Boolean get() = settings.hasJellyfinConfig

    private val _jellyfinDetail = MutableStateFlow<JellyfinDetailState?>(null)
    val jellyfinDetail = _jellyfinDetail.asStateFlow()
    private var jellyfinDetailJob: Job? = null
    private var jellyfinLocalJob: Job? = null
    private var detailGeneration = 0L
    private var detailConnectionScope: Triple<String, String, String>? = null
    private var detailProgressUpdate: net.digitalbc.leafreader.data.jellyfin.JellyfinProgressUpdate? = null

    private val _downloadedCopies = MutableStateFlow<Map<String, ComicEntity>>(emptyMap())
    val downloadedCopies = _downloadedCopies.asStateFlow()
    private var downloadedObserver: Job? = null
    private var downloadedAccount: Triple<String, String, String>? = null

    init {
        viewModelScope.launch {
            repository.progressUpdates.collect { update ->
                if (!repository.isCurrentProgressUpdate(update)) return@collect
                val currentDetail = detailConnectionScope == jellyfinConnectionScope()
                if (currentDetail && _jellyfinDetail.value?.identity == update.identity) detailProgressUpdate = update
                _jellyfinDetail.update { state ->
                    if (!currentDetail || state?.identity != update.identity) state else {
                        state.copy(item = update.apply(state.item),
                            details = state.details?.let(update::apply))
                    }
                }
                if (jellyfinLandingScope == jellyfinConnectionScope())
                    _jellyfinBrowser.update { state -> state.copy(items = state.items.map(update::apply)) }
            }
        }
        viewModelScope.launch {
            repository.backfillMetadataIfNeeded()
        }
        refreshDownloadedJellyfinItems()
        viewModelScope.launch {
            repository.comics.collect { rows ->
                _jellyfinDetail.update { state ->
                    val updated = state?.localComic?.id?.let { id -> rows.firstOrNull { it.id == id } }
                    if (updated != null) state.copy(localComic = updated) else state
                }
            }
        }
    }

    fun refreshDownloadedJellyfinItems() {
        val auth = jellyfinAuth()
        val account = auth?.let { Triple(settings.jellyfinServerUrl, it.serverId, it.userId) }
        if (account == downloadedAccount && downloadedObserver != null) return
        downloadedObserver?.cancel()
        _coverSelections.update { selections -> selections.filterKeys { it.startsWith("local:") } }
        downloadedAccount = account
        _jellyfinBrowser.update { JellyfinBrowserLogic.updateDownloadedIds(it, emptySet()) }
        _downloadedCopies.value = emptyMap()
        downloadedObserver = viewModelScope.launch {
            repository.observeDownloadedJellyfinCopies().collect { copies ->
                if (downloadedAccount == account) {
                    _downloadedCopies.value = copies
                    _jellyfinBrowser.update { JellyfinBrowserLogic.updateDownloadedIds(it, copies.keys) }
                }
            }
        }
    }

    suspend fun readableContinueComic(id: Long): ComicEntity? = repository.getReadableComic(id)

    fun openJellyfinDetail(item: JellyfinItem) = openJellyfinDetail(item, null)

    fun openJellyfinDetail(item: JellyfinItem, catalogueEntry: JellyfinCatalogueEntry?) {
        if (item.isFolder) return
        jellyfinDetailJob?.cancel()
        jellyfinLocalJob?.cancel()
        val generation = ++detailGeneration
        detailConnectionScope = jellyfinConnectionScope()
        val progressUpdate = detailProgressUpdate
        val auth = jellyfinAuth()
        val identity = auth?.let { JellyfinItemIdentity(it.serverId, it.userId, item.id) }
        _jellyfinDetail.value = JellyfinDetailState(
            item, identity, loading = identity != null, catalogueEntry = catalogueEntry,
            failure = if (identity == null) JellyfinFailureKind.AUTHENTICATION else null,
        )
        if (identity == null) return
        refreshJellyfinLocalCopy()
        jellyfinDetailJob = viewModelScope.launch {
            try {
                val result = loadJellyfinDetails(identity)
                if (generation != detailGeneration) return@launch
                if (jellyfinAuth() != auth) {
                    _jellyfinDetail.update { it?.copy(loading = false, details = null, failure = JellyfinFailureKind.AUTHENTICATION) }
                    return@launch
                }
                val current = _jellyfinDetail.value ?: return@launch
                _jellyfinDetail.value = result.fold(
                    onSuccess = { details ->
                        if (details.identity != identity) {
                            current.copy(loading = false, failure = JellyfinFailureKind.PARSE_ERROR)
                        } else {
                            val observed = detailProgressUpdate?.takeIf {
                                it !== progressUpdate && it.identity == identity && repository.isCurrentProgressUpdate(it)
                            }
                            val fresh = observed?.apply(details) ?: details
                            current.copy(loading = false, details = fresh, failure = null)
                        }
                    },
                    onFailure = { error ->
                        current.copy(loading = false,
                            failure = (error as? JellyfinException)?.kind ?: JellyfinFailureKind.UNKNOWN)
                    },
                )
            } catch (cancelled: CancellationException) {
                if (isActive && generation == detailGeneration) {
                    _jellyfinDetail.update { it?.copy(loading = false, details = null, failure = JellyfinFailureKind.AUTHENTICATION) }
                }
                throw cancelled
            }
        }
    }

    fun closeJellyfinDetail() {
        ++detailGeneration
        detailConnectionScope = null
        jellyfinDetailJob?.cancel()
        jellyfinLocalJob?.cancel()
        _jellyfinDetail.value = null
    }

    fun retryJellyfinDetail() {
        val state = _jellyfinDetail.value ?: return
        val auth = jellyfinAuth()
        if (state.identity != null &&
            (auth?.serverId != state.identity.serverId || auth.userId != state.identity.userId)
        ) {
            _jellyfinDetail.value = state.copy(loading = false, details = null,
                failure = JellyfinFailureKind.AUTHENTICATION)
            return
        }
        openJellyfinDetail(state.item, state.catalogueEntry)
    }

    fun refreshJellyfinLocalCopy(openWhenReady: Boolean = false) {
        val state = _jellyfinDetail.value ?: return
        val identity = state.identity ?: return
        if (state.checkingLocal) return
        val generation = detailGeneration
        jellyfinLocalJob?.cancel()
        _jellyfinDetail.value = state.copy(checkingLocal = true, readyComicId = null)
        jellyfinLocalJob = viewModelScope.launch {
            val result = loadLocalJellyfinComic(identity)
            if (!isActive || generation != detailGeneration) return@launch
            val auth = jellyfinAuth()
            val differentAccount = auth != null &&
                (auth.serverId != identity.serverId || auth.userId != identity.userId)
            val comic = result.getOrNull().takeUnless { differentAccount }
            _jellyfinDetail.update { current ->
                current?.copy(
                    localComic = comic, checkingLocal = false,
                    localCopyFailure = result.isFailure || differentAccount || (openWhenReady && comic == null),
                    readyComicId = comic?.id?.takeIf { openWhenReady },
                )
            }
        }
    }

    /** Consume before navigating so recreation cannot replay a completed Read action. */
    fun consumeJellyfinRead(): Long? {
        val state = _jellyfinDetail.value ?: return null
        val id = state.readyComicId ?: return null
        _jellyfinDetail.value = state.copy(readyComicId = null)
        return id
    }

    val jellyfinCoverScope: String get() = repository.jellyfinCoverScope
    fun peekJellyfinCover(item: JellyfinItem, maxWidth: Int): Bitmap? =
        repository.peekJellyfinCoverBitmap(item.id, item.imageTag, maxWidth)

    suspend fun loadJellyfinCover(item: JellyfinItem): Bitmap? = loadJellyfinCover(item, 400)

    suspend fun loadJellyfinCover(item: JellyfinItem, maxWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        // The synchronized encrypted credential store can wait on disk/Keystore and other cover readers.
        val auth = net.digitalbc.leafreader.data.library.CoverPerformanceTrace.auth { jellyfinAuth() }
            ?: return@withContext null
        val bitmap = repository.loadJellyfinCoverBitmap(item.id, item.imageTag, maxWidth)
        bitmap.takeIf { net.digitalbc.leafreader.data.library.CoverPerformanceTrace.auth { jellyfinAuth() } == auth }
    }

    fun downloadJellyfinDetail(openWhenReady: Boolean = false) {
        val state = _jellyfinDetail.value ?: return
        val requestGeneration = detailGeneration
        val details = state.details ?: return
        val auth = jellyfinAuth()
        if (auth?.serverId != details.identity.serverId || auth.userId != details.identity.userId) {
            _jellyfinDetail.value = state.copy(failure = JellyfinFailureKind.AUTHENTICATION)
            return
        }
        if (!_importing.value) {
            importJellyfinItems(listOf(details.item), onFailure = { error ->
                viewModelScope.launch {
                    if (detailGeneration == requestGeneration && _jellyfinDetail.value?.identity == state.identity) {
                        _jellyfinDetail.update { it?.copy(failure = (error as? JellyfinException)?.kind ?: JellyfinFailureKind.UNKNOWN) }
                    }
                }
            }) {
                viewModelScope.launch {
                    if (detailGeneration == requestGeneration && importJob?.isCancelled != true &&
                        _jellyfinDetail.value?.identity == state.identity && !_importing.value) {
                        refreshJellyfinLocalCopy(openWhenReady)
                    }
                }
                // The link observer may have been started before the user connected.
                viewModelScope.launch {
                    repository.observeDownloadedJellyfinItemIds().firstOrNull()?.let { ids ->
                        _jellyfinBrowser.update { JellyfinBrowserLogic.updateDownloadedIds(it, ids) }
                    }
                }
            }
        }
    }

    fun toggleJellyfinSelection(itemId: String) {
        _jellyfinBrowser.update { JellyfinBrowserLogic.toggleSelection(it, itemId) }
    }

    fun selectAllJellyfin() {
        _jellyfinBrowser.update(JellyfinBrowserLogic::selectAllImportable)
    }

    fun clearJellyfinSelection() {
        _jellyfinBrowser.update(JellyfinBrowserLogic::clearSelection)
    }

    fun cancelJellyfinBrowse() {
        jellyfinListingJob?.cancel()
        _jellyfinBrowser.update { it.copy(loading = false) }
    }

    fun jellyfinBrowsePositionKey(parentId: String?): String = listOf(
        settings.jellyfinServerUrl, settings.jellyfinServerId, settings.jellyfinUserId, parentId.orEmpty(),
    ).joinToString(":") { "${it.length}:$it" }

    private fun jellyfinConnectionScope() =
        Triple(settings.jellyfinServerUrl, settings.jellyfinServerId, settings.jellyfinUserId)

    private var jellyfinLandingScope: Triple<String, String, String>? = null
    private var jellyfinLandingReady = false

    /** Called on source entry, not on every recomposition/return from the reader. */
    fun ensureJellyfinLanding(force: Boolean = false) {
        if (!hasJellyfinConfig) {
            cancelJellyfinBrowse()
            closeJellyfinDetail()
            jellyfinLandingScope = null
            jellyfinLandingReady = false
            _jellyfinBrowser.value = JellyfinBrowserState.empty().copy(generation = _jellyfinBrowser.value.generation)
            return
        }
        val scope = jellyfinConnectionScope()
        if (!force && scope == jellyfinLandingScope &&
            (jellyfinLandingReady || _jellyfinBrowser.value.loading || _jellyfinBrowser.value.failure != null)
        ) return
        jellyfinListingJob?.cancel()
        closeJellyfinDetail()
        jellyfinLandingScope = scope
        jellyfinLandingReady = false
        val request = JellyfinBrowserLogic.begin(
            JellyfinBrowserState.empty().copy(generation = _jellyfinBrowser.value.generation),
        )
        _jellyfinBrowser.value = request
        jellyfinListingJob = viewModelScope.launch {
            fun current() = isActive && scope == jellyfinConnectionScope() &&
                _jellyfinBrowser.value.generation == request.generation
            fun fail(error: Throwable) {
                if (current()) {
                    val kind = (error as? JellyfinException)?.kind ?: JellyfinFailureKind.UNKNOWN
                    _jellyfinBrowser.update { JellyfinBrowserLogic.fail(it, request.generation, kind) }
                }
            }
            val viewsResult = loadJellyfinViews()
            if (!current()) return@launch
            val views = viewsResult.getOrElse { fail(it); return@launch }
            val automatic = JellyfinLibraryEntry.automaticLibrary(views)
            if (automatic == null) {
                val books = JellyfinLibraryEntry.comicLibraries(views)
                _jellyfinBrowser.update {
                    JellyfinBrowserLogic.completeViews(it, request.generation, books.ifEmpty { views })
                }
                jellyfinLandingReady = true
                return@launch
            }
            val items = loadJellyfinLandingItems(automatic.id)
            if (!current()) return@launch
            items.onSuccess { result ->
                _jellyfinBrowser.update {
                    JellyfinBrowserLogic.completeItems(
                        it, request.generation, automatic.id, automatic.name, result.items,
                        listOf(JellyfinBreadcrumb(automatic.id, automatic.name)),
                    )
                }
                jellyfinLandingReady = true
            }.onFailure { fail(it) }
        }
    }

    fun loadJellyfinRoot() {
        jellyfinListingJob?.cancel()
        val request = JellyfinBrowserLogic.begin(_jellyfinBrowser.value)
        _jellyfinBrowser.value = request
        jellyfinListingJob = viewModelScope.launch {
            val result = loadJellyfinViews()
            result.onSuccess { views ->
                _jellyfinBrowser.update { JellyfinBrowserLogic.completeViews(it, request.generation, views) }
            }.onFailure { error ->
                if (_jellyfinBrowser.value.generation == request.generation) {
                    val kind = (error as? JellyfinException)?.kind ?: JellyfinFailureKind.UNKNOWN
                    _jellyfinBrowser.update { JellyfinBrowserLogic.fail(it, request.generation, kind) }
                    _message.value = error.message ?: "Failed to load Jellyfin libraries"
                }
            }
        }
    }

    fun loadJellyfinFolder(parentId: String, title: String) {
        jellyfinListingJob?.cancel()
        val request = JellyfinBrowserLogic.begin(_jellyfinBrowser.value)
        _jellyfinBrowser.value = request

        val currentBreadcrumbs = _jellyfinBrowser.value.breadcrumbs
        val existingIndex = currentBreadcrumbs.indexOfFirst { it.id == parentId }
        val updatedBreadcrumbs = if (existingIndex >= 0) {
            currentBreadcrumbs.take(existingIndex + 1)
        } else {
            currentBreadcrumbs + JellyfinBreadcrumb(parentId, title)
        }

        jellyfinListingJob = viewModelScope.launch {
            val result = repository.listJellyfinItems(parentId)
            result.onSuccess { res ->
                _jellyfinBrowser.update {
                    JellyfinBrowserLogic.completeItems(
                        state = it,
                        generation = request.generation,
                        parentId = parentId,
                        title = title,
                        items = res.items,
                        breadcrumbs = updatedBreadcrumbs,
                    )
                }
            }.onFailure { error ->
                if (_jellyfinBrowser.value.generation == request.generation) {
                    val kind = (error as? JellyfinException)?.kind ?: JellyfinFailureKind.UNKNOWN
                    _jellyfinBrowser.update { JellyfinBrowserLogic.fail(it, request.generation, kind) }
                    _message.value = error.message ?: "Failed to load folder"
                }
            }
        }
    }

    fun navigateJellyfinUp() {
        val breadcrumbs = _jellyfinBrowser.value.breadcrumbs
        if (breadcrumbs.size <= 1) {
            loadJellyfinRoot()
        } else {
            val parent = breadcrumbs[breadcrumbs.size - 2]
            val parentId = parent.id
            if (parentId != null) {
                loadJellyfinFolder(parentId, parent.name)
            } else {
                loadJellyfinRoot()
            }
        }
    }

    fun importJellyfinItems(items: List<JellyfinItem>, onFailure: (Throwable) -> Unit = {}, onFinished: () -> Unit = {}) {
        if (items.isEmpty()) return
        val selectedItems = items.toList()
        val session = repository.captureJellyfinImportSession()
        _fileImportState.value = null
        val previousImport = importJob
        previousImport?.cancel()
        importJob = viewModelScope.launch(Dispatchers.IO) {
            previousImport?.join()
            _importing.value = true
            _importProgress.value = 0f
            _importDetail.value = "Connecting to Jellyfin…"
            _delivery.value = Delivery(selectedItems.size, detail = "Connecting to Jellyfin…")
            var importedCount = 0
            val total = selectedItems.size
            try {
                for ((index, item) in selectedItems.withIndex()) {
                    if (!isActive) break
                    _importProgress.value = (index.toFloat() / total).coerceIn(0f, 1f)
                    _importDetail.value = "Downloading ${item.name} (${index + 1}/$total)"
                    _delivery.update { it?.copy(number = index + 1, title = item.name, fraction = 0f, detail = null) }

                    val result = repository.importJellyfinComic(
                        item = item,
                        onProgress = { progress ->
                            val fileProgress = progress.fraction
                            val overall = ((index + fileProgress) / total).coerceIn(0f, 1f)
                            _importProgress.value = overall
                            _delivery.update { it?.copy(fraction = fileProgress) }
                        },
                        isCancelled = { !isActive },
                        session = session,
                    )
                    if (result.isSuccess) {
                        importedCount++
                        _delivery.update { it?.copy(delivered = importedCount) }
                    } else {
                        val err = result.exceptionOrNull()
                        if (err !is CancellationException) {
                            _message.value = err?.message ?: "Failed to import ${item.name}"
                            if (err != null && repository.isCurrentJellyfinImportSession(session)) onFailure(err)
                        }
                    }
                }
            } finally {
                _importing.value = false
                _importProgress.value = null
                _importDetail.value = null
                // Jellyfin screens report their own result, and a single download opens straight away.
                _delivery.value = null
                val currentSession = repository.isCurrentJellyfinImportSession(session)
                if (importedCount > 0 && currentSession) {
                    _message.value = "Imported $importedCount ${if (importedCount == 1) "comic" else "comics"} from Jellyfin"
                }
                if (currentSession) onFinished()
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        // Keep the job reference until its cleanup completes so the next batch can join it.
        _message.value = "Cancelling import…"
    }

    fun importComic(uri: Uri) = importComics(listOf(uri))

    fun importComics(uris: List<Uri>): Long? {
        if (uris.isEmpty()) return null
        val selectedUris = uris.toList()
        val operationId = fileImportIds.incrementAndGet()
        _fileImportState.value = FileImportState(operationId, selectedUris.size)
        val importedComicIds = mutableListOf<Long>()
        val failedUris = mutableListOf<Uri>()
        var wasCancelled = false
        val previousImport = importJob
        previousImport?.cancel()
        val job = viewModelScope.launch(importDispatcher) {
            previousImport?.join()
            _importing.value = true
            _importProgress.value = 0f
            val total = selectedUris.size
            _delivery.value = Delivery(total)

            try {
                for ((index, uri) in selectedUris.withIndex()) {
                    if (!isActive) {
                        wasCancelled = true
                        break
                    }
                    val title = importTitle(uri)
                    _delivery.update { it?.copy(number = index + 1, title = title, fraction = null) }
                    val result = importFile(
                        uri,
                        { fileProgress ->
                            _importProgress.value = (index + fileProgress) / total
                            _delivery.update { it?.copy(fraction = fileProgress) }
                        },
                        { !isActive },
                    )
                    if (result.isSuccess) {
                        importedComicIds += result.getOrThrow()
                        _delivery.update { it?.copy(delivered = importedComicIds.size) }
                    } else {
                        if (!isActive || result.exceptionOrNull() is CancellationException) {
                            wasCancelled = true
                            break
                        }
                        failedUris += uri
                        _delivery.update { it?.copy(failed = it.failed + (title ?: "comic ${index + 1}")) }
                    }
                }
            } catch (e: CancellationException) {
                wasCancelled = true
            } finally {
                _importing.value = false
                _importProgress.value = 0f
                land(wasCancelled, failedUris.toList().ifEmpty { null }?.let { { importComics(it) } })
            }
        }
        importJob = job
        // Completion also covers cancellation before dispatch or while waiting for an old batch.
        job.invokeOnCompletion { error ->
            _fileImportState.update { state ->
                if (state?.operationId == operationId) state.copy(
                    finished = true,
                    importedComicIds = importedComicIds.toList(),
                    failedCount = failedUris.size,
                    cancelled = wasCancelled || error is CancellationException,
                ) else state
            }
        }
        return operationId
    }

    fun importFolder(treeUri: Uri) {
        val uris = repository.getUrisFromFolder(treeUri)
        if (uris.isNotEmpty()) {
            importComics(uris)
        } else {
            _message.value = "No comic files found in that folder."
        }
    }

    fun loadSmbDirectory(path: String = "") {
        val connectionKey = Triple(settings.smbHost, settings.smbShare, settings.smbUsername)
        if (smbConnectionKey != connectionKey) {
            smbListingJob?.cancel()
            _smbBrowser.update(SmbBrowserLogic::reset)
            smbConnectionKey = connectionKey
        }
        val request = try { SmbBrowserLogic.begin(_smbBrowser.value, path) }
            catch (error: IllegalArgumentException) {
                _message.value = SmbErrors.message(error)
                return
            }
        smbListingJob?.cancel()
        _smbBrowser.value = request
        smbListingJob = viewModelScope.launch {
            try {
                val result = listSmbDirectory(request.pendingPath!!)
                result.onSuccess { entries ->
                    _smbBrowser.update { SmbBrowserLogic.complete(it, request.generation, entries) }
                }.onFailure { error ->
                    if (_smbBrowser.value.generation == request.generation) {
                        _smbBrowser.update { SmbBrowserLogic.fail(it, request.generation, SmbErrors.kind(error)) }
                        _message.value = SmbErrors.message(error)
                    }
                }
            } catch (error: CancellationException) {
                _smbBrowser.update {
                    if (it.generation == request.generation) SmbBrowserLogic.cancel(it) else it
                }
                throw error
            }
        }
    }

    fun importSmbComic(entry: SmbEntry, onFinished: () -> Unit = {}) =
        importSmbComics(listOf(entry), onFinished)

    fun importSmbComics(entries: List<SmbEntry>, onFinished: () -> Unit = {}) {
        if (entries.isEmpty()) return
        val config = try { SmbClient.configuration(settings) } catch (error: IllegalArgumentException) {
            _message.value = SmbErrors.message(error)
            return
        }
        val password = settings.smbPassword
        val selectedEntries = entries.toList()
        _fileImportState.value = null
        val previousImport = importJob
        previousImport?.cancel()
        importJob = viewModelScope.launch(Dispatchers.IO) {
            previousImport?.join()
            _importing.value = true
            _importProgress.value = 0f
            _importProgress.value = null
            _delivery.value = Delivery(selectedEntries.size, detail = "Connecting to drive…")
            val failedEntries = mutableListOf<SmbEntry>()
            var wasCancelled = false
            val total = selectedEntries.size

            try {
                for ((index, entry) in selectedEntries.withIndex()) {
                    if (!isActive) {
                        wasCancelled = true
                        break
                    }
                    val title = entry.name.substringBeforeLast('.', entry.name)
                    _delivery.update { it?.copy(number = index + 1, title = title, fraction = null) }

                    val result = repository.importSmbComic(
                        entry = entry,
                        config = config,
                        password = password,
                        onProgress = { transfer ->
                            val overall = SmbImportProgress.fraction(index, total, transfer, SmbImportPhase.DOWNLOADING)
                            _importProgress.value = overall
                            val speedText = formatSpeed(transfer.bytesPerSec)
                            val bytesText = if (transfer.totalBytes > 0L) {
                                "${formatFileSize(transfer.bytesTransferred)} / ${formatFileSize(transfer.totalBytes)}"
                            } else if (transfer.bytesTransferred > 0L) {
                                "${formatFileSize(transfer.bytesTransferred)} downloaded"
                            } else ""
                            val detail = when {
                                bytesText.isNotEmpty() && speedText.isNotEmpty() -> "$bytesText · $speedText"
                                bytesText.isNotEmpty() -> bytesText
                                speedText.isNotEmpty() -> speedText
                                else -> null
                            }
                            val fraction = if (transfer.totalBytes > 0L)
                                (transfer.bytesTransferred.toFloat() / transfer.totalBytes).coerceIn(0f, 1f) else null
                            _delivery.update { it?.copy(fraction = fraction, detail = detail) }
                        },
                        isCancelled = { !isActive },
                    )
                    if (result.isSuccess) {
                        _delivery.update { it?.copy(delivered = it.delivered + 1) }
                    } else {
                        if (!isActive) {
                            wasCancelled = true
                            break
                        }
                        failedEntries += entry
                        _delivery.update { it?.copy(failed = it.failed + title) }
                    }
                }
            } catch (e: CancellationException) {
                wasCancelled = true
            } finally {
                _importing.value = false
                _importProgress.value = 0f
                land(wasCancelled, failedEntries.toList().ifEmpty { null }?.let { { importSmbComics(it) } })
                if (!wasCancelled) {
                    onFinished()
                }
            }
        }
    }

    fun showMessage(text: String) {
        _message.value = text
    }

    fun deleteComic(id: Long) {
        viewModelScope.launch { repository.deleteComic(id) }
    }

    fun setEditMode(enabled: Boolean) {
        _isEditMode.value = enabled
        if (!enabled) {
            _selectedComicIds.value = emptySet()
        }
    }

    fun toggleComicSelection(id: Long) {
        val current = _selectedComicIds.value
        _selectedComicIds.value = if (id in current) current - id else current + id
    }

    fun selectAllComics(ids: List<Long>) {
        _selectedComicIds.value = ids.toSet()
    }

    fun setSelectedComicIds(ids: Set<Long>) {
        _selectedComicIds.value = ids
    }

    fun clearComicSelection() {
        _selectedComicIds.value = emptySet()
    }

    fun deleteSelectedComics() {
        val ids = _selectedComicIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id ->
                repository.deleteComic(id)
            }
            _selectedComicIds.value = emptySet()
            _isEditMode.value = false
            _message.value = "Deleted ${ids.size} comics."
        }
    }

    fun updateComicsSeries(ids: List<Long>, series: String?, volume: String?) {
        val s = series?.trim()?.ifBlank { null }
        val v = volume?.trim()?.ifBlank { null }
        viewModelScope.launch {
            for (id in ids) {
                val comic = repository.getComic(id) ?: continue
                repository.updateComicMetadata(id, s, v, comic.issueNumber)
            }
            _selectedComicIds.value = emptySet()
            _isEditMode.value = false
            _message.value = if (s != null) "Grouped ${ids.size} comics under \"$s\"" else "Cleared series for ${ids.size} comics"
        }
    }

    fun createReadingList(name: String, onCreated: (Long) -> Unit = {}) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createReadingList(name.trim())
            if (id > 0) {
                _message.value = "Created reading list \"${name.trim()}\""
                onCreated(id)
            }
        }
    }

    fun addComicsToReadingList(listId: Long, comicIds: List<Long>) {
        viewModelScope.launch {
            for (id in comicIds) {
                repository.addComicToReadingList(listId, id)
            }
            _selectedComicIds.value = emptySet()
            _isEditMode.value = false
            _message.value = "Added ${comicIds.size} ${if (comicIds.size == 1) "comic" else "comics"} to reading list"
        }
    }

    data class ListMember(
        val reference: net.digitalbc.leafreader.data.db.ReadingListItemEntity,
        val comic: ComicEntity?,
        val remote: net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry?,
    )

    fun observeListMembers(listId: Long): Flow<List<ListMember>> =
        combine(repository.observeListReferences(listId), repository.comics) { rows, comics ->
            val local = comics.associateBy { it.id }
            val auth = jellyfinAuth()
            rows.map { row ->
                val accessible = auth?.serverId == row.serverId && auth?.userId == row.userId
                val snapshot = if (accessible) row.snapshot?.let {
                    runCatching { net.digitalbc.leafreader.data.jellyfin.JellyfinSnapshots.decode(it) }.getOrNull()
                } else null
                ListMember(row, local[row.comicId], snapshot)
            }
        }

    internal val jellyfinShelfChanges get() = settings.jellyfinShelfChanges

    internal fun canManageDetailShelf(state: JellyfinDetailState): Boolean =
        settings.hasJellyfinConfig && detailConnectionScope == jellyfinConnectionScope() &&
            state.identity != null && state.identity == captureRemoteIdentity(state.item) && state.item.isImportable

    internal fun isDetailOnShelf(state: JellyfinDetailState): Boolean =
        canManageDetailShelf(state) && settings.jellyfinShelf().any { it.item.id == state.item.id }

    /** Keeps the catalogue's verified folder and series identity when a comic is added from its details. */
    internal fun detailEntry(state: JellyfinDetailState): JellyfinCatalogueEntry {
        val details = state.details
        return state.catalogueEntry ?: settings.jellyfinShelf().firstOrNull { it.item.id == state.item.id }
            ?: JellyfinCatalogueEntry(details?.item ?: state.item, "Book", (details?.item ?: state.item).played,
                volumeNumber = details?.parentIndexNumber, issueNumber = details?.indexNumber?.toDouble(),
                people = details?.people.orEmpty())
    }

    /** Adds or removes the open comic. A removal returns its undo, which puts back exactly what was saved. */
    internal fun toggleDetailShelf(state: JellyfinDetailState): (() -> Unit)? {
        if (_jellyfinDetail.value?.identity != state.identity || !canManageDetailShelf(state)) return null
        val scope = settings.jellyfinShelfKey
        val saved = settings.jellyfinShelf().firstOrNull { it.item.id == state.item.id }
        settings.toggleJellyfinShelf(detailEntry(state))
        return saved?.let { { settings.restoreToJellyfinShelf(scope, listOf(it)) } }
    }

    fun captureRemoteIdentity(item: JellyfinItem): JellyfinItemIdentity? =
        jellyfinAuth()?.let { JellyfinItemIdentity(it.serverId, it.userId, item.id) }

    fun addRemoteToList(listId: Long,
        entry: net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry,
        identity: JellyfinItemIdentity, libraryId: String?) {
        viewModelScope.launch {
            val auth = jellyfinAuth()
            if (auth?.serverId != identity.serverId || auth.userId != identity.userId) {
                _message.value = "Account changed. Open this comic again."
                return@launch
            }
            runCatching { repository.addRemoteToReadingList(listId, entry, identity, libraryId) }
                .onSuccess { _message.value = "Added to Leaf list" }
                .onFailure { if (it is CancellationException) throw it; _message.value = "Could not add to list" }
        }
    }

    fun editListMember(listId: Long, key: String, direction: Int? = null) {
        viewModelScope.launch { repository.editListReference(listId, key, direction) }
    }

    fun observeReadingList(listId: Long): Flow<ReadingListEntity?> =
        repository.observeReadingList(listId)

    fun observeComicsForList(listId: Long): Flow<List<ComicEntity>> =
        repository.observeComicsForList(listId)

    fun renameReadingList(id: Long, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renameReadingList(id, name.trim())
            _message.value = "Renamed list to \"${name.trim()}\""
        }
    }

    fun deleteReadingList(id: Long) {
        viewModelScope.launch {
            repository.deleteReadingList(id)
            _message.value = "Deleted reading list"
        }
    }

    fun removeComicFromReadingList(listId: Long, comicId: Long) {
        viewModelScope.launch {
            repository.removeComicFromReadingList(listId, comicId)
        }
    }

    fun reorderReadingList(listId: Long, comicIdsInOrder: List<Long>) {
        viewModelScope.launch {
            repository.reorderReadingList(listId, comicIdsInOrder)
        }
    }

    fun moveReadingListItem(listId: Long, comicId: Long, direction: Int) {
        viewModelScope.launch {
            repository.moveReadingListItem(listId, comicId, direction)
        }
    }

    /**
     * The last "Read all" that can still be undone. [label] names the series or list so the offer is clear on
     * whichever screen shows it; the newest bulk mark replaces an older one, and an Undo only restores a comic
     * that no later write has touched (see [LibraryRepository.undoMarkRead]).
     */
    internal data class ReadUndo(val owner: String, val label: String, val read: Boolean,
        val marks: List<LibraryRepository.BulkMark>, val at: Long = System.currentTimeMillis())

    private val _readUndo = MutableStateFlow<ReadUndo?>(null)
    internal val readUndo: StateFlow<ReadUndo?> = _readUndo

    /** Runs the Undo once: only the caller that takes it off the shelf restores anything. */
    internal fun undoReadAll(undo: ReadUndo) {
        if (!_readUndo.compareAndSet(undo, null)) return
        viewModelScope.launch { undo.marks.forEach { repository.undoMarkRead(it) } }
    }

    private suspend fun markAllRead(owner: String, label: String, comics: List<ComicEntity>, read: Boolean) {
        val marks = comics.mapNotNull { repository.markRead(it.id, read) }
        _readUndo.value = ReadUndo(owner, label, read, marks)
    }

    internal fun consumeReadUndo(undo: ReadUndo) {
        _readUndo.compareAndSet(undo, null)
    }

    fun saveListOrder(listId: Long, keysInOrder: List<String>, removed: Set<String>) {
        viewModelScope.launch { repository.saveListOrder(listId, keysInOrder, removed) }
    }

    fun markReadingListRead(listId: Long, read: Boolean, only: Set<Long>? = null) {
        viewModelScope.launch {
            val comics = repository.observeComicsForList(listId).firstOrNull() ?: return@launch
            markAllRead(listReadOwner(listId), repository.observeReadingList(listId).firstOrNull()?.name.orEmpty(), comics.filter { only == null || it.id in only }, read)
        }
    }

    fun markComicRead(comicId: Long, read: Boolean) {
        viewModelScope.launch {
            val comic = repository.getComic(comicId) ?: return@launch
            val newPage = if (read) (comic.pageCount - 1).coerceAtLeast(0) else 0
            repository.saveProgress(comic.id, newPage, 0, explicitPlayed = read)
            _message.value = if (read) "Marked \"${comic.title}\" as read" else "Marked \"${comic.title}\" as unread"
        }
    }

    fun markSeriesRead(seriesName: String, volume: String?, read: Boolean, only: Set<Long>? = null) {
        viewModelScope.launch {
            val matching = seriesMembers(repository.comics.firstOrNull() ?: emptyList(), seriesName, volume)
            markAllRead(seriesReadOwner(seriesName, volume), seriesName, matching.filter { only == null || it.id in only }, read)
        }
    }

    /** Flips the global default reading direction for comics imported from now on. */
    fun toggleDefaultDirection() {
        settings.defaultRightToLeft = !settings.defaultRightToLeft
        _defaultRightToLeft.value = settings.defaultRightToLeft
    }

    /** Sets the number of columns in the library grid and persists it. */
    fun setLibraryColumns(columns: Int) {
        settings.libraryColumns = columns
        _libraryColumns.value = columns
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSearch() {
        _searchQuery.value = ""
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun formatSpeed(bytesPerSec: Long): String = when {
        bytesPerSec <= 0L -> ""
        bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024f * 1024f))
        bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / 1024f)
        else -> "$bytesPerSec B/s"
    }

    private fun formatFileSize(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f))
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f))
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    companion object {
        fun factory(app: ComicReaderApp): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LibraryViewModel(app.libraryRepository, app.settings) as T
            }
    }
}

/** Names the screen a "Read all" came from, so its Undo is offered there and nowhere else. */
internal fun seriesReadOwner(seriesName: String, volume: String?) = "series:$seriesName|${volume.orEmpty()}"
internal fun listReadOwner(listId: Long) = "list:$listId"
