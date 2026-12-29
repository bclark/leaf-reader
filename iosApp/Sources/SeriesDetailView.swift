import SwiftUI

/// Dedicated screen for a series stack, matching Android's SeriesDetailScreen.kt.
/// A floating bar holds every series action, with play in the middle.
struct SeriesDetailView: View {
    let seriesName: String
    let volume: String?
    @ObservedObject var library: LibraryStore
    var linkedFiles: LinkedFilesStore? = nil
    let onDismiss: () -> Void
    @Binding var unreadOnly: Bool
    var searchQuery = ""
    var availableCopies: Set<URL>? = nil

    @Namespace private var coverTransition
    @State private var openComic: OpenComic?
    @State private var openLinked: LinkedComic?
    @State private var seriesError: String?
    @EnvironmentObject private var settings: LeafSettings
    @State private var showAddComicsSheet = false
    @State private var selectedToAdd: Set<URL> = []
    @State private var addSearchQuery = ""
    @State private var showRemoveComicsSheet = false
    @State private var comicToRemove: URL?
    @State private var markAllUndo: MarkAllUndo?

    private var visibleLinks: [LinkedComic] { availableCopies == nil ? linkedFiles?.comics ?? [] : [] }

    private var seriesComics: [URL] {
        library.comics(inSeries: seriesName, linked: visibleLinks).filter { availableCopies?.contains($0) ?? true }
    }

    private func metadata(for url: URL) -> ComicMetadataRecord? {
        linkedFiles?.comic(for: url)?.shelfMetadata ?? library.metadata[url.lastPathComponent]
    }

    private func title(for url: URL) -> String {
        linkedFiles?.comic(for: url)?.title ?? metadata(for: url)?.title ?? url.deletingPathExtension().lastPathComponent
    }

    private func open(_ url: URL) {
        markAllUndo = nil
        if let comic = linkedFiles?.comic(for: url) { openLinked = comic }
        else if url.isFileURL { openComic = OpenComic(url: url) }
    }

    private func mark(_ urls: [URL], read: Bool) {
        for url in urls {
            if let comic = linkedFiles?.comic(for: url) { linkedFiles?.markRead(comic, read: read) }
        }
        library.markComicsRead(urls: urls.filter(\.isFileURL), read: read)
    }

    private func markAll() {
        let read = !allRead
        let undo = MarkAllUndo(urls: seriesComics, read: read)
        mark(seriesComics, read: read)
        markAllUndo = undo
    }

    private func remove(_ urls: [URL]) {
        updateSeries(urls, name: nil, volume: nil)
        if seriesError == nil && seriesComics.isEmpty { onDismiss() }
    }

    private func updateSeries(_ urls: [URL], name: String?, volume: String?) {
        do {
            try linkedFiles?.setSeries(urls: urls, name: name, volume: volume)
            if let name { library.addToSeries(urls: urls.filter(\.isFileURL), name: name) }
            else { library.setSeries(urls: urls.filter(\.isFileURL), series: nil, volume: nil) }
        } catch { seriesError = error.localizedDescription }
    }

    private var completedCount: Int {
        seriesComics.filter { ReadingProgress.isCompleted($0) }.count
    }

    private var nextUnread: URL? {
        seriesComics.first { !ReadingProgress.isCompleted($0) } ?? seriesComics.first
    }

    private var allRead: Bool {
        guard !seriesComics.isEmpty else { return false }
        return completedCount == seriesComics.count
    }

    var heroButtonText: String {
        guard let target = nextUnread else { return String(localized: "Add comics") }
        let title = title(for: target)
        if allRead { return String(localized: "Read \(title) again") }
        let started = (ReadingProgress.get(target)?.page ?? 0) > 0 || completedCount > 0
        return started ? String(localized: "Continue \(title)") : String(localized: "Start \(title)")
    }

    private var summaryText: String {
        var parts: [String] = []
        if let volume, !volume.isEmpty { parts.append(volume) }
        parts.append(seriesComics.isEmpty
            ? String(localized: "\(0) comics")
            : String(localized: "\(completedCount) of \(seriesComics.count) read"))
        if !allRead, let nextUnread {
            let next = title(for: nextUnread)
            parts.append(String(localized: "Next: \(next)"))
        }
        return parts.joined(separator: " · ")
    }

    private var visibleComics: [URL] {
        seriesComics.filter {
            (!unreadOnly || !ReadingProgress.isCompleted($0)) &&
            LibraryBrowseState.matches(searchQuery, values: [$0.lastPathComponent, title(for: $0), seriesName])
        }
    }

