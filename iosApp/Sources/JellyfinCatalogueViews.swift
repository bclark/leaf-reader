import SwiftUI

struct JellyfinCatalogueStatus: View {
    @ObservedObject var catalogue: JellyfinCatalogueModel
    @ObservedObject var browser: JellyfinBrowserModel
    let connect: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let message = catalogue.message {
                Text(message).font(.footnote)
            }
            if catalogue.fromCache { Text("Saved catalogue").font(.footnote) }
            if catalogue.loading { ProgressView("Loading Jellyfin…") }
            if catalogue.message != nil || catalogue.fromCache || browser.needsSignIn || catalogue.requiresSignIn {
                HStack {
                    if browser.needsSignIn || catalogue.requiresSignIn {
                        Button("Sign in") { browser.needsSignIn = true; connect() }
                    } else {
                        Button("Retry") { Task { await catalogue.start(browser: browser, force: true) } }
                            .disabled(catalogue.loading)
                    }
                }
                .frame(minHeight: 44)
            }
        }
        .padding(.horizontal, CollectionLayout.margin)
    }
}

struct JellyfinMainGrid: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ObservedObject var catalogue: JellyfinCatalogueModel
    @ObservedObject var browser: JellyfinBrowserModel
    let filter: LibraryFilter
    let query: String
    let columns: Int
    let downloadedOnly: Bool
    var unreadOnly = false
    var scrollScope = "all"
    let select: (JellyfinBook) -> Void
    let selectGroup: (JellyfinCatalogueModel.Group) -> Void
    @EnvironmentObject private var library: LibraryStore

    var visible: [JellyfinBook] {
        guard downloadedOnly || catalogue.isCurrent(for: browser.connection) else { return [] }
        let entries = downloadedOnly ? catalogue.knownBooks :
            (query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? catalogue.books : catalogue.searchBooks)
        return entries.filter {
            LibraryBrowseState.includes(completed: browser.downloaded[$0.id].map { ReadingProgress.isCompleted($0) } ?? $0.userData?.Played,
                unreadOnly: unreadOnly || filter == .unread) &&
            (!downloadedOnly || (browser.downloaded[$0.id] != nil &&
                (query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) ||
                 ($0.seriesName?.localizedCaseInsensitiveContains(query) ?? false))))
        }
    }

    var body: some View {
        let entries = visible
        VStack(alignment: .leading, spacing: 16) {
            if catalogue.libraryID == nil && !catalogue.loading {
                Text("Choose a Jellyfin library in Menu.").foregroundStyle(.secondary)
            } else if entries.isEmpty && !catalogue.loading {
                Text("No matching comics in the loaded catalogue.").foregroundStyle(.secondary)
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: columns >= 4 ? 12 : 16, alignment: .top), count: dynamicTypeSize.isAccessibilitySize ? 1 : columns),
                      spacing: columns >= 4 ? 14 : 18) {
                if filter == .series {
                    ForEach(catalogue.groups(entries)) { group in
                        JellyfinSeriesCard(group: group, browser: browser, columns: columns) { selectGroup(group) }
                            .fixedSize(horizontal: false, vertical: true)
                            .libraryScrollAnchor(scrollScope + ":remote-series-" + group.id)
                    }
                } else {
                    ForEach(entries) { book in
                        JellyfinShelfIssueCard(entry: catalogue.shelfEntry(book), browser: browser, columns: columns) { select(book) }
                        .fixedSize(horizontal: false, vertical: true)
                        .libraryScrollAnchor(scrollScope + ":remote-" + book.id)
                        .contextMenu {
                            if let connection = browser.connection {
                                JellyfinAddToListMenu(book: book, connection: connection, library: library)
                            }
                        }
                    }
                }
            }
            if catalogue.hasMore {
                Text("Showing loaded comics. More are available.").font(.footnote)
                if !catalogue.loading, catalogue.message != nil {
                    Button("Retry") { Task { await catalogue.refresh(browser: browser) } }
                        .frame(minHeight: 44)
                }
            }
            if let message = catalogue.searchMessage, !query.isEmpty {
                Text(message).font(.footnote)
                Button("Retry") { Task { await catalogue.search(query, browser: browser) } }
            }
            if catalogue.searching { ProgressView("Loading Jellyfin…") }
            if catalogue.searchHasMore, catalogue.searchMessage == nil {
                ProgressView().task(id: catalogue.searchBooks.count) {
                    await catalogue.search(query, browser: browser, more: true)
                }
            }
        }
        .padding(CollectionLayout.margin)
        .task(id: [query, catalogue.libraryID ?? "", browser.connection?.id ?? ""]) {
            if !downloadedOnly { await catalogue.search(query, browser: browser) }
        }
    }
}

