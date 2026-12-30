import SwiftUI
import LeafShared

/// Translate known credit labels for display without changing server metadata or custom roles.
private func localizedJellyfinCreditRole(_ role: String) -> String {
    let value = role.trimmingCharacters(in: .whitespacesAndNewlines)
    switch value.lowercased() {
    case "writer": return String(localized: "Writer")
    case "author": return String(localized: "Author")
    case "artist": return String(localized: "Artist")
    case "penciler", "penciller": return String(localized: "Penciller")
    case "colorist": return String(localized: "Colorist")
    case "inker": return String(localized: "Inker")
    case "letterer": return String(localized: "Letterer")
    case "editor": return String(localized: "Editor")
    case "coverartist", "cover artist": return String(localized: "Cover artist")
    case "translator": return String(localized: "Translator")
    case "creator": return String(localized: "Creator")
    default: return role
    }
}

extension JellyfinPerson {
    var isCoverArtistCredit: Bool {
        [type, role].compactMap { $0 }.contains { value in
            value.lowercased().filter { !$0.isWhitespace && $0 != "-" && $0 != "_" } == "coverartist"
        }
    }
}

struct JellyfinDetailView: View {
    let item: JellyfinBook
    @ObservedObject var model: JellyfinBrowserModel
    var creatorLibraryID: String? = nil
    var creatorCachedBooks: [JellyfinBook] = []
    var shelfEntry: JellyfinShelfEntry? = nil
    /// The app's green header, for screens pushed over the library. Sheets keep the system bar.
    var brandHeader = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .footnote) private var roleWidth: CGFloat = 80
    @EnvironmentObject private var library: LibraryStore
    @EnvironmentObject private var settings: LeafSettings
    @State private var book: JellyfinBook?
    @State private var details: JellyfinItemDetails?
    @State private var error: String?
    @State private var loading = true
    @State private var retry = 0
    @State private var confirmRemoval = false
    @State private var coverArtistsExpanded = false
    @State private var openComic: OpenComic?
    @State private var readTask: Task<Void, Never>?
    @Namespace private var readerNamespace
    @State private var sourceConnection: JellyfinConnection?

    init(item: JellyfinBook, model: JellyfinBrowserModel, creatorLibraryID: String? = nil,
         creatorCachedBooks: [JellyfinBook] = [], shelfEntry: JellyfinShelfEntry? = nil,
         brandHeader: Bool = false) {
        self.item = item
        self.model = model
        self.creatorLibraryID = creatorLibraryID
        self.creatorCachedBooks = creatorCachedBooks
        self.shelfEntry = shelfEntry
        self.brandHeader = brandHeader
        self._sourceConnection = State(initialValue: model.connection)
    }

    private var isCurrent: Bool { model.connection == sourceConnection }

    var body: some View {
        if brandHeader {
            VStack(spacing: 0) {
                CollectionHeader(title: String(localized: "Comic details"), subtitle: nil, onBack: { dismiss() }) {
                    if isCurrent { manageMenu }
                }
                currentContent
            }
            .background(settings.ground.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .keepsSwipeBack()
        } else {
            currentContent
                .navigationTitle("Comic details")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar(.visible, for: .navigationBar)
                .toolbar {
                    ToolbarItem(placement: .primaryAction) {
                        if isCurrent { manageMenu }
                    }
                }
        }
    }

    @ViewBuilder private var currentContent: some View {
        if isCurrent {
            detailContent
        } else {
            Text("This comic belongs to another Jellyfin session. Return to your library.")
                .foregroundStyle(Leaf.text)
                .padding(CollectionLayout.margin)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    private var manageMenu: some View {
        Menu { managementControls } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 18, weight: .bold))
                .foregroundStyle(brandHeader ? Leaf.paperWhite : Leaf.goldText)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Manage comic")
        .accessibilityIdentifier("detail.manage")
    }

    private var detailContent: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                JellyfinDetailHero(item: book ?? item, details: details, client: model.client,
                    profileID: model.connection?.id ?? "", localURL: model.downloaded[item.id]) {
                    readingStatus
                } actions: {
                    readingControls
                }
                operationStatus
                if let details {
                    about(details)
                    if !details.people.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            sectionTitle("Creators")
                            credits
                        }
                    }
                }
            }
            .padding(.horizontal, CollectionLayout.margin)
            .padding(.top, 16)
            .padding(.bottom, 40)
            .frame(maxWidth: 840, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .foregroundStyle(Leaf.text)
        .alert("Remove download?", isPresented: $confirmRemoval) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                if let url = model.downloaded[item.id] {
                    Task {
                        await library.deletePreservingJellyfinProgress([url])
                        await model.restoreDownloads(library: library)
                    }
                }
            }
        } message: {
            Text("This removes the imported copy. The original file is untouched.")
        }
        .background(settings.ground)
        .tint(Leaf.goldText)
        .task(id: [String(retry), model.connection?.id ?? ""]) {
            model.clearSyncStatus()
            loading = true
            error = nil
            let saved = await model.cachedDetails(item)
            guard !Task.isCancelled else { return }
            book = saved?.0
            details = saved?.1
            await model.restoreDownloads(library: library)
            do {
                let (book, details) = try await model.details(item)
                try Task.checkCancellation()
                self.book = book
                self.details = details
            } catch is CancellationError {
                return
            } catch {
                guard !Task.isCancelled else { return }
                self.error = (error as? JellyfinError)?.localizedDescription ?? JellyfinError.network.localizedDescription
            }
            loading = false
        }
        .onDisappear {
            readTask?.cancel()
            if model.activeItemID == item.id { model.cancel() }
        }
        .comicReaderPresentation(item: $openComic, namespace: readerNamespace) { library.refresh() }
    }

    private func sectionTitle(_ title: LocalizedStringKey) -> some View {
        Text(title).leafControlFont(17, weight: 800).accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder private func about(_ details: JellyfinItemDetails) -> some View {
        let overview = details.overview ?? ""
        if !overview.isEmpty || !details.genres.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                if !overview.isEmpty {
                    sectionTitle("Synopsis")
                    Text(overview).leafControlFont(15, weight: 400).textSelection(.enabled)
                }
                if !details.genres.isEmpty {
                    Text(verbatim: details.genres.joined(separator: " · "))
                        .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
                        .accessibilityLabel(Text("Genres"))
                        .accessibilityValue(Text(verbatim: details.genres.formatted(.list(type: .and))))
                }
            }
        }
    }

    private var inShelf: Bool {
        settings.jellyfinShelf(sourceConnection).contains { $0.id == item.id }
    }

    private func shelfToggle(_ connection: JellyfinConnection, inMenu: Bool = false) -> some View {
        JellyfinShelfToggle(entry: shelfEntry ?? settings.jellyfinShelf(connection).first(where: { $0.id == item.id })
            ?? JellyfinShelfEntry(book: item.withoutServerPath, libraryID: creatorLibraryID ?? "", folderName: nil),
            browser: model, connection: connection, inMenu: inMenu)
    }

    @ViewBuilder private var operationStatus: some View {
        if let conflict = model.syncConflict, conflict.itemID == item.id {
            JellyfinSyncConflictView(conflict: conflict, choose: { useDevice in
                model.syncProgress(book ?? item, library: library,
                    choice: .init(conflict: conflict, useDevice: useDevice))
            }, deferChoice: { model.dismissSyncConflict() }).disabled(model.busy)
        }
        if let message = model.message { Text(message).foregroundStyle(Leaf.secondaryText) }
        if details?.fromCache == true {
            Text("Saved details. Connect to refresh.")
                .font(.footnote).foregroundStyle(Leaf.secondaryText)
        }
        if loading { ProgressView("Loading Jellyfin…") }
        else if let error {
            VStack(alignment: .leading, spacing: 8) {
                Text(error)
                Button("Retry") { retry += 1 }.frame(minHeight: 44)
            }
        }
    }

    @ViewBuilder private var credits: some View {
        if let details, !details.people.isEmpty {
            let storyCreators = details.people.filter { !$0.isCoverArtistCredit }
            let coverArtists = details.people.filter { $0.isCoverArtistCredit }
            VStack(alignment: .leading, spacing: 0) {
                creditRows(storyCreators)
                if !coverArtists.isEmpty {
                    DisclosureGroup(isExpanded: $coverArtistsExpanded) {
                        coverArtistNames(coverArtists).padding(.top, 4)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    } label: {
                        Text("Cover artists (\(coverArtists.count))")
                            .leafControlFont(15, weight: 700)
                            .frame(minHeight: 48)
                            .accessibilityIdentifier("detail.coverArtists")
                    }
                    .overlay(alignment: .top) { creditDivider }
                }
            }
        }
    }

    /// One line per credit, in two columns where they fit.
    private func creditRows(_ people: [JellyfinPerson]) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 600 : 300), spacing: 24, alignment: .top)],
                  alignment: .leading, spacing: 0) {
            ForEach(Array(people.enumerated()), id: \.offset) { _, person in
                creatorLink(person) { creditRow(person) }
            }
        }
    }

    private func creditRow(_ person: JellyfinPerson) -> some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: 12))
        return HStack(spacing: 12) {
            layout {
                Text(verbatim: creditRole(person))
                    .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
                    .frame(width: typeSize.isAccessibilitySize ? nil : roleWidth, alignment: .leading)
                Text(verbatim: person.name).leafControlFont(15, weight: 700)
            }
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.system(size: 12, weight: .bold))
                .foregroundStyle(Leaf.secondaryText)
        }
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
        .overlay(alignment: .top) { creditDivider }
    }

    private var creditDivider: some View { Leaf.secondaryText.opacity(0.25).frame(height: 1) }

    private func coverArtistNames(_ people: [JellyfinPerson]) -> some View {
        JellyfinFlowLayout(spacing: 8) {
            ForEach(Array(people.enumerated()), id: \.offset) { _, person in
                creatorLink(person) {
                    Text(verbatim: person.name).leafControlFont(14, weight: 600)
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        .frame(minHeight: 44)
                        .background(settings.groundSoft, in: RoundedRectangle(cornerRadius: 22))
                }
            }
        }
    }

    private func creditRole(_ person: JellyfinPerson) -> String {
        let role = [person.type, person.role].compactMap { $0 }
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .map(localizedJellyfinCreditRole)
            .reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
            .joined(separator: " · ")
        return role.isEmpty ? String(localized: "Creator") : role
    }

    private func creatorLink<Content: View>(_ person: JellyfinPerson, @ViewBuilder label: () -> Content) -> some View {
        NavigationLink {
            JellyfinCreatorView(person: person,
                libraryID: creatorLibraryID ?? model.folders.first?.id,
                cachedBooks: creatorCachedBooks, sourceConnection: sourceConnection, browser: model)
        } label: { label().contentShape(Rectangle()) }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Find comics by \(person.name), \(creditRole(person))"))
    }

    private var localProgress: Progress? { model.downloaded[item.id].flatMap { ReadingProgress.get($0) } }

    private var readingState: LibraryReadingState {
        model.downloaded[item.id] == nil ? .remote((book ?? item).userData) : .local(localProgress)
    }

    /// Where the reader is up to, under the title.
    @ViewBuilder private var readingStatus: some View {
        if model.activeItemID != item.id {
            if readingState == .completed {
                Label("Finished", systemImage: "checkmark")
                    .leafControlFont(13, weight: 600).foregroundStyle(Leaf.goldText)
            } else if let progress = localProgress, progress.total > 0 {
                let page = min(progress.total, max(1, progress.page + 1))
                VStack(alignment: .leading, spacing: 8) {
                    Text("Page \(page) of \(progress.total)")
                        .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
                    progressBar(Double(page) / Double(progress.total))
                }
            } else if case .progress(let fraction) = readingState {
                VStack(alignment: .leading, spacing: 8) {
                    Text(verbatim: readingState.label)
                        .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
                    progressBar(fraction)
                }
            } else if readingState == .started {
                Text(verbatim: readingState.label)
                    .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
            }
        }
    }

    private func progressBar(_ fraction: Double) -> some View {
        ProgressView(value: min(1, max(0, fraction))).tint(Leaf.ochre).accessibilityHidden(true)
    }

    private var readTitle: String {
        guard model.downloaded[item.id] != nil, let progress = localProgress else { return String(localized: "Read") }
        if progress.isCompleted { return String(localized: "Read again") }
        return progress.page > 0 ? String(localized: "Continue") : String(localized: "Read")
    }

    private var storageNote: String {
        let saved = model.downloaded[item.id] != nil
            ? String(localized: "Saved on this device.") : String(localized: "Downloads first, then stays on this device.")
        return inShelf ? saved + " " + String(localized: "In your library.") : saved
    }

    @ViewBuilder private var readingControls: some View {
        if model.activeItemID == item.id {
            JellyfinActivityView(activity: model.activity, transferred: model.transferred,
                total: model.total, cancel: { readTask?.cancel(); model.cancel() })
        } else if model.downloaded[item.id] != nil || (book ?? item).supported {
            VStack(alignment: .leading, spacing: 8) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) { primaryButtons }
                    VStack(spacing: 8) { primaryButtons }
                }
                Text(verbatim: storageNote)
                    .leafControlFont(13, weight: 500).foregroundStyle(Leaf.secondaryText)
            }
        } else {
            Text("Unsupported format").foregroundStyle(Leaf.secondaryText)
        }
    }

    @ViewBuilder private var primaryButtons: some View {
        Button(action: read) {
            Label(readTitle, systemImage: "book").lineLimit(1).frame(maxWidth: .infinity, minHeight: 36)
        }
        .buttonStyle(JellyfinDetailReadStyle())
        .disabled(model.downloaded[item.id] == nil && (model.busy || model.needsSignIn))
        if let connection = sourceConnection, !inShelf {
            shelfToggle(connection)
                .buttonStyle(JellyfinDetailSecondaryStyle())
        }
    }

    @ViewBuilder private var managementControls: some View {
        if let connection = model.connection {
            JellyfinAddToListMenu(book: book ?? item, connection: connection, library: library)
        }
        if model.downloaded[item.id] != nil {
            Button { confirmRemoval = true } label: { Label("Remove download", systemImage: "trash") }
                .disabled(model.busy)
            Button { model.syncProgress(book ?? item, library: library) } label: {
                Label("Sync reading position", systemImage: "arrow.triangle.2.circlepath")
            }
            .disabled(model.busy || model.needsSignIn)
        } else if (book ?? item).supported {
            Button { model.importBook(book ?? item, library: library) } label: {
                Label("Download", systemImage: "arrow.down.circle")
            }
            .disabled(model.busy || model.needsSignIn)
        }
        if let connection = sourceConnection {
            shelfToggle(connection, inMenu: true)
        }
    }

    private func read() {
        guard model.downloaded[item.id] != nil else {
            model.importBook(book ?? item, library: library) { openComic = OpenComic(url: $0) }
            return
        }
        model.clearSyncStatus()
        readTask?.cancel()
        readTask = Task {
            await model.restoreDownloads(library: library)
            guard !Task.isCancelled, let url = model.downloaded[item.id] else { return }
            openComic = OpenComic(url: url)
        }
    }
}

