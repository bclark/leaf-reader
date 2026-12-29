import SwiftUI

/// Dedicated screen for a custom reading list, matching Android's ReadingListDetailScreen.kt.
/// A floating bar holds the list actions, with play in the middle and the rest under More.
struct ReadingListDetailView: View {
    let listId: String
    @ObservedObject var library: LibraryStore
    var linkedFiles: LinkedFilesStore? = nil
    let onDismiss: () -> Void
    var initialShowAddComics: Bool = false
    @ObservedObject var jellyfin: JellyfinBrowserModel
    @ObservedObject var catalogue: JellyfinCatalogueModel
    @State var downloadedOnly = false
    @Binding var unreadOnly: Bool
    var searchQuery = ""

    @Namespace private var coverTransition
    @State private var openComic: OpenComic?
    @State private var openLinked: LinkedComic?
    @EnvironmentObject private var settings: LeafSettings
    @State private var showAddComicsSheet = false
    @State private var selectedToAdd: Set<String> = []
    @State private var addSearchQuery = ""
    @State private var showOrderSheet = false
    @State private var showRenameAlert = false
    @State private var renameInput = ""
    @State private var showDeleteListAlert = false
    @State private var comicToRemove: String?
    @State private var markAllUndo: MarkAllUndo?
    @State private var selectedRemote: JellyfinBook?
    @State private var readableCopies: Set<URL> = []
    @ObservedObject private var covers = CoverLoader.shared

    private var currentList: ReadingListRecord? {
        library.readingLists.first { $0.id == listId }
    }

    private var catalogueBooks: [JellyfinBook] {
        catalogue.isCurrent(for: jellyfin.connection) ? catalogue.knownBooks : []
    }

    private var allMembers: [ReadingListMember] {
        ReadingListMember.resolve(currentList?.itemFilenames ?? [], local: library.comics,
            metadata: library.metadata, books: catalogueBooks, connection: jellyfin.connection,
            linked: linkedFiles?.comics ?? [])
    }

    private var members: [ReadingListMember] {
        allMembers.filter { !downloadedOnly || $0.url.map { readableCopies.contains($0) } == true }
    }

    private var completedCount: Int { members.filter { $0.completed == true }.count }
    private var allRead: Bool { !members.isEmpty && members.allSatisfy { $0.completed == true } }
    private var nextUnread: ReadingListMember? { members.first { $0.completed != true } ?? members.first }

    var heroButtonText: String {
        guard let target = nextUnread else { return String(localized: "Add comics") }
        if allRead { return String(localized: "Read \(target.title) again") }
        let started = (target.url ?? target.linked?.progressURL).flatMap { ReadingProgress.get($0)?.page }.map { $0 > 0 }
            ?? ((target.book?.userData?.PlayedPercentage ?? 0) > 0)
        return started || completedCount > 0
            ? String(localized: "Continue \(target.title)") : String(localized: "Start \(target.title)")
    }

    private var summaryText: String {
        let progressKnown = !members.isEmpty && members.allSatisfy { $0.completed != nil }
        let status = progressKnown
            ? String(localized: "\(completedCount) of \(members.count) read")
            : String(localized: "\(members.count) comics")
        guard !allRead, let next = nextUnread else { return status }
        return status + " · " + String(localized: "Next: \(next.title)")
    }

    private var visibleMembers: [ReadingListMember] {
        members.filter {
            LibraryBrowseState.includes(completed: $0.completed, unreadOnly: unreadOnly) &&
            LibraryBrowseState.matches(searchQuery, values: [$0.title, currentList?.name ?? ""])
        }
    }

    private var canFilterDownloads: Bool {
        allMembers.contains { JellyfinListReference(token: $0.id) != nil }
    }

    private var canMarkAll: Bool {
        !members.isEmpty && members.allSatisfy { $0.url != nil || $0.linked != nil }
    }