struct JellyfinComicCard: View {
    @EnvironmentObject private var settings: LeafSettings
    let book: JellyfinBook
    @ObservedObject var browser: JellyfinBrowserModel
    var columns = 2
    var readingRevision = 0
    /// Saved series cards show the issue number and page like local series cards do.
    var showsIssue = false
    @State private var loadedIdentity = ""
    @State private var coverPixels = 0
    @State private var cover: UIImage?
    private var readingState: LibraryReadingState {
        if let copy = browser.downloaded[book.id] { return .local(ReadingProgress.get(copy)) }
        return .remote(book.userData)
    }
    private var isStarted: Bool { readingState != .unread && readingState != .unknown }
    private var issueCaption: String {
        if let copy = browser.downloaded[book.id], let progress = ReadingProgress.get(copy), progress.total > 0 {
            let page = min(progress.total, max(1, progress.page + 1))
            let share = progress.isCompleted ? 1 : Double(page) / Double(progress.total)
            return String(localized: "\(share.formatted(.percent.precision(.fractionLength(0)))) · page \(page) of \(progress.total)")
        }
        switch readingState {
        case .progress(let fraction): return fraction.formatted(.percent.precision(.fractionLength(0)))
        case .unread: return String(localized: "Unread")
        default: return readingState.label
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack(alignment: .bottom) {
                if let cover {
                    LibraryCoverArtwork(image: cover)
                } else {
                    GeneratedCover(title: book.name, columns: columns)
                }
                if showsIssue {
                    JellyfinIssueOverlay(number: book.indexNumber, state: readingState, columns: columns)
                } else {
                    LibraryReadingIndicator(state: readingState)
                }
                if browser.downloaded[book.id] != nil {
                    Image(systemName: "arrow.down.circle.fill")
                        .foregroundStyle(Leaf.paperWhite).padding(6)
                        .background(Leaf.ink.opacity(0.85), in: Circle()).padding(6)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                }
            }
            .aspectRatio(0.7, contentMode: .fit)
            .clipShape(RoundedCornerShape(cornerRadius: 4))
            .shadow(color: .black.opacity(0.24), radius: columns >= 4 ? 3 : 5, y: 3)
            .accessibilityHidden(true)
            if settings.libraryShowTitles || showsIssue {
            Text(book.name)
                .leafControlFont(columns >= 4 ? 10 : 12, weight: 800)
                .foregroundStyle(Leaf.text).lineLimit(2)
            }
            if showsIssue {
                Text(verbatim: issueCaption)
                    .leafControlFont(columns >= 4 ? 8.5 : 9.5, weight: 500)
                    .foregroundStyle(isStarted ? Leaf.goldText : Leaf.secondaryText).lineLimit(1)
            } else if settings.libraryShowDetails {
            HStack(spacing: 4) {
                Text("Jellyfin")
                if browser.downloaded[book.id] != nil { Image(systemName: "arrow.down.circle.fill") }

            }
            .font(.caption2).foregroundStyle(Leaf.secondaryText)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: book.name + ", Jellyfin"))
        .accessibilityValue(Text("\(browser.downloaded[book.id] != nil ? String(localized: "Available offline") : String(localized: "Needs connection")), \(readingState.label)"))
        .libraryCoverResolution($coverPixels)
        .task(id: (browser.connection?.id ?? "") + book.id + (book.imageTags?["Primary"] ?? "") + ":" + String(coverPixels)) {
            guard coverPixels > 0 else { return }
            let identity = (browser.connection?.id ?? "") + book.id + (book.imageTags?["Primary"] ?? "")
            if loadedIdentity != identity { cover = nil; loadedIdentity = identity }
            if let local = browser.downloaded[book.id] {
                let image = await CoverLoader.load(for: local, maxPixel: coverPixels).cover
                if !Task.isCancelled { cover = image }
            } else if let client = browser.client, let data = try? await client.cover(book, maxWidth: coverPixels) {
                let image = await Task.detached(priority: .utility) { JellyfinBookRow.thumbnail(data, maxPixel: coverPixels) }.value
                if !Task.isCancelled { cover = image }
            }
        }
    }
}

struct JellyfinSeriesCard: View {
    let group: JellyfinCatalogueModel.Group
    @ObservedObject var browser: JellyfinBrowserModel
    let columns: Int
    var savedIssueCount: Int? = nil
    let open: () -> Void
    var body: some View {
        ComicStackCard(seriesName: group.name, volume: nil, issues: [],
            totalIssues: group.books.count,
            unreadIssues: group.books.filter { $0.userData?.Played == false }.count,
            progressFraction: 0, columns: columns,
            remoteBooks: group.books, remoteClient: browser.client,
            remoteProfileID: browser.connection?.id ?? "", remoteCopies: browser.downloaded,
            savedIssueCount: savedIssueCount, onOpenSeries: open)
    }
}