struct JellyfinDetailReadStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .leafControlFont(16, weight: 800)
            .foregroundStyle(Leaf.ink)
            .padding(.horizontal, 16).padding(.vertical, 6)
            .background(Leaf.ochre.opacity(configuration.isPressed ? 0.8 : 1),
                        in: RoundedRectangle(cornerRadius: 12))
            .opacity(isEnabled ? 1 : 0.5)
    }
}

struct JellyfinDetailSecondaryStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .leafControlFont(16, weight: 700)
            .lineLimit(1)
            .foregroundStyle(Leaf.goldText)
            .frame(maxWidth: .infinity, minHeight: 36)
            .padding(.horizontal, 12).padding(.vertical, 6)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Leaf.secondaryText.opacity(0.5), lineWidth: 1))
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.5)
    }
}

/// Loads the cover once, at the largest size the layout shows it.
struct JellyfinDetailHero<Status: View, Actions: View>: View {
    @Environment(\.displayScale) private var displayScale
    private var coverPixels: Int { CoverResolution.pixels(width: JellyfinDetailSummaryLayout.wideCover, scale: displayScale) }
    let item: JellyfinBook
    let details: JellyfinItemDetails?
    let client: JellyfinClient?
    let profileID: String
    let localURL: URL?
    @ViewBuilder let status: Status
    @ViewBuilder let actions: Actions
    @State private var cover: UIImage?
    var body: some View {
        JellyfinDetailSummary(item: item, details: details, cover: cover) { status } actions: { actions }
        .task(id: [profileID, item.id, item.imageTags?["Primary"] ?? "", localURL?.path ?? "", String(coverPixels)]) {
            cover = nil
            var image: UIImage?
            if let localURL { image = await CoverLoader.load(for: localURL, maxPixel: coverPixels).cover }
            if image == nil, let client, let data = try? await client.cover(item, maxWidth: coverPixels) {
                image = await Task.detached(priority: .utility) {
                    JellyfinBookRow.thumbnail(data, maxPixel: coverPixels)
                }.value
            }
            guard !Task.isCancelled else { return }
            cover = image
        }
    }
}

