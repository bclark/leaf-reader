import SwiftUI
import LeafShared

/// App appearance is independent of the Home Screen icon choice.
enum AppTheme: String, CaseIterable, Identifiable {
    case system, light, dark
    var id: String { rawValue }
    var title: LocalizedStringKey {
        switch self {
        case .system: return "System"
        case .light: return "Light"
        case .dark: return "Dark"
        }
    }

}

/// App-wide UI settings, persisted in UserDefaults.
final class LeafSettings: ObservableObject {
    @Published var theme: AppTheme {
        didSet { defaults.set(theme.rawValue, forKey: "leaf.appTheme") }
    }

    private static let amoledKey = "leaf.amoledTheme"
    private static let pageSlideKey = "leaf.pageSlideEnabled"
    private static let pageFitModeKey = "leaf.pageFitMode"
    private static let portraitSpreadKey = "leaf.portraitSpread"
    private static let landscapeSpreadKey = "leaf.landscapeSpread"
    private static let libraryColumnsKey = "leaf.libraryColumns"
    private static let legacyAmoledKey = "chika.amoledTheme"
    private static let legacyPageSlideKey = "chika.pageSlideEnabled"
    private static let legacyLibraryColumnsKey = "chika.libraryColumns"
    private let defaults: UserDefaults

    @Published var amoled: Bool {
        didSet { defaults.set(amoled, forKey: Self.amoledKey) }
    }

    /// When true, reading mode is Page Flip (full page slide); when false, Panel by Panel (guided reading).
    @Published var pageSlideEnabled: Bool {
        didSet { defaults.set(pageSlideEnabled, forKey: Self.pageSlideKey) }
    }

    /// Preferred whole-page framing: fit-to-page (contain, default) or fit-to-width.
    @Published var pageFitMode: PageFitMode {
        didSet { defaults.set(pageFitMode == .fitWidth ? "FIT_WIDTH" : "FIT_PAGE", forKey: Self.pageFitModeKey) }
    }

    /// Independent portrait two-page spread choice.
    @Published var portraitSpread: Bool {
        didSet { defaults.set(portraitSpread, forKey: Self.portraitSpreadKey) }
    }

    /// Two-page spread choice for landscape orientation.
    @Published var landscapeSpread: Bool {
        didSet { defaults.set(landscapeSpread, forKey: Self.landscapeSpreadKey) }
    }

    /// Number of comic cover columns on the library screen (2, 3, 4, 6).
    @Published var libraryColumns: Int {
        didSet { defaults.set(libraryColumns, forKey: Self.libraryColumnsKey) }
    }

    @Published var libraryShowTitles: Bool {
        didSet { defaults.set(libraryShowTitles, forKey: "leaf.libraryShowTitles") }
    }
    @Published var libraryShowDetails: Bool {
        didSet { defaults.set(libraryShowDetails, forKey: "leaf.libraryShowDetails") }
    }
    @Published var libraryShowReadingIndicators: Bool {
        didSet { defaults.set(libraryShowReadingIndicators, forKey: "leaf.libraryShowReadingIndicators") }
    }

    @Published private(set) var jellyfinShelfRevision = 0

    private func shelfKey(_ connection: JellyfinConnection) -> String {
        "leaf.jellyfin.shelf." + [connection.baseURL.absoluteString, connection.serverID, connection.userID]
            .map { "\($0.count):\($0)" }.joined()
    }

    func onlyAddedJellyfin(_ connection: JellyfinConnection?) -> Bool {
        guard let connection else { return false }
        return defaults.bool(forKey: shelfKey(connection) + ".onlyAdded")
    }

    func setOnlyAddedJellyfin(_ value: Bool, connection: JellyfinConnection) {
        defaults.set(value, forKey: shelfKey(connection) + ".onlyAdded")
        jellyfinShelfRevision += 1
    }

    func jellyfinShelf(_ connection: JellyfinConnection?) -> [JellyfinShelfEntry] {
        guard let connection, let data = defaults.data(forKey: shelfKey(connection)),
              let entries = try? JSONDecoder().decode([JellyfinShelfEntry].self, from: data) else { return [] }
        return entries
    }

    func toggleJellyfinShelf(_ entry: JellyfinShelfEntry, connection: JellyfinConnection) {
        guard entry.book.supported else { return }
        var entries = jellyfinShelf(connection)
        if entries.contains(where: { $0.id == entry.id }) { entries.removeAll { $0.id == entry.id } }
        else { entries.append(JellyfinShelfEntry(book: entry.book.withoutServerPath,
            libraryID: entry.libraryID, folderName: entry.folderName)) }
        saveJellyfinShelf(entries, connection: connection)
    }

    func removeJellyfinShelf(_ ids: Set<String>, connection: JellyfinConnection) {
        saveJellyfinShelf(jellyfinShelf(connection).filter { !ids.contains($0.id) }, connection: connection)
    }