struct JellyfinGroupView: View {
    let group: JellyfinCatalogueModel.Group
    @ObservedObject var browser: JellyfinBrowserModel
    @ObservedObject var catalogue: JellyfinCatalogueModel
    @State var downloadedOnly: Bool
    @State private var readableCopies: Set<URL> = []
    @ObservedObject private var covers = CoverLoader.shared
    @Binding var unreadOnly: Bool
    var searchQuery = ""
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.dismiss) private var dismiss

    private var currentBooks: [JellyfinBook] {
        if group.isCollection { return group.books }
        return catalogue.groups(downloadedOnly ? catalogue.knownBooks : catalogue.books).first { $0.id == group.id }?.books ?? []
    }

    var body: some View {
        ScrollView {
            Toggle("Downloaded only", isOn: $downloadedOnly).padding()
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 140))], spacing: 18) {
                ForEach(currentBooks.filter {
                    (!downloadedOnly || browser.downloaded[$0.id].map { readableCopies.contains($0) } == true) &&
                    LibraryBrowseState.includes(completed: browser.downloaded[$0.id].map { ReadingProgress.isCompleted($0) } ?? $0.userData?.Played, unreadOnly: unreadOnly) &&
                    LibraryBrowseState.matches(searchQuery, values: [$0.name, $0.seriesName ?? "", group.name])
                }) { book in
                    NavigationLink {
                        JellyfinDetailView(item: book, model: browser,
                            creatorLibraryID: catalogue.libraryID, creatorCachedBooks: catalogue.books,
                            shelfEntry: catalogue.shelfEntry(book)).environmentObject(library)
                    } label: {
                        JellyfinComicCard(book: book, browser: browser)
                    }.buttonStyle(.plain)
                    .contextMenu {
                        if let connection = browser.connection {
                            JellyfinAddToListMenu(book: book, connection: connection, library: library)
                        }
                    }
                }
            }.padding()
        }
        .task(id: downloadedOnly ? covers.revisions(for: Array(browser.downloaded.values).sorted { $0.path < $1.path }) : []) {
            guard downloadedOnly else { return }
            if let readable = try? await LibraryBrowseState.readableCopies(Array(browser.downloaded.values)) {
                readableCopies = readable
            }
        }
        .navigationTitle(group.name)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
            ToolbarItem(placement: .primaryAction) { UnreadFilterButton(isOn: $unreadOnly) }
        }
    }
}

/// Issue number and progress bar over a saved series cover, matching `SeriesIssueCard`.
private struct JellyfinIssueOverlay: View {
    let number: Double?
    let state: LibraryReadingState
    let columns: Int

    private var badge: String? {
        guard let number, number.isFinite else { return nil }
        return String(localized: "ISSUE #\(Float(number).cleanNumber)")
    }
    private var fraction: Double {
        switch state {
        case .completed: return 1
        case .progress(let value): return value
        default: return 0
        }
    }

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            Color.clear
            if let badge {
                Text(verbatim: badge)
                    .font(.leafText(columns >= 4 ? 8 : 9.5, weight: 700))
                    .foregroundStyle(Leaf.cream)
                    .padding(.horizontal, 6).padding(.vertical, 2)
                    .background(Leaf.ink.opacity(0.88))
                    .clipShape(RoundedCornerShape(cornerRadius: 3))
                    .overlay(RoundedCornerShape(cornerRadius: 3).stroke(Leaf.ochre, lineWidth: 1))
                    .padding(.leading, 6).padding(.bottom, columns >= 4 ? 10 : 12)
            }
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Leaf.ink
                    Leaf.ochre.frame(width: geo.size.width * CGFloat(fraction))
                }
            }
            .frame(height: columns >= 4 ? 5 : 7)
        }
    }
}

/// Native shelf actions never delete an archive or change reading progress.
struct JellyfinShelfToggle: View {
    @EnvironmentObject private var settings: LeafSettings
    let entry: JellyfinShelfEntry
    @ObservedObject var browser: JellyfinBrowserModel
    let connection: JellyfinConnection?
    /// In menus, removing is red and sits last.
    var inMenu = false
    /// Replaces the plain toggle, for a screen that offers Undo.
    var onRemove: (() -> Void)? = nil
    private var inShelf: Bool { settings.jellyfinShelf(connection).contains { $0.id == entry.id } }
    var body: some View {
        Button(role: inMenu && inShelf ? .destructive : nil) {
            guard let connection, browser.connection == connection else { return }
            if inShelf, let onRemove { onRemove() } else { settings.toggleJellyfinShelf(entry, connection: connection) }
        } label: {
            if inShelf { Label("Remove from Bracken", systemImage: "minus.circle") }
            else { Label("Add to Bracken", systemImage: "plus.circle") }
        }
        .disabled(connection == nil || browser.connection != connection || !entry.book.supported)
        .accessibilityIdentifier("shelf.toggle." + entry.id)
    }
}

