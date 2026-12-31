import SwiftUI

/// View selection and the unread predicate are independent for the entire Library journey.
struct LibraryBrowseState {
    enum ViewMode: String, CaseIterable, Identifiable {
        case series, lists, all, offline
        var id: String { rawValue }
        var title: LocalizedStringKey {
            switch self {
            case .all: return "All"
            case .series: return "Series"
            case .lists: return "Lists"
            case .offline: return "Offline"
            }
        }
        var icon: String {
            switch self {
            case .all: return "book"
            case .series: return "square.stack"
            case .lists: return "list.bullet"
            case .offline: return "square.and.arrow.down"
            }
        }
        var filter: LibraryFilter {
            switch self {
            case .all, .offline: return .all
            case .series: return .series
            case .lists: return .readingLists
            }
        }
    }

    var view: ViewMode = .series
    var unreadOnly = false
    private var viewBeforeRecentlyAdded: ViewMode?
    var recentlyAdded: Bool { viewBeforeRecentlyAdded != nil }
    private(set) var hasChosenView = false
    private var handledLaunchFailure = false

    mutating func select(_ view: ViewMode) {
        self.view = view
        viewBeforeRecentlyAdded = nil
        hasChosenView = true
    }

    mutating func toggleRecentlyAdded() {
        if let previous = viewBeforeRecentlyAdded {
            select(previous)
        } else {
            let previous = view
            select(.all)
            viewBeforeRecentlyAdded = previous
        }
    }

    /// Opens the newest comics, where a finished delivery is on top.
    mutating func showDelivered() {
        unreadOnly = false
        if !recentlyAdded { toggleRecentlyAdded() }
    }

    mutating func handleUnreachableLaunch() {
        guard !handledLaunchFailure else { return }
        handledLaunchFailure = true
        if !hasChosenView { view = .offline }
    }

    mutating func finishLaunchCheck() {
        handledLaunchFailure = true
    }

    @MainActor
    static func readableCopies(_ urls: [URL]) async throws -> Set<URL> {
        var readable: Set<URL> = []
        for url in urls {
            try Task.checkCancellation()
            let result = await CoverLoader.load(for: url)
            try Task.checkCancellation()
            if result.pageCount > 0, result.cover != nil { readable.insert(url) }
        }
        return readable
    }

    static func includes(completed: Bool?, unreadOnly: Bool) -> Bool {
        !unreadOnly || completed == false
    }

    static func matches(_ query: String, values: [String]) -> Bool {
        let query = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return query.isEmpty || values.contains { $0.localizedCaseInsensitiveContains(query) }
    }
}

struct UnreadFilterButton: View {
    @Binding var isOn: Bool

    var body: some View {
        Button { isOn.toggle() } label: {
            Image(systemName: "book.closed")
                .overlay(alignment: .topTrailing) {
                    Circle().fill(isOn ? Leaf.ink : Leaf.text)
                        .frame(width: 6, height: 6).offset(x: 4, y: -3)
                }
                .font(.system(size: 18, weight: .semibold))
                .foregroundColor(isOn ? Leaf.ink : Leaf.text)
                .frame(minWidth: 44, minHeight: 44)
                .background(isOn ? Leaf.ochre : Color.clear, in: RoundedRectangle(cornerRadius: 10))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Unread only")
        .accessibilityValue(isOn ? Text("On") : Text("Off"))
        .accessibilityAddTraits(isOn ? .isSelected : [])
        .accessibilityIdentifier("library.unread")
    }
}

/// iOS 16 scroll restoration uses stable content identities, independently of view/filter state.
struct LibraryScrollPositions: PreferenceKey {
    static var defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) {
        value.merge(nextValue(), uniquingKeysWith: { _, last in last })
    }
}

extension View {
    func libraryScrollAnchor(_ id: String) -> some View {
        self.id(id).background(GeometryReader { geometry in
            Color.clear.preference(key: LibraryScrollPositions.self,
                value: [id: geometry.frame(in: .named("library.scroll"))])
        })
    }
}

/// First-run library with no comics and no Jellyfin connection.
struct EmptyLibraryView: View {
    @Environment(\.colorScheme) private var colorScheme
    let importing: Bool
    let add: () -> Void
    let connect: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            VStack(alignment: .leading, spacing: 10) {
                Image("LeafMark")
                    .renderingMode(.template)
                    .resizable()
                    .foregroundStyle(Color(hex: colorScheme == .dark ? 0xF4F0E6 : 0x193B2C))
                    .frame(width: 72, height: 72)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .accessibilityHidden(true)
                Text("Your comics, your way")
                    .font(.custom("SchibstedGrotesk-ExtraBold", size: 30, relativeTo: .title))
                    .foregroundColor(Leaf.text)
                    .padding(.top, 8)
                    .accessibilityAddTraits(.isHeader)
                Text("Connect your Jellyfin library, or read files stored on this device. You can connect later from Add Comics.")
                    .leafControlFont(17, weight: 400)
                    .foregroundColor(Leaf.secondaryText)
            }
            VStack(spacing: 12) {
                Button { if !importing { add() } } label: {
                    HStack(spacing: 10) {
                        if importing {
                            ProgressView().tint(Leaf.ink)
                        } else {
                            Image(systemName: "plus").font(.system(size: 17, weight: .bold))
                        }
                        Text("Add comics").leafControlFont(17, weight: 700)
                    }
                    .foregroundColor(Leaf.ink)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Leaf.ochre, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .disabled(importing)
                .accessibilityIdentifier("library.empty.add")
                Button(action: connect) {
                    HStack(spacing: 10) {
                        Image(systemName: "server.rack").font(.system(size: 17, weight: .semibold))
                        Text("Connect Jellyfin").leafControlFont(17, weight: 700)
                    }
                    .foregroundColor(Leaf.paperWhite)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(colorScheme == .dark ? Leaf.leafSecondary : Leaf.leafPrimary,
                        in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .accessibilityIdentifier("library.empty.connect")
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 24)
        .padding(.vertical, 40)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
