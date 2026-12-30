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
        .padding(.horizontal, 18)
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
        .padding(18)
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
    @State private var loadedIdentity = ""
    @State private var coverPixels = 0
    @State private var cover: UIImage?
    private var readingState: LibraryReadingState {
        if let copy = browser.downloaded[book.id] { return .local(ReadingProgress.get(copy)) }
        return .remote(book.userData)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack(alignment: .bottom) {
                if let cover {
                    LibraryCoverArtwork(image: cover)
                } else {
                    GeneratedCover(title: book.name, columns: columns)
                }
                LibraryReadingIndicator(state: readingState)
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
            if settings.libraryShowTitles {
            Text(book.name)
                .leafControlFont(columns >= 4 ? 10 : 12, weight: 800)
                .foregroundStyle(Leaf.text).lineLimit(2)
            }
            if settings.libraryShowDetails {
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
            UnreadFilterChip(isOn: $unreadOnly).padding(.horizontal)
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

/// Native shelf actions never delete an archive or change reading progress.
struct JellyfinShelfToggle: View {
    @EnvironmentObject private var settings: LeafSettings
    let entry: JellyfinShelfEntry
    @ObservedObject var browser: JellyfinBrowserModel
    let connection: JellyfinConnection?
    private var inShelf: Bool { settings.jellyfinShelf(connection).contains { $0.id == entry.id } }
    var body: some View {
        Button {
            guard let connection, browser.connection == connection else { return }
            settings.toggleJellyfinShelf(entry, connection: connection)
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
        .padding(18)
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
    @State private var confirmRemoval = false
    @State private var group: JellyfinCatalogueModel.Group?
    @State private var entriesByID: [String: JellyfinShelfEntry] = [:]
    @State private var loaded = false
    @State private var seriesTitle = String(localized: "Series")
    @State private var width: CGFloat = 0
    @State private var readingRevision = 0
    @State private var detail: JellyfinBook?
    @State private var openComic: OpenComic?
    @State private var readTask: Task<Void, Never>?
    @Namespace private var readerNamespace

    private var books: [JellyfinBook] { group?.books ?? [] }
    private func state(_ book: JellyfinBook) -> LibraryReadingState {
        if let url = browser.downloaded[book.id] { return .local(ReadingProgress.get(url)) }
        return .remote(book.userData)
    }
    private var visibleBooks: [JellyfinBook] {
        books.filter { !unreadOnly || state($0) != .completed && state($0) != .unknown }
    }
    private var target: JellyfinBook? { books.first { state($0) != .completed && $0.supported } ?? books.first { $0.supported } }
    // Counts are computed outside `body` so the view builder stays cheap to type-check (LEAF-45).
    private var completedCount: Int { books.filter { (book: JellyfinBook) -> Bool in state(book) == LibraryReadingState.completed }.count }
    private var offlineCount: Int { books.filter { (book: JellyfinBook) -> Bool in browser.downloaded[book.id] != nil }.count }
    private var unknownCount: Int { books.filter { (book: JellyfinBook) -> Bool in state(book) == LibraryReadingState.unknown }.count }
    private var columns: Int {
        if typeSize.isAccessibilitySize { return 1 }
        return max(2, min(settings.libraryColumns, width >= 600 ? 6 : (width >= 380 ? 4 : 3)))
    }
    private var columnChoices: [Int] { [2, 3, 4, 6].filter { $0 <= (width >= 600 ? 6 : (width >= 380 ? 4 : 3)) } }
    private func reloadShelf() {
        let entries = settings.jellyfinShelf(connection)
        entriesByID = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        group = settings.jellyfinShelfGroups(connection, entries: entries).first { $0.id == groupID }
        if let name = group?.name { seriesTitle = name }
        loaded = true
    }
    private func openTarget(_ book: JellyfinBook) {
        guard browser.connection == connection else { return }
        if browser.downloaded[book.id] != nil && state(book) != .completed {
            readTask?.cancel()
            readTask = Task {
                await browser.restoreDownloads(library: library)
                guard !Task.isCancelled, browser.connection == connection else { return }
                if let url = browser.downloaded[book.id] { openComic = OpenComic(url: url) }
                else { detail = book }
            }
        } else { detail = book }
    }
    private func actionTitle(_ book: JellyfinBook) -> String {
        if state(book) == .completed { return String(localized: "View first issue: \(book.name)") }
        if browser.downloaded[book.id] != nil {
            return state(book) == .unread ? String(localized: "Read next issue: \(book.name)") : String(localized: "Continue: \(book.name)")
        }
        return String(localized: "View next issue: \(book.name)")
    }

    /// Summary, continue action and filter above the issue grid; split out of `body` so the
    /// view builder stays within Swift's type-check budget (LEAF-45).
    @ViewBuilder private var seriesHeader: some View {
        if !books.isEmpty {
            Text("\(books.count) saved · \(completedCount) read · \(offlineCount) offline")
                .leafControlFont(14, weight: 600).foregroundStyle(Leaf.secondaryText)
                .accessibilityIdentifier("series.summary")
            let unknown: Int = unknownCount
            if unknown > 0 { Text("\(unknown) with unknown reading status").leafControlFont(12).foregroundStyle(Leaf.secondaryText) }
            if let target {
                Button { openTarget(target) } label: {
                    Label(actionTitle(target), systemImage: "book")
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
                .buttonStyle(JellyfinDetailReadStyle())
                .accessibilityIdentifier("series.continue")
            }
            Toggle("Unread only", isOn: $unreadOnly)
        }
    }

    var body: some View {
        GeometryReader { geo in
            ScrollView {
                if browser.connection != connection {
                    Text("This comic belongs to another Jellyfin session. Return to your library.").padding(18)
                } else if !loaded {
                    ProgressView().frame(maxWidth: .infinity).padding(24)
                } else {
                    VStack(alignment: .leading, spacing: 16) {
                        seriesHeader
                        if visibleBooks.isEmpty {
                            VStack(alignment: .leading, spacing: 12) {
                                Text(books.isEmpty ? "No issues are saved in this series. Return to your library to add it again." : "No unread issues in this series. Clear the filter to see all saved issues.")
                                    .leafControlFont(16).foregroundStyle(Leaf.text)
                                if !books.isEmpty {
                                    Button("Clear unread filter") { unreadOnly = false }.frame(minHeight: 44)
                                        .accessibilityIdentifier("series.clearFilter")
                                } else {
                                    Button("Back to library") { dismiss() }.frame(minHeight: 44)
                                }
                            }
                            .foregroundStyle(Leaf.goldText).padding(.vertical, 24)
                        } else {
                            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 16), count: columns), spacing: 18) {
                                ForEach(visibleBooks) { book in
                                    if let entry = entriesByID[book.id] {
                                        NavigationLink { JellyfinDetailView(item: book, model: browser, shelfEntry: entry) } label: {
                                            JellyfinComicCard(book: book, browser: browser, columns: columns, readingRevision: readingRevision)
                                        }
                                        .buttonStyle(.plain)
                                        .accessibilityIdentifier("series.issue." + book.id)
                                        .overlay(alignment: .topTrailing) {
                                            Menu { JellyfinShelfToggle(entry: entry, browser: browser, connection: connection) } label: {
                                                Image(systemName: "ellipsis").foregroundStyle(Leaf.text)
                                                    .frame(width: 28, height: 28).background(Leaf.raisedSurface, in: Circle())
                                                    .frame(width: 44, height: 44).contentShape(Rectangle())
                                            }.accessibilityLabel(Text("Shelf actions for \(book.name)"))
                                        }
                                    }
                                }
                            }
                        }
                    }.padding(18)
                }
            }
            .onAppear { width = geo.size.width; readingRevision &+= 1 }
            .onChange(of: geo.size.width) { width = $0 }
        }
        .navigationTitle(seriesTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                if width >= 600 {
                    Menu {
                        ForEach(columnChoices, id: \.self) { count in
                            Button { settings.libraryColumns = count } label: {
                                if count == columns { Label("\(count) columns", systemImage: "checkmark") }
                                else { Text("\(count) columns") }
                            }
                        }
                    } label: { Label(columns.formatted(), systemImage: "rectangle.split.3x1").frame(minHeight: 44) }
                    .disabled(typeSize.isAccessibilitySize)
                    .accessibilityLabel("Grid Columns").accessibilityValue(Text(columns.formatted())).accessibilityIdentifier("series.columns")
                }
                Menu {
                    Button("Remove series from Bracken", role: .destructive) { confirmRemoval = true }.disabled(group == nil)
                } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44).contentShape(Rectangle()) }
                .accessibilityLabel("Series options").accessibilityIdentifier("series.options")
            }
        }
        .background(settings.ground)
        .task(id: (connection?.id ?? "") + ":" + String(settings.jellyfinShelfRevision)) { reloadShelf() }
        .comicReaderPresentation(item: $openComic, namespace: readerNamespace) { library.refresh(); readingRevision &+= 1 }
        .navigationDestination(isPresented: Binding(get: { detail != nil }, set: { if !$0 { detail = nil } })) {
            if let book = detail { JellyfinDetailView(item: book, model: browser, shelfEntry: entriesByID[book.id]) }
        }
        .onDisappear { readTask?.cancel() }
        .alert("Remove series from Bracken?", isPresented: $confirmRemoval) {
            Button("Cancel", role: .cancel) {}
            Button("Remove from Bracken", role: .destructive) {
                guard let connection, browser.connection == connection, let group else { return }
                settings.removeJellyfinShelf(Set(group.books.map(\.id)), connection: connection)
            }
        } message: { Text("Jellyfin, downloads, and reading progress won’t change.") }
    }
}

struct BrowseJellyfinView: View {
    @EnvironmentObject private var settings: LeafSettings
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var browser: JellyfinBrowserModel
    @StateObject private var catalogue = JellyfinCatalogueModel()
    @State var query = ""
    @State private var unreadOnly = false
    @State private var showSettings = false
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
                    ForEach(catalogue.groups(entries)) { group in
                        Section {
                            if query.isEmpty {
                                DisclosureGroup {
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