struct JellyfinShelfIssueCard: View {
    let entry: JellyfinShelfEntry
    @ObservedObject var browser: JellyfinBrowserModel
    var columns = 2
    let open: () -> Void
    var body: some View {
        Button(action: open) {
            JellyfinComicCard(book: entry.book, browser: browser, columns: columns)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("shelf.issue." + entry.id)
        .overlay(alignment: .topTrailing) {
            Menu {
                JellyfinShelfToggle(entry: entry, browser: browser, connection: browser.connection)
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(Leaf.text).frame(width: 28, height: 28)
                    .background(Leaf.raisedSurface, in: Circle())
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .accessibilityLabel(Text("Shelf actions for \(entry.book.name)"))
            .padding(4)
        }
    }
}

/// The saved shelf stays available from sanitized snapshots even without a catalogue connection.
struct JellyfinSavedShelfSection: View {
    @EnvironmentObject private var settings: LeafSettings
    @ObservedObject var browser: JellyfinBrowserModel
    let query: String
    let unreadOnly: Bool
    let columns: Int
    var searching = false
    let browse: () -> Void
    let select: (JellyfinBook) -> Void
    @State private var openedGroupID: String?

    var body: some View {
        let groups = settings.jellyfinShelfGroups(browser.connection)
        VStack(alignment: .leading, spacing: 16) {
            if !searching && query.isEmpty {
                ViewThatFits(in: .horizontal) {
                    HStack {
                        Text("Added from Jellyfin").font(.headline)
                        Spacer(minLength: 16)
                        browseButton
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Added from Jellyfin").font(.headline)
                        browseButton
                    }
                }
            } else {
                Text("Added from Jellyfin").font(.headline)
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 16, alignment: .top), count: columns), spacing: 18) {
                ForEach(groups) { group in
                    let books = group.books.filter { book in
                        LibraryBrowseState.matches(query, values: [book.name, book.seriesName ?? "", group.name]) &&
                        LibraryBrowseState.includes(completed: browser.downloaded[book.id].map { ReadingProgress.isCompleted($0) }
                            ?? book.userData?.Played, unreadOnly: unreadOnly)
                    }
                    if !books.isEmpty {
                        if !searching && query.isEmpty && group.books.count > 1 {
                            JellyfinSeriesCard(group: .init(id: group.id, name: group.name, books: books),
                                browser: browser, columns: columns, savedIssueCount: group.books.count,
                                open: { openedGroupID = group.id })
                                .accessibilityIdentifier("shelf.series." + group.name)
                        } else {
                            ForEach(books) { book in
                                if let entry = settings.jellyfinShelf(browser.connection).first(where: { $0.id == book.id }) {
                                    JellyfinShelfIssueCard(entry: entry, browser: browser, columns: columns) { select(book) }
                                }
                            }
                        }
                    }
                }
            }
            if groups.isEmpty {
                Text("Browse Jellyfin and add the comics you want to see here.")
                    .font(.subheadline).foregroundStyle(Leaf.secondaryText)
            }
        }
        .padding(CollectionLayout.margin)
        .navigationDestination(isPresented: Binding(get: { openedGroupID != nil },
            set: { if !$0 { openedGroupID = nil } })) {
            if let id = openedGroupID {
                JellyfinSavedSeriesView(groupID: id, connection: browser.connection,
                    browser: browser, unreadOnly: unreadOnly)
            }
        }
    }
    private var browseButton: some View {
        Button("Browse Jellyfin", action: browse)
            .buttonStyle(.plain).foregroundStyle(Leaf.goldText)
            .padding(.horizontal, 14).padding(.vertical, 10).frame(minHeight: 44)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Leaf.secondaryText.opacity(0.5), lineWidth: 1))
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .accessibilityIdentifier("shelf.browse")
    }
}

private struct JellyfinSavedSeriesView: View {
    @EnvironmentObject private var settings: LeafSettings
    @EnvironmentObject private var library: LibraryStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    let groupID: String
    let connection: JellyfinConnection?
    @ObservedObject var browser: JellyfinBrowserModel
    @State var unreadOnly: Bool
    @State private var offlineOnly = false
    @State private var group: JellyfinCatalogueModel.Group?
    /// Survives removing every comic, so Add can still find the series.
    @State private var lastGroup: JellyfinCatalogueModel.Group?
    @State private var entriesByID: [String: JellyfinShelfEntry] = [:]
    @State private var loaded = false
    @State private var readingRevision = 0
    @State private var detail: JellyfinBook?
    @State private var openComic: OpenComic?
    @State private var readTask: Task<Void, Never>?
    /// The comic play is downloading. Cleared on leaving, so nothing opens over another screen.
    @State private var playID: String?
    /// A download started here, so its error belongs here too.
    @State private var showsMessage = false
    @State private var showAdd = false
    @State private var showRemove = false
    @State private var downloadToRemove: JellyfinBook?
    @State private var undo: MarkAllUndo?
    @Namespace private var readerNamespace