    private func showAddComics() {
        selectedToAdd.removeAll()
        addSearchQuery = ""
        showAddComicsSheet = true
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
        .alert("Could not update linked Files", isPresented: Binding(
            get: { seriesError != nil }, set: { if !$0 { seriesError = nil } }
        )) { Button("OK", role: .cancel) {} } message: { Text(seriesError ?? "") }
        .sheet(isPresented: $showAddComicsSheet) {
            addComicsSheet.leafAppearance(settings.theme)
        }
        .sheet(isPresented: $showRemoveComicsSheet) {
            removeComicsSheet.leafAppearance(settings.theme)
        }
        .alert("Remove from Series?", isPresented: Binding(
            get: { comicToRemove != nil },
            set: { if !$0 { comicToRemove = nil } }
        )) {
            Button("Cancel", role: .cancel) { comicToRemove = nil }
            Button("Remove", role: .destructive) {
                if let url = comicToRemove {
                    remove([url])
                }
                comicToRemove = nil
            }
        } message: {
            Text("This comic will be detached from “\(seriesName)” and returned to your standalone library.")
        }
    }

    private var appBar: some View {
        CollectionHeader(title: seriesName, subtitle: summaryText, onBack: onDismiss)
    }

    private var dock: some View {
        CollectionDock(unreadOnly: $unreadOnly, isEmpty: seriesComics.isEmpty, allRead: allRead,
            playName: heroButtonText, markAll: markAll,
            play: { if let nextUnread { open(nextUnread) } }, add: showAddComics) {
            if !seriesComics.isEmpty {
                FloatingBarButton(title: "Remove", name: "Remove comics", systemImage: "minus.circle") {
                    showRemoveComicsSheet = true
                }
                .accessibilityIdentifier("collection.remove")
            }
        }
    }

    private var removeComicsSheet: some View {
        RemoveFromSeriesSheet(comics: seriesComics, linkedFiles: linkedFiles, title: { title(for: $0) },
            onCancel: { showRemoveComicsSheet = false },
            onRemove: { urls in
                showRemoveComicsSheet = false
                remove(urls)
            })
    }