enum JellyfinDetailSummaryLayout {
    static let compactCover: CGFloat = 128
    static let wideCover: CGFloat = 200
}

/// Cover, title and progress side by side. Where there is room, Read joins them beside the cover;
/// otherwise it runs full width below.
struct JellyfinDetailSummary<Status: View, Actions: View>: View {
    let item: JellyfinBook
    let details: JellyfinItemDetails?
    let cover: UIImage?
    @ViewBuilder let status: Status
    @ViewBuilder let actions: Actions
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 16) {
                artwork(JellyfinDetailSummaryLayout.wideCover)
                heading(size: 24)
                status
                actions
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            ViewThatFits(in: .horizontal) {
                wide
                compact
            }
        }
    }

    private var wide: some View {
        HStack(spacing: 24) {
            artwork(JellyfinDetailSummaryLayout.wideCover)
            VStack(alignment: .leading, spacing: 12) {
                heading(size: 30)
                status
                actions.frame(maxWidth: 420, alignment: .leading)
            }
            // A fixed ideal width, so a long title wraps instead of forcing the compact layout.
            .frame(minWidth: 340, idealWidth: 340, maxWidth: .infinity, alignment: .leading)
        }
    }

    private var compact: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 16) {
                artwork(JellyfinDetailSummaryLayout.compactCover)
                VStack(alignment: .leading, spacing: 12) {
                    heading(size: 24)
                    status
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            actions
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func artwork(_ width: CGFloat) -> some View {
        Group {
            if let cover {
                Image(uiImage: cover).resizable().scaledToFit()
            } else {
                GeneratedCover(title: item.name, columns: 2).aspectRatio(0.7, contentMode: .fit)
            }
        }
        .frame(width: width)
        .clipShape(RoundedRectangle(cornerRadius: 4))
        .shadow(color: .black.opacity(0.25), radius: 4, y: 3)
        .accessibilityHidden(true)
    }

    private var facts: String {
        var parts: [String] = []
        if let series = details?.item.seriesName ?? item.seriesName, !series.isEmpty { parts.append(series) }
        if let number = item.indexNumber, number.isFinite { parts.append(String(localized: "Issue \(number.formatted())")) }
        if let year = details?.item.productionYear { parts.append(String(year.intValue)) }
        return parts.joined(separator: " · ")
    }

    private func heading(size: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(verbatim: item.name)
                .font(.custom("SchibstedGrotesk-ExtraBold", size: size, relativeTo: .title))
                .accessibilityAddTraits(.isHeader)
            if !facts.isEmpty {
                Text(verbatim: facts).leafControlFont(14, weight: 500).foregroundStyle(Leaf.secondaryText)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// Names side by side, wrapping onto new lines.
private struct JellyfinFlowLayout: Layout {
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(subviews, width: proposal.width ?? .infinity).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let frames = arrange(subviews, width: bounds.width).frames
        for (subview, frame) in zip(subviews, frames) {
            subview.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                anchor: .topLeading, proposal: ProposedViewSize(frame.size))
        }
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> (size: CGSize, frames: [CGRect]) {
        var frames: [CGRect] = []
        var x: CGFloat = 0, y: CGFloat = 0, rowHeight: CGFloat = 0, widest: CGFloat = 0
        for subview in subviews {
            let proposed: CGFloat? = width.isFinite ? width : nil
            let size = subview.sizeThatFits(ProposedViewSize(width: proposed, height: nil))
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            widest = max(widest, x + size.width)
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
        return (CGSize(width: widest, height: y + rowHeight), frames)
    }
}

struct JellyfinSyncConflictView: View {
    let conflict: JellyfinSync.Conflict
    let choose: (Bool) -> Void
    let deferChoice: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Choose a reading position").font(.headline)
            VStack(alignment: .leading, spacing: 4) {
                Text("This device: page \(min(conflict.local?.page ?? 0, max(0, (conflict.local?.total ?? 1) - 1)) + 1)")
                if conflict.local?.isCompleted == true { Text("Finished") } else { Text("Not finished") }
            }
            .accessibilityElement(children: .combine)
            VStack(alignment: .leading, spacing: 4) {
                Text("Jellyfin: page \((conflict.remote.positionTicks ?? 0) / JellyfinProgress.shared.pageToTicks(pageIndex: 1) + 1)")
                if conflict.remote.played == true { Text("Finished") } else { Text("Not finished") }
            }
            .accessibilityElement(children: .combine)
            Button("Use this device’s position") { choose(true) }
                .frame(minHeight: 44)
            Button("Use Jellyfin’s position") { choose(false) }
                .frame(minHeight: 44)
            Button("Keep both for now", action: deferChoice)
                .frame(minHeight: 44)
        }
        .buttonStyle(.borderless)
        .fixedSize(horizontal: false, vertical: true)
    }
}