    private var books: [JellyfinBook] { group?.books ?? [] }
    private var isCurrent: Bool { browser.connection == connection }
    private var seriesTitle: String { lastGroup?.name ?? String(localized: "Series") }
    private func isOffline(_ book: JellyfinBook) -> Bool { browser.downloaded[book.id] != nil }
    private func state(_ book: JellyfinBook) -> LibraryReadingState {
        if let url = browser.downloaded[book.id] { return .local(ReadingProgress.get(url)) }
        return .remote(book.userData)
    }
    private var visibleBooks: [JellyfinBook] {
        books.filter { (book: JellyfinBook) -> Bool in
            if offlineOnly && !isOffline(book) { return false }
            guard unreadOnly else { return true }
            let value = state(book)
            return value != .completed && value != .unknown
        }
    }
    private var target: JellyfinBook? { books.first { state($0) != .completed && $0.supported } ?? books.first { $0.supported } }
    private var downloading: JellyfinBook? { books.first { $0.id == browser.activeItemID } }
    // Counts are computed outside `body` so the view builder stays cheap to type-check (LEAF-45).
    private var completedCount: Int { books.filter { (book: JellyfinBook) -> Bool in state(book) == LibraryReadingState.completed }.count }
    private var offlineCount: Int { books.filter { (book: JellyfinBook) -> Bool in isOffline(book) }.count }

    private var summaryText: String {
        if let downloading { return String(localized: "Downloading \(downloading.name)…") }
        guard !books.isEmpty else { return String(localized: "\(0) comics") }
        let read = String(localized: "\(completedCount) of \(books.count) read")
        let offline = String(localized: "\(offlineCount) offline")
        return read + " · " + offline
    }
    private var filterText: String {
        let count = visibleBooks.count
        if unreadOnly && offlineOnly { return String(localized: "Showing \(count) unread and offline") }
        return unreadOnly ? String(localized: "Showing \(count) unread") : String(localized: "Showing \(count) offline")
    }
    private var playName: String {
        if downloading != nil { return String(localized: "Cancel download") }
        guard let target else { return String(localized: "Read") }
        let title = target.name
        guard isOffline(target) else { return String(localized: "Download and read \(title)") }
        switch state(target) {
        case .completed: return String(localized: "Read \(title) again")
        case .started, .progress: return String(localized: "Continue \(title)")
        case .unread, .unknown: return String(localized: "Start \(title)")
        }
    }
    private var canPlay: Bool {
        if downloading != nil { return true }
        guard let target else { return false }
        return isOffline(target) || !browser.busy
    }

    private func reloadShelf() {
        let entries = settings.jellyfinShelf(connection)
        entriesByID = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        group = settings.jellyfinShelfGroups(connection, entries: entries).first { $0.id == groupID }
        if let group { lastGroup = group }
        loaded = true
    }

    private func playOrCancel() {
        if downloading != nil { playID = nil; browser.cancel() }
        else if let target { play(target) }
    }

    /// Opens the next unread comic, downloading it first when it isn't on this device.
    private func play(_ book: JellyfinBook) {
        guard isCurrent else { return }
        if isOffline(book) {
            readTask?.cancel()
            readTask = Task {
                await browser.restoreDownloads(library: library)
                guard !Task.isCancelled, isCurrent else { return }
                if let url = browser.downloaded[book.id] { openComic = OpenComic(url: url) }
                else { detail = book }
            }
        } else if browser.needsSignIn || browser.client == nil {
            detail = book // Its page explains the expired sign-in.
        } else {
            playID = book.id
            showsMessage = true
            browser.importBook(book, library: library) { url in
                guard playID == book.id else { return }
                playID = nil
                openComic = OpenComic(url: url)
            }
        }
    }

    private func remove(_ ids: Set<String>) {
        guard let connection, isCurrent else { return }
        let removed = settings.jellyfinShelf(connection).filter { ids.contains($0.id) }
        guard !removed.isEmpty else { return }
        settings.removeJellyfinShelf(ids, connection: connection)
        let message = removed.count == 1 ? String(localized: "Removed 1 comic") : String(localized: "Removed \(removed.count) comics")
        let store = settings
        undo = MarkAllUndo(message: message) {
            let saved = Set(store.jellyfinShelf(connection).map(\.id))
            for entry in removed where !saved.contains(entry.id) {
                store.toggleJellyfinShelf(entry, connection: connection)
            }
        }
    }