    private func markAll() {
        let read = !allRead
        let undo = MarkAllUndo(urls: members.compactMap { $0.url ?? $0.linked?.progressURL }, read: read)
        for comic in members.compactMap(\.linked) { linkedFiles?.markRead(comic, read: read) }
        library.markComicsRead(urls: members.compactMap(\.url), read: read)
        markAllUndo = undo
    }

    private func showAddComics() {
        selectedToAdd.removeAll()
        addSearchQuery = ""
        showAddComicsSheet = true
    }

    private func open(_ member: ReadingListMember) {
        markAllUndo = nil
        if let comic = member.linked { openLinked = comic }
        else if let url = member.url { openComic = OpenComic(url: url) }
        else if let book = member.book { selectedRemote = book }
    }

    private func move(_ member: ReadingListMember, direction: Int) {
        ReadingListStore.moveComic(in: listId, filename: member.id, direction: direction)
        library.refresh()
    }

    var body: some View {
        ZStack {
            settings.ground.ignoresSafeArea()
            Halftone(color: Leaf.crimson, alpha: 0.05).ignoresSafeArea()

            VStack(spacing: 0) {
                appBar
                GeometryReader { geo in
                    content(for: geo.size.width)
                }
            }
        }
        .floatingBar { dock }
        .markAllUndoToast($markAllUndo) {
            linkedFiles?.objectWillChange.send()
            library.refresh(backfill: false)
        }
        .leafAppearance(settings.theme)
        .navigationBarHidden(true)
        .comicReaderPresentation(item: $openComic, namespace: coverTransition) {
            library.refresh()
        }
        .linkedReaderPresentation(item: $openLinked, store: linkedFiles) {
            library.refresh(backfill: false)
        }
        .onChange(of: jellyfin.connection?.id) { _ in
            selectedToAdd.removeAll()
            selectedRemote = nil
        }
        .onAppear {
            if initialShowAddComics {
                showAddComicsSheet = true
            }
        }
        .sheet(isPresented: $showAddComicsSheet) {
            addComicsSheet.leafAppearance(settings.theme)
        }
        .sheet(isPresented: $showOrderSheet) {
            orderSheet.leafAppearance(settings.theme)
        }
        .sheet(item: $selectedRemote) { book in
            NavigationStack {
                JellyfinDetailView(item: book, model: jellyfin, creatorLibraryID: catalogue.libraryID,
                    creatorCachedBooks: catalogue.books).environmentObject(library)
                    .toolbar { ToolbarItem(placement: .cancellationAction) {
                        Button("Close") { selectedRemote = nil }
                    } }
            }
        }
        .task(id: downloadedOnly ? covers.revisions(for: library.comics) : []) {
            if downloadedOnly, let readable = try? await LibraryBrowseState.readableCopies(library.comics) {
                readableCopies = readable
            }
        }
        .alert("Rename Reading List", isPresented: $showRenameAlert) {
            TextField("List Name", text: $renameInput)
            Button("Cancel", role: .cancel) {}
            Button("Save") {
                let trimmed = renameInput.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    library.renameReadingList(id: listId, newName: trimmed)
                }
            }
        }
        .alert("Delete Reading List?", isPresented: $showDeleteListAlert) {
            Button("Cancel", role: .cancel) {}
            Button("Delete", role: .destructive) {
                library.deleteReadingList(id: listId)
                onDismiss()
            }
        } message: {
            Text("Delete “\(currentList?.name ?? String(localized: "Reading List"))”? The comics in this list will remain in your library.")
        }
        .alert("Remove from Reading List?", isPresented: Binding(
            get: { comicToRemove != nil },
            set: { if !$0 { comicToRemove = nil } }
        )) {
            Button("Cancel", role: .cancel) { comicToRemove = nil }
            Button("Remove", role: .destructive) {
                if let member = comicToRemove {
                    ReadingListStore.removeComic(from: listId, filename: member)
                    library.refresh()
                }
                comicToRemove = nil
            }
        } message: {
            let comicTitle = allMembers.first { $0.id == comicToRemove }?.title ?? String(localized: "this comic")
            Text("Remove “\(comicTitle)” from “\(currentList?.name ?? String(localized: "Reading List"))”? The comic file will stay in your library.")
        }
    }

    private var appBar: some View {
        CollectionHeader(title: currentList?.name ?? String(localized: "Reading List"),
            subtitle: summaryText, onBack: onDismiss)
    }

    private func isReadable(_ member: ReadingListMember) -> Bool {
        member.url != nil || member.book != nil || member.linked != nil
    }

    private var dock: some View {
        CollectionDock(unreadOnly: $unreadOnly, isEmpty: members.isEmpty, allRead: allRead,
            canMarkAll: canMarkAll, playName: heroButtonText, canPlay: nextUnread.map(isReadable) ?? false,
            markAll: markAll, play: { if let nextUnread { open(nextUnread) } }, add: showAddComics) {
            moreMenu
        }
    }

    private var moreMenu: some View {
        Menu {
            if !allMembers.isEmpty {
                Button { showOrderSheet = true } label: { Label("Edit order", systemImage: "arrow.up.arrow.down") }
            }
            if canFilterDownloads {
                Toggle(isOn: $downloadedOnly) { Label("Downloaded only", systemImage: "arrow.down.circle") }
            }
            Button {
                renameInput = currentList?.name ?? ""
                showRenameAlert = true
            } label: { Label("Rename Reading List", systemImage: "pencil") }
            Button(role: .destructive) { showDeleteListAlert = true } label: {
                Label("Delete Reading List", systemImage: "trash")
            }
        } label: {
            FloatingBarLabel(title: "More", systemImage: "ellipsis")
        }
        .menuOrder(.fixed)
        .buttonStyle(.plain)
        .accessibilityLabel(Text("More list options"))
        .accessibilityIdentifier("collection.more")
    }

    private var orderSheet: some View {
        let original = allMembers.map(\.id)
        return ReadingListOrderSheet(members: allMembers, linkedFiles: linkedFiles,
            onCancel: { showOrderSheet = false },
            onDone: { edited in
                ReadingListStore.applyEdit(to: listId, original: original, edited: edited)
                library.refresh()
                showOrderSheet = false
            })
    }

    @ViewBuilder private var filterRow: some View {
        if unreadOnly || (downloadedOnly && canFilterDownloads) {
            CollectionFilterRow(text: unreadOnly
                ? String(localized: "Showing \(visibleMembers.count) unread")
                : String(localized: "Showing \(visibleMembers.count) downloaded")) {
                unreadOnly = false
                if canFilterDownloads { downloadedOnly = false }
            }
        }
    }

    @ViewBuilder private func memberActions(_ member: ReadingListMember, order: Int) -> some View {
        Button("Read Comic") { open(member) }
            .disabled(member.url == nil && member.book == nil && member.linked == nil)
        if let url = member.url {
            Button(ReadingProgress.isCompleted(url) ? "Mark as Unread" : "Mark as Read") {
                library.markComicsRead(urls: [url], read: !ReadingProgress.isCompleted(url))
            }
        }
        Button("Move Up in Reading Order") { move(member, direction: -1) }.disabled(order == 1)
        Button("Move Down in Reading Order") { move(member, direction: 1) }.disabled(order == allMembers.count)
        Button("Remove from Reading List", role: .destructive) { comicToRemove = member.id }
    }

    private func content(for width: CGFloat) -> some View {
        let cols = CollectionLayout.columns(settings.libraryColumns, width: width)
        let gridColumns = Array(repeating: GridItem(.flexible(), spacing: CollectionLayout.gutter, alignment: .top), count: cols)

        return ScrollView {
            VStack(spacing: CollectionLayout.sectionSpacing) {
                if let next = nextUnread, next.url == nil && next.book == nil && next.linked == nil {
                    Text("The list keeps this item. Reconnect its account or restore the local copy to read it.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                filterRow
                if allMembers.isEmpty {
                    emptyStateCard
                } else {
                    LazyVGrid(columns: gridColumns, spacing: CollectionLayout.sectionSpacing) {
                        ForEach(visibleMembers) { member in
                            memberCard(member, columns: cols)
                        }
                    }
                }
            }
            .padding(.horizontal, CollectionLayout.margin)
            .padding(.top, 16)
            .padding(.bottom, FloatingBarLayout.clearance)
        }
    }

    private func memberCard(_ member: ReadingListMember, columns: Int) -> some View {
        let order = (currentList?.itemFilenames.firstIndex(of: member.id) ?? 0) + 1
        return Group {
            if let url = member.url {
                ReadingListComicCard(url: url, sequenceNumber: order,
                    metadata: library.metadata[url.lastPathComponent], progress: ReadingProgress.get(url),
                    columns: columns, coverTransition: coverTransition, onOpen: { open(member) })
            } else {
                remoteCard(member, order: order, columns: columns)
            }
        }
        .contextMenu { memberActions(member, order: order) }
        .accessibilityIdentifier("readingList.member." + member.id)
    }

    private func remoteCard(_ member: ReadingListMember, order: Int, columns: Int) -> some View {
        ZStack(alignment: .topLeading) {
            Button { open(member) } label: {
                if let comic = member.linked, let linkedFiles {
                    LinkedFileCard(comic: comic, store: linkedFiles, columns: columns)
                } else if let book = member.book {
                    JellyfinComicCard(book: book, browser: jellyfin, columns: columns)
                } else {
                    VStack(alignment: .leading, spacing: 6) {
                        GeneratedCover(title: member.title, columns: columns).aspectRatio(0.7, contentMode: .fit)
                        Text(member.title).leafControlFont(12, weight: 800)
                        Text("The list keeps this item. Reconnect its account or restore the local copy to read it.")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            .buttonStyle(.plain)
            .disabled(member.book == nil && member.linked == nil)
            Text("#\(order)")
                .font(.leafText(columns >= 4 ? 8.5 : 10, weight: 700)).foregroundStyle(Leaf.cream)
                .padding(.horizontal, 6).padding(.vertical, 2)
                .background(Leaf.ink.opacity(0.88), in: RoundedCornerShape(cornerRadius: 3))
                .padding(6)
                .allowsHitTesting(false)
        }
    }

    private var emptyStateCard: some View {
        VStack(spacing: 10) {
            Text("This list is empty")
                .font(.custom("SchibstedGrotesk-ExtraBold", size: 16, relativeTo: .headline))
                .foregroundColor(Leaf.text.opacity(0.75))
            Text("Add comics to build your reading order.")
                .leafControlFont(12, weight: 500)
                .foregroundColor(Leaf.secondaryText)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 40)
    }

    private var addComicsSheet: some View {
        NavigationStack {
            let q = addSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let availableComics = ReadingListMember.choices(local: library.comics, metadata: library.metadata,
                books: catalogue.isCurrent(for: jellyfin.connection) ? catalogue.books : [],
                connection: jellyfin.connection, excluding: currentList?.itemFilenames ?? [], query: q,
                linked: downloadedOnly ? [] : linkedFiles?.comics ?? [])
            ZStack {
                settings.ground.ignoresSafeArea()
                VStack(spacing: 0) {
                    // Live search field matching Android's "SEARCH BY TITLE OR SERIES..."
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(addSearchQuery.isEmpty ? Leaf.secondaryText : Leaf.goldText)
                        TextField("SEARCH BY TITLE OR SERIES…", text: $addSearchQuery)
                            .leafControlFont(13, weight: 600)
                            .foregroundColor(Leaf.text)
                            .tint(Leaf.goldText)
                            .textInputAutocapitalization(.characters)
                            .disableAutocorrection(true)
                        if !addSearchQuery.isEmpty {
                            Button { addSearchQuery = "" } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundColor(Leaf.secondaryText)
                                    .frame(width: 44, height: 44)
                                    .contentShape(Rectangle())
                                    .accessibilityLabel("CLEAR SEARCH")
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(10)
                    .background(settings.groundSoft)
                    .clipShape(RoundedCornerShape(cornerRadius: 6))
                    .overlay(
                        RoundedCornerShape(cornerRadius: 6)
                            .stroke(addSearchQuery.isEmpty ? Leaf.inkSoft : Leaf.ochre, lineWidth: 1.5)
                    )
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)

                    if catalogue.loading { ProgressView("Loading Jellyfin…") }
                    if jellyfin.connection != nil && !catalogue.indexComplete {
                        Text("Only loaded catalogue comics are shown.").font(.footnote).foregroundStyle(.secondary)
                    }
                    if availableComics.isEmpty {
                        VStack(spacing: 8) {
                            Text(q.isEmpty ? String(localized: "No more comics in the loaded library.") : String(localized: "No comics matching “\(addSearchQuery)”"))
                                .leafControlFont(13)
                                .foregroundColor(Leaf.secondaryText)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        List(availableComics) { member in
                            let isSelected = selectedToAdd.contains(member.id)
                            Button {
                                if isSelected { selectedToAdd.remove(member.id) }
                                else { selectedToAdd.insert(member.id) }
                            } label: {
                                HStack(spacing: 12) {
                                    if let url = member.url { SmallCoverThumb(url: url) }
                                    else if let comic = member.linked, let linkedFiles {
                                        LinkedCoverThumb(comic: comic, store: linkedFiles)
                                    } else { Image(systemName: "book.closed").frame(width: 44, height: 60).accessibilityHidden(true) }
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(member.title).leafControlFont(13, weight: 700).foregroundStyle(Leaf.text).lineLimit(2)
                                        if member.linked != nil {
                                            Text("Files").leafControlFont(11).foregroundStyle(Leaf.goldText)
                                        } else if let book = member.book {
                                            Text(book.seriesName ?? String(localized: "Jellyfin"))
                                                .leafControlFont(11).foregroundStyle(Leaf.secondaryText).lineLimit(1)
                                        }
                                    }
                                    Spacer()
                                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                        .font(.system(size: 18)).foregroundStyle(isSelected ? Leaf.goldText : Leaf.secondaryText)
                                }
                                .frame(minHeight: 60).contentShape(Rectangle())
                            }
                            .accessibilityIdentifier("readingList.choice." + member.id)
                            .accessibilityValue(isSelected ? Text("Selected") : Text("Not selected"))
                            .listRowBackground(settings.groundSoft)
                        }
                        .listStyle(.plain)
                    }
                }
            }
            .navigationTitle("Add Comics to List")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { showAddComicsSheet = false }
                        .foregroundColor(Leaf.goldText)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add (\(selectedToAdd.count))") {
                        let orderedSelection = ReadingListMember.choices(local: library.comics, metadata: library.metadata,
                            books: catalogue.isCurrent(for: jellyfin.connection) ? catalogue.books : [],
                            connection: jellyfin.connection, excluding: currentList?.itemFilenames ?? [], query: "",
                            linked: downloadedOnly ? [] : linkedFiles?.comics ?? [])
                            .filter { selectedToAdd.contains($0.id) }.map(\.id)
                        ReadingListStore.addComics(to: listId, filenames: orderedSelection)
                        library.refresh()
                        showAddComicsSheet = false
                    }
                    .foregroundColor(selectedToAdd.isEmpty ? Leaf.secondaryText : Leaf.goldText)
                    .disabled(selectedToAdd.isEmpty)
                }
            }
        }
    }
}

/// Comic card inside `ReadingListDetailView` showing its sequence badge (#1, #2).
struct ReadingListComicCard: View {
    @ObservedObject private var covers = CoverLoader.shared
    @EnvironmentObject private var settings: LeafSettings
    let url: URL
    let sequenceNumber: Int
    let metadata: ComicMetadataRecord?
    let progress: Progress?
    var columns: Int = 2
    var coverTransition: Namespace.ID? = nil
    let onOpen: () -> Void

    @State private var coverPixels = 0
    @State private var cover: UIImage?
    @State private var pages = 0

    private var displayTitle: String {
        metadata?.title ?? url.deletingPathExtension().lastPathComponent
    }

    private var lastPage: Int { progress?.page ?? 0 }
    private var pageCount: Int { progress?.total ?? pages }
    private var started: Bool { lastPage > 0 }
    private var progressFraction: Double {
        guard pageCount > 0 else { return 0 }
        if progress?.isCompleted == true { return 1.0 }
        return min(max(Double(lastPage + 1) / Double(pageCount), 0), 1)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .bottom) {
                Group {
                    if let cover {
                        LibraryCoverArtwork(image: cover)
                    } else {
                        GeneratedCover(
                            title: url.deletingPathExtension().lastPathComponent,
                            columns: columns
                        )
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipped()

                // Top-left sequence badge (#1, #2, ...)
                VStack {
                    HStack(alignment: .top) {
                        Text("#\(sequenceNumber)")
                            .font(.leafText(columns >= 4 ? 8.5 : 10, weight: 700))
                            .foregroundColor(Leaf.cream)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Leaf.ink.opacity(0.88))
                            .clipShape(RoundedCornerShape(cornerRadius: 3))
                            .overlay(
                                RoundedCornerShape(cornerRadius: 3)
                                    .stroke(Leaf.ochre, lineWidth: 1)
                            )

                        Spacer()
                    }
                    Spacer()
                }
                .padding(6)

                // Bottom progress bar
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Leaf.ink
                        Leaf.ochre.frame(width: started ? geo.size.width * CGFloat(progressFraction) : 0)
                    }
                }
                .frame(height: columns >= 4 ? 5 : 7)
            }
            .aspectRatio(0.7, contentMode: .fit)
            .background(settings.groundSoft)
            .clipShape(RoundedCornerShape(cornerRadius: 4))
            .comicCoverSource(url: url, namespace: coverTransition)
            .overlay(RoundedCornerShape(cornerRadius: 4).stroke(Color.clear, lineWidth: columns >= 4 ? 2 : 3))
            .shadow(color: .black.opacity(0.24), radius: columns >= 4 ? 3 : 5, y: 3)
            .contentShape(Rectangle())
            .onTapGesture {
                onOpen()
            }

            Text(displayTitle)
                .font(.leafText(columns >= 4 ? 10 : 12, weight: 800))
                .foregroundColor(Leaf.text)
                .lineLimit(2)
                .padding(.top, columns >= 4 ? 6 : 9)

            Text(started
                 ? String(localized: "\(progressFraction.formatted(.percent.precision(.fractionLength(0)))) · page \(lastPage + 1) of \(pageCount)")
                 : String(localized: "\(pageCount) pages"))
                .font(.leafText(columns >= 4 ? 8.5 : 9.5, weight: 500))
                .foregroundColor(started ? Leaf.goldText : Leaf.secondaryText)
                .lineLimit(1)
                .padding(.top, 2)
        }
        .libraryCoverResolution($coverPixels)
        .task(id: StackCoverRequest(keys: covers.revisions(for: [url]).map { .local($0) }, pixels: coverPixels)) {
            guard coverPixels > 0 else { return }
            let loaded = await CoverLoader.load(for: url, maxPixel: coverPixels)
            guard !Task.isCancelled else { return }
            cover = loaded.cover
            pages = loaded.pageCount
            ReadingProgress.resyncTotalIfNeeded(url, actualTotal: loaded.pageCount)
        }
    }
}