    private func content(for width: CGFloat) -> some View {
        let cols = CollectionLayout.columns(settings.libraryColumns, width: width)
        let gridColumns = Array(repeating: GridItem(.flexible(), spacing: CollectionLayout.gutter, alignment: .top), count: cols)

        return ScrollView {
            VStack(spacing: CollectionLayout.sectionSpacing) {
                if unreadOnly {
                    CollectionFilterRow(text: String(localized: "Showing \(visibleComics.count) unread")) {
                        unreadOnly = false
                    }
                }
                LazyVGrid(columns: gridColumns, spacing: CollectionLayout.sectionSpacing) {
                    ForEach(visibleComics, id: \.self) { url in
                        let isRead = ReadingProgress.isCompleted(url)
                        let lastPage = ReadingProgress.get(url)?.page ?? 0
                        Group {
                            if let linkedFiles, let comic = linkedFiles.comic(for: url) {
                                Button { open(url) } label: {
                                    LinkedFileCard(comic: comic, store: linkedFiles, columns: cols)
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("linked-file-\(comic.id.uuidString)")
                            } else {
                        SeriesIssueCard(
                            url: url,
                            metadata: metadata(for: url),
                            progress: ReadingProgress.get(url),
                            columns: cols,
                            coverTransition: coverTransition,
                            onOpen: { open(url) }
                        )
                            }
                        }
                        .contextMenu {
                            Button {
                                open(url)
                            } label: {
                                Label(
                                    lastPage > 0 ? String(localized: "Continue Reading (pg \(lastPage + 1))") : String(localized: "Read Comic"),
                                    systemImage: "play.fill"
                                )
                            }
                            Button {
                                mark([url], read: !isRead)
                            } label: {
                                Label(isRead ? String(localized: "Mark as Unread") : String(localized: "Mark as Read"), systemImage: "checkmark.circle")
                            }
                            Button(role: .destructive) {
                                comicToRemove = url
                            } label: {
                                Label("Remove from Series", systemImage: "rectangle.badge.minus")
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, CollectionLayout.margin)
            .padding(.top, 16)
            .padding(.bottom, FloatingBarLayout.clearance)
        }
    }

    private var addComicsSheet: some View {
        NavigationStack {
            let q = addSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let availableComics = (library.comics + visibleLinks.map(\.progressURL)).filter { url in
                guard !seriesComics.contains(url) else { return false }
                if q.isEmpty { return true }
                let title = title(for: url).lowercased()
                let series = metadata(for: url)?.series?.lowercased() ?? ""
                return title.contains(q) || series.contains(q)
            }
            ZStack {
                settings.ground.ignoresSafeArea()
                VStack(spacing: 0) {
                    // Search bar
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

                    if availableComics.isEmpty {
                        VStack(spacing: 8) {
                            Text(q.isEmpty ? String(localized: "No other comics available to add.") : String(localized: "No comics matching “\(addSearchQuery)”"))
                                .leafControlFont(13)
                                .foregroundColor(Leaf.secondaryText)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        List(availableComics, id: \.self) { url in
                            let isSelected = selectedToAdd.contains(url)
                            Button {
                                if isSelected { selectedToAdd.remove(url) }
                                else { selectedToAdd.insert(url) }
                            } label: {
                                HStack(spacing: 12) {
                                    if let linkedFiles, let comic = linkedFiles.comic(for: url) {
                                        LinkedCoverThumb(comic: comic, store: linkedFiles)
                                    } else {
                                        SmallCoverThumb(url: url)
                                    }
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(title(for: url))
                                            .leafControlFont(13, weight: 700)
                                            .foregroundColor(Leaf.text)
                                            .lineLimit(1)
                                        if url.scheme == "leaf-files" {
                                            Text("Files").leafControlFont(11).foregroundColor(Leaf.goldText)
                                        }
                                        if let s = metadata(for: url)?.series, !s.isEmpty {
                                            Text("Current: \(s)")
                                                .leafControlFont(11)
                                                .foregroundColor(Leaf.secondaryText)
                                                .lineLimit(1)
                                        }
                                    }
                                    Spacer()
                                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                        .font(.system(size: 18))
                                        .foregroundColor(isSelected ? Leaf.goldText : Leaf.secondaryText)
                                }
                            }
                            .listRowBackground(settings.groundSoft)
                        }
                        .listStyle(.plain)
                    }
                }
            }
            .navigationTitle("Add to \(seriesName)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { showAddComicsSheet = false }
                        .foregroundColor(Leaf.goldText)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add (\(selectedToAdd.count))") {
                        updateSeries(Array(selectedToAdd), name: seriesName, volume: volume)
                        showAddComicsSheet = false
                    }
                    .foregroundColor(selectedToAdd.isEmpty ? Leaf.secondaryText : Leaf.goldText)
                    .disabled(selectedToAdd.isEmpty)
                }
            }
        }
    }
}

struct LinkedCoverThumb: View {
    let comic: LinkedComic
    @ObservedObject var store: LinkedFilesStore
    var body: some View {
        Group {
            if let image = store.cover(for: comic) {
                LibraryCoverArtwork(image: image)
            } else {
                GeneratedCover(title: comic.title, columns: 4)
            }
        }
        .frame(width: 36, height: 50)
        .clipShape(RoundedCornerShape(cornerRadius: 3))
        .accessibilityHidden(true)
    }
}

/// Small 36x50 cover thumbnail used in multi-select picker sheets.
struct SmallCoverThumb: View {
    @ObservedObject private var covers = CoverLoader.shared
    let url: URL
    @State private var cover: UIImage?

    var body: some View {
        Group {
            if let cover {
                Image(uiImage: cover)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    Leaf.inkSoft
                    Text(url.deletingPathExtension().lastPathComponent.prefix(2).uppercased())
                        .font(.leafText(12, weight: 700))
                        .foregroundColor(Leaf.creamMuted)
                }
            }
        }
        .frame(width: 36, height: 50)
        .clipShape(RoundedCornerShape(cornerRadius: 3))
        .task(id: covers.revisions(for: [url])) {
            cover = await CoverLoader.load(for: url).cover
        }
    }
}

/// Single issue card in the series detail view.
struct SeriesIssueCard: View {
    @ObservedObject private var covers = CoverLoader.shared
    @EnvironmentObject private var settings: LeafSettings
    let url: URL
    let metadata: ComicMetadataRecord?
    let progress: Progress?
    var columns: Int = 2
    var coverTransition: Namespace.ID? = nil
    var onOpen: (() -> Void)? = nil

    @State private var coverPixels = 0
    @State private var cover: UIImage?
    @State private var pages = 0

    private var issueBadge: String? {
        if let num = metadata?.issueNumber {
            return String(localized: "ISSUE #\(num.cleanNumber)")
        }
        return nil
    }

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

                // Issue # badge at bottom-left above progress bar
                if let badge = issueBadge {
                    HStack {
                        Text(badge)
                            .font(.leafText(columns >= 4 ? 8 : 9.5, weight: 700))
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
                    .padding(.leading, 6)
                    .padding(.bottom, columns >= 4 ? 10 : 12)
                }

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
                onOpen?()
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

extension Float {
    var cleanNumber: String {
        self.truncatingRemainder(dividingBy: 1) == 0 ? String(format: "%.0f", self) : String(self)
    }
}