    var body: some View {
        screen
            .toolbar(.hidden, for: .navigationBar)
            .keepsSwipeBack()
            .task(id: (connection?.id ?? "") + ":" + String(settings.jellyfinShelfRevision)) { reloadShelf() }
            .comicReaderPresentation(item: $openComic, namespace: readerNamespace) { library.refresh(); readingRevision &+= 1 }
            .navigationDestination(isPresented: Binding(get: { detail != nil }, set: { if !$0 { detail = nil } })) {
                if let book = detail {
                    JellyfinDetailView(item: book, model: browser, shelfEntry: entriesByID[book.id], brandHeader: true)
                }
            }
            .sheet(isPresented: $showAdd) {
                BrowseJellyfinView(browser: browser, series: lastGroup)
                    .environmentObject(library)
                    .leafAppearance(settings.theme)
            }
            .sheet(isPresented: $showRemove) {
                JellyfinRemoveComicsSheet(books: books, browser: browser,
                    onCancel: { showRemove = false },
                    onRemove: { showRemove = false; remove($0) })
                    .leafAppearance(settings.theme)
            }
            .alert("Remove download?", isPresented: Binding(
                get: { downloadToRemove != nil }, set: { if !$0 { downloadToRemove = nil } }
            ), presenting: downloadToRemove) { book in
                Button("Cancel", role: .cancel) {}
                Button("Remove", role: .destructive) { deleteDownload(book) }
            } message: { _ in
                Text("This removes the imported copy. The original file is untouched.")
            }
            .onAppear { showsMessage = false; readingRevision &+= 1 }
            .onDisappear {
                readTask?.cancel()
                playID = nil
                // The details page of the comic being downloaded shows it and can cancel it.
                if let downloading, detail?.id != downloading.id { browser.cancel() }
            }
    }

    private func deleteDownload(_ book: JellyfinBook) {
        guard let url = browser.downloaded[book.id] else { return }
        Task {
            await library.deletePreservingJellyfinProgress([url])
            await browser.restoreDownloads(library: library)
        }
    }

    private var screen: some View {
        VStack(spacing: 0) {
            CollectionHeader(title: seriesTitle, subtitle: loaded ? summaryText : nil, onBack: { dismiss() })
            if !isCurrent {
                Text("This comic belongs to another Jellyfin session. Return to your library.")
                    .foregroundStyle(Leaf.text)
                    .padding(CollectionLayout.margin)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            } else if !loaded {
                ProgressView().padding(24)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            } else {
                GeometryReader { geo in content(for: geo.size.width) }
            }
        }
        .background(settings.ground.ignoresSafeArea())
        .floatingBar(isPresented: loaded && isCurrent) { dock }
        .markAllUndoToast($undo) {}
    }