    private func saveJellyfinShelf(_ entries: [JellyfinShelfEntry], connection: JellyfinConnection) {
        guard let data = try? JSONEncoder().encode(entries) else { return }
        defaults.set(data, forKey: shelfKey(connection))
        jellyfinShelfRevision += 1
    }

    @MainActor func jellyfinShelfGroups(_ connection: JellyfinConnection?, entries: [JellyfinShelfEntry]? = nil) -> [JellyfinCatalogueModel.Group] {
        guard let connection else { return [] }
        // Explicit types keep this cheap to type-check on older Swift toolchains (LEAF-45).
        let byLibrary: [String: [JellyfinShelfEntry]] = Dictionary(grouping: entries ?? jellyfinShelf(connection), by: \.libraryID)
        let groups: [JellyfinCatalogueModel.Group] = byLibrary.flatMap {
            (libraryID: String, entries: [JellyfinShelfEntry]) -> [JellyfinCatalogueModel.Group] in
            let pairs: [(String, String)] = entries.compactMap { (entry: JellyfinShelfEntry) -> (String, String)? in
                guard let id = entry.book.parentId, id != libraryID, let name = entry.folderName else { return nil }
                return (id, name)
            }
            let folders: [String: String] = Dictionary(pairs, uniquingKeysWith: { (first: String, _: String) -> String in first })
            let books: [JellyfinBook] = entries.map(\.book)
            return JellyfinCatalogueModel.groupBooks(books, connection: connection,
                libraryID: libraryID, folders: folders)
        }
        return groups.sorted { (lhs: JellyfinCatalogueModel.Group, rhs: JellyfinCatalogueModel.Group) -> Bool in
            lhs.name.localizedStandardCompare(rhs.name) == .orderedAscending
        }
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        libraryShowTitles = defaults.object(forKey: "leaf.libraryShowTitles") as? Bool ?? true
        libraryShowDetails = defaults.object(forKey: "leaf.libraryShowDetails") as? Bool ?? false
        libraryShowReadingIndicators = defaults.object(forKey: "leaf.libraryShowReadingIndicators") as? Bool ?? true
        let savedTheme = defaults.string(forKey: "leaf.appTheme").flatMap(AppTheme.init(rawValue:))
        let oldAmoled = defaults.object(forKey: Self.amoledKey) != nil
            ? defaults.bool(forKey: Self.amoledKey) : defaults.bool(forKey: Self.legacyAmoledKey)
        theme = savedTheme ?? (oldAmoled ? .dark : .system)
        // Persist even System on first launch, so later AMOLED changes never rerun migration.
        defaults.set((savedTheme ?? (oldAmoled ? .dark : .system)).rawValue, forKey: "leaf.appTheme")
        if defaults.object(forKey: Self.amoledKey) != nil {
            amoled = defaults.bool(forKey: Self.amoledKey)
        } else {
            amoled = defaults.bool(forKey: Self.legacyAmoledKey)
        }

        // Default pageSlideEnabled to true if not set yet (matching Android's default)
        if defaults.object(forKey: Self.pageSlideKey) != nil {
            pageSlideEnabled = defaults.bool(forKey: Self.pageSlideKey)
        } else if defaults.object(forKey: Self.legacyPageSlideKey) != nil {
            pageSlideEnabled = defaults.bool(forKey: Self.legacyPageSlideKey)
        } else {
            pageSlideEnabled = true
        }

        if let fitStr = defaults.string(forKey: Self.pageFitModeKey), fitStr == "FIT_WIDTH" {
            pageFitMode = .fitWidth
        } else {
            pageFitMode = .fitPage
        }

        portraitSpread = defaults.bool(forKey: Self.portraitSpreadKey)
        landscapeSpread = defaults.bool(forKey: Self.landscapeSpreadKey)

        if defaults.object(forKey: Self.libraryColumnsKey) != nil {
            let cols = defaults.integer(forKey: Self.libraryColumnsKey)
            libraryColumns = cols > 0 ? cols : 2
        } else if defaults.object(forKey: Self.legacyLibraryColumnsKey) != nil {
            let cols = defaults.integer(forKey: Self.legacyLibraryColumnsKey)
            libraryColumns = cols > 0 ? cols : 2
        } else {
            // Adaptive default: wide displays (Duo / iPad / landscape) look best with 3 or 4 columns
            let screen = UIScreen.main.bounds
            let isWide = max(screen.width, screen.height) >= 800 || min(screen.width, screen.height) >= 600
            libraryColumns = isWide ? 4 : 2
        }
    }

    /// Full-screen ground: true black in AMOLED, brand ink otherwise.
    var ground: Color { Leaf.adaptive(light: 0xFAFAF7, dark: amoled ? 0x000000 : 0x14191C) }

    /// Soft raised surface (rows, chips): near-black in AMOLED, brand ink-soft otherwise.
    var groundSoft: Color { Leaf.adaptive(light: 0xEAEDE5, dark: amoled ? 0x101010 : 0x1E2529) }
}