    private var dock: some View {
        HStack(spacing: 0) {
            if !books.isEmpty {
                FloatingBarButton(title: "Unread", name: "Unread only", systemImage: "book.closed",
                    selected: unreadOnly) { unreadOnly.toggle() }
                    .accessibilityIdentifier("collection.unread")
                FloatingBarButton(title: "Offline", name: "Offline only", systemImage: "square.and.arrow.down",
                    selected: offlineOnly) { offlineOnly.toggle() }
                    .accessibilityIdentifier("collection.offline")
                FloatingBarPlayButton(name: playName, isEnabled: canPlay, isBusy: downloading != nil,
                    action: playOrCancel)
            }
            FloatingBarButton(title: "Add", name: "Add comics", systemImage: "plus") { showAdd = true }
                .accessibilityIdentifier("collection.add")
            if !books.isEmpty {
                FloatingBarButton(title: "Remove", name: "Remove comics", systemImage: "minus.circle") { showRemove = true }
                    .accessibilityIdentifier("collection.remove")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("collection.actions")
    }

    private func content(for width: CGFloat) -> some View {
        let columns = typeSize.isAccessibilitySize ? 1 : CollectionLayout.columns(settings.libraryColumns, width: width)
        let grid = Array(repeating: GridItem(.flexible(), spacing: CollectionLayout.gutter, alignment: .top), count: columns)
        return ScrollView {
            VStack(alignment: .leading, spacing: CollectionLayout.sectionSpacing) {
                notices
                LazyVGrid(columns: grid, spacing: CollectionLayout.sectionSpacing) {
                    ForEach(visibleBooks) { book in issue(book, columns: columns) }
                }
            }
            .padding(.horizontal, CollectionLayout.margin)
            .padding(.top, 16)
            .padding(.bottom, FloatingBarLayout.clearance)
        }
    }

    @ViewBuilder private var notices: some View {
        if showsMessage, !browser.busy, let message = browser.message {
            Text(message).leafControlFont(14, weight: 500).foregroundStyle(Leaf.text)
                .accessibilityIdentifier("series.message")
        }
        if books.isEmpty {
            VStack(spacing: 8) {
                Text("No saved comics in this series").leafControlFont(16, weight: 800).foregroundStyle(Leaf.text)
                Text("Tap Add to choose some from Jellyfin.").leafControlFont(14, weight: 500).foregroundStyle(Leaf.secondaryText)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 40)
        } else if unreadOnly || offlineOnly {
            CollectionFilterRow(text: filterText) { unreadOnly = false; offlineOnly = false }
        }
    }

    @ViewBuilder private func issue(_ book: JellyfinBook, columns: Int) -> some View {
        if let entry = entriesByID[book.id] {
            Button { detail = book } label: {
                JellyfinComicCard(book: book, browser: browser, columns: columns,
                    readingRevision: readingRevision, showsIssue: true)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("series.issue." + book.id)
            .contextMenu { issueMenu(entry) }
        }
    }

    @ViewBuilder private func issueMenu(_ entry: JellyfinShelfEntry) -> some View {
        let book = entry.book
        Button { detail = book } label: { Label("Comic details", systemImage: "book") }
        if let connection {
            JellyfinAddToListMenu(book: book, connection: connection, library: library)
        }
        if isOffline(book) {
            Button { downloadToRemove = book } label: { Label("Remove download", systemImage: "trash") }
                .disabled(browser.busy)
        } else if book.supported {
            Button {
                showsMessage = true
                browser.importBook(book, library: library)
            } label: { Label("Download", systemImage: "arrow.down.circle") }
                .disabled(browser.busy || browser.needsSignIn)
        }
        JellyfinShelfToggle(entry: entry, browser: browser, connection: connection, inMenu: true,
            onRemove: { remove([entry.id]) })
    }
}

/// Pick saved comics to take out of the series. Jellyfin, downloads and progress stay as they are.
private struct JellyfinRemoveComicsSheet: View {
    @EnvironmentObject private var settings: LeafSettings
    let books: [JellyfinBook]
    @ObservedObject var browser: JellyfinBrowserModel
    let onCancel: () -> Void
    let onRemove: (Set<String>) -> Void
    @State private var selected: Set<String> = []

    private var allSelected: Bool { selected.count == books.count }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(books) { book in row(book) }
                } header: {
                    Button { selected = allSelected ? [] : Set(books.map(\.id)) } label: {
                        Text(allSelected ? "Clear all" : "Select all")
                            .leafControlFont(14, weight: 700)
                            .foregroundStyle(Leaf.goldText)
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .textCase(nil)
                } footer: {
                    Text("Jellyfin, downloads, and reading progress won’t change.")
                }
                .listRowBackground(settings.groundSoft)
            }
            .scrollContentBackground(.hidden)
            .background(settings.ground)
            .navigationTitle("Remove comics")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", action: onCancel).foregroundColor(Leaf.goldText)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Remove (\(selected.count))", role: .destructive) { onRemove(selected) }
                        .disabled(selected.isEmpty)
                }
            }
        }
    }

    private func row(_ book: JellyfinBook) -> some View {
        let isSelected = selected.contains(book.id)
        return Button {
            if isSelected { selected.remove(book.id) } else { selected.insert(book.id) }
        } label: {
            HStack(spacing: 12) {
                JellyfinRemoveThumb(book: book, browser: browser)
                VStack(alignment: .leading, spacing: 2) {
                    Text(book.name).leafControlFont(14, weight: 700).foregroundStyle(Leaf.text).fixedSize(horizontal: false, vertical: true)
                    if browser.downloaded[book.id] != nil {
                        Text("Offline").leafControlFont(12, weight: 500).foregroundStyle(Leaf.secondaryText)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 18))
                    .foregroundStyle(isSelected ? Leaf.goldText : Leaf.secondaryText)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(isSelected ? Text("Selected") : Text("Not selected"))
        .accessibilityIdentifier("series.remove." + book.id)
    }
}

private struct JellyfinRemoveThumb: View {
    let book: JellyfinBook
    @ObservedObject var browser: JellyfinBrowserModel
    @State private var cover: UIImage?

    var body: some View {
        Group {
            if let url = browser.downloaded[book.id] {
                SmallCoverThumb(url: url)
            } else {
                Group {
                    if let cover { LibraryCoverArtwork(image: cover) }
                    else { GeneratedCover(title: book.name, columns: 4) }
                }
                .frame(width: 36, height: 50)
                .clipShape(RoundedCornerShape(cornerRadius: 3))
            }
        }
        .accessibilityHidden(true)
        .task(id: book.id) {
            guard browser.downloaded[book.id] == nil, let client = browser.client,
                  let data = try? await client.cover(book) else { return }
            let image = await Task.detached(priority: .utility) { JellyfinBookRow.thumbnail(data) }.value
            if !Task.isCancelled { cover = image }
        }
    }
}

struct BrowseJellyfinView: View {
    @EnvironmentObject private var settings: LeafSettings
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var browser: JellyfinBrowserModel
    @StateObject private var catalogue = JellyfinCatalogueModel()
    @State var query = ""
    /// Add on a saved series puts that series first, already open.
    var series: JellyfinCatalogueModel.Group? = nil
    @State private var unreadOnly = false
    @State private var showSettings = false
    /// Groups the user opened or closed, against their starting state.
    @State private var toggledGroups: Set<String> = []
    var body: some View {
        NavigationStack {
            List {
                if catalogue.libraries.count > 1 || catalogue.libraryID == nil {
                    Section("Jellyfin libraries") {
                        ForEach(catalogue.libraries) { library in
                            Button(library.name) { Task { await catalogue.selectLibrary(library.id, browser: browser) } }
                                .disabled(library.id == catalogue.libraryID)
                        }
                    }
                }
                Toggle("Unread only", isOn: $unreadOnly)
                JellyfinCatalogueStatus(catalogue: catalogue, browser: browser, connect: { showSettings = true })
                if !catalogue.indexComplete { Text("Showing loaded comics. Counts may change as more load.").font(.footnote) }
                if catalogue.isCurrent(for: browser.connection) {
                    let entries = (query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? catalogue.books : catalogue.searchBooks)
                        .filter { LibraryBrowseState.includes(completed: $0.userData?.Played, unreadOnly: unreadOnly) }
                    ForEach(seriesFirst(catalogue.groups(entries))) { group in
                        Section {
                            if query.isEmpty {
                                DisclosureGroup(isExpanded: expansion(of: group)) {
                                    browseRows(group.books)
                                } label: { groupLabel(group) }
                            } else {
                                groupLabel(group)
                                browseRows(group.books)
                            }
                        }
                    }
                    if entries.isEmpty && !catalogue.loading && !catalogue.searching { Text("No matching comics.") }
                }
                if catalogue.searching { ProgressView("Loading Jellyfin…") }
                if catalogue.searchHasMore {
                    Button("Load more") { Task { await catalogue.search(query, browser: browser, more: true) } }
                        .disabled(catalogue.searching)
                }
            }
            .searchable(text: $query, prompt: Text("Search Jellyfin"))
            .navigationTitle("Browse Jellyfin")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button("Settings") { showSettings = true } }
            }
            .task(id: browser.connection?.id) { await catalogue.start(browser: browser) }
            .task(id: [query, catalogue.libraryID ?? "", browser.connection?.id ?? ""]) {
                await catalogue.search(query, browser: browser)
            }
            .sheet(isPresented: $showSettings) { JellyfinBrowserView(model: browser, catalogue: catalogue) }
        }
        .tint(Leaf.goldText)
    }
    private func isRequested(_ group: JellyfinCatalogueModel.Group) -> Bool {
        guard let series else { return false }
        return group.id == series.id || group.name == series.name
    }
    private func seriesFirst(_ groups: [JellyfinCatalogueModel.Group]) -> [JellyfinCatalogueModel.Group] {
        guard series != nil else { return groups }
        return groups.filter { isRequested($0) } + groups.filter { !isRequested($0) }
    }
    private func expansion(of group: JellyfinCatalogueModel.Group) -> Binding<Bool> {
        let startsOpen = isRequested(group)
        return Binding(get: { toggledGroups.contains(group.id) != startsOpen }, set: { open in
            if open == startsOpen { toggledGroups.remove(group.id) } else { toggledGroups.insert(group.id) }
        })
    }
    private func groupLabel(_ group: JellyfinCatalogueModel.Group) -> some View {
        let saved = Set(settings.jellyfinShelf(browser.connection).map(\.id))
        let added = group.books.filter { saved.contains($0.id) }.count
        return VStack(alignment: .leading, spacing: 4) {
            Text(group.name).font(.headline)
            Text("\(added) of \(group.books.count) loaded issues in Bracken").font(.caption).foregroundStyle(Leaf.secondaryText)
        }
    }
    private func browseRows(_ books: [JellyfinBook]) -> some View {
        ForEach(books) { book in
            HStack {
                NavigationLink {
                    JellyfinDetailView(item: book, model: browser, creatorLibraryID: catalogue.libraryID,
                        creatorCachedBooks: catalogue.books, shelfEntry: catalogue.shelfEntry(book))
                } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(book.name)
                        Text(LibraryReadingState.remote(book.userData).label)
                            .font(.caption).foregroundStyle(Leaf.secondaryText)
                        if settings.jellyfinShelf(browser.connection).contains(where: { $0.id == book.id }) {
                            Text("In Bracken").font(.caption).foregroundStyle(Leaf.secondaryText)
                        }
                    }
                }
                .accessibilityIdentifier("shelf.browse.issue." + book.id)
                JellyfinShelfToggle(entry: catalogue.shelfEntry(book), browser: browser, connection: browser.connection)
                    .buttonStyle(.borderless)
            }
        }
    }
}
