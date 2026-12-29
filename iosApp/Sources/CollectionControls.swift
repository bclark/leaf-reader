import SwiftUI

/// Shared pieces of the series and reading list screens: a header that carries progress, a quiet
/// line that only appears while a filter is on, and the sheets their floating bar opens.
enum CollectionLayout {
    static let margin: CGFloat = 16
    static let gutter: CGFloat = 12
    static let sectionSpacing: CGFloat = 16

    /// Phones cap the library's column setting so covers stay legible; wider screens follow it.
    static func columns(_ preferred: Int, width: CGFloat) -> Int {
        let limit = width >= 600 ? 6 : (width >= 380 ? 3 : 2)
        return max(2, min(preferred, limit))
    }
}

struct CollectionHeader<Trailing: View>: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    let title: String
    let subtitle: String?
    let onBack: () -> Void
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 4) {
            Button(action: onBack) {
                Image(systemName: "chevron.left")
                    .font(.system(size: 18, weight: .bold))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Back")

            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.custom("SchibstedGrotesk-ExtraBold", size: 18, relativeTo: .headline))
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                    .accessibilityAddTraits(.isHeader)
                if let subtitle {
                    Text(subtitle)
                        .leafControlFont(13, weight: 500)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                        .accessibilityIdentifier("collection.summary")
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            trailing()
        }
        .foregroundColor(Leaf.paperWhite)
        .padding(.leading, 4)
        .padding(.trailing, 16)
        .padding(.vertical, 8)
        .background(Leaf.leafPrimary.ignoresSafeArea(edges: .top))
    }
}

extension CollectionHeader where Trailing == EmptyView {
    init(title: String, subtitle: String?, onBack: @escaping () -> Void) {
        self.init(title: title, subtitle: subtitle, onBack: onBack, trailing: { EmptyView() })
    }
}

extension View {
    /// Keeps the edge swipe back on pushed screens that draw their own header.
    func keepsSwipeBack() -> some View {
        background(SwipeBackKeeper().frame(width: 0, height: 0).accessibilityHidden(true))
    }
}

/// UIKit turns the edge swipe off with the navigation bar. This turns it back on while its
/// screen is showing, then hands the gesture back.
private struct SwipeBackKeeper: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> Controller { Controller() }
    func updateUIViewController(_ controller: Controller, context: Context) {}

    final class Controller: UIViewController, UIGestureRecognizerDelegate {
        private weak var previousDelegate: UIGestureRecognizerDelegate?
        private weak var gesture: UIGestureRecognizer?

        override func viewWillAppear(_ animated: Bool) {
            super.viewWillAppear(animated)
            guard gesture == nil, let pop = navigationController?.interactivePopGestureRecognizer else { return }
            previousDelegate = pop.delegate
            pop.delegate = self
            gesture = pop
        }

        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            if let gesture, gesture.delegate === self { gesture.delegate = previousDelegate }
            gesture = nil
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let navigation = navigationController else { return false }
            return navigation.viewControllers.count > 1 && navigation.transitionCoordinator == nil
        }
    }
}

struct CollectionFilterRow: View {
    let text: String
    var identifier = "collection.showAll"
    let onClear: () -> Void

    var body: some View {
        LeafAdaptiveControls(spacing: 8, fillsWidth: true) {
            Text(text)
                .leafControlFont(14, weight: 500)
                .foregroundColor(Leaf.secondaryText)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: onClear) {
                Text("Show all")
                    .leafControlFont(14, weight: 700)
                    .foregroundColor(Leaf.goldText)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(identifier)
        }
    }
}

/// Reorder and remove in one place, so covers carry no buttons. Nothing is saved until Done.
struct ReadingListOrderSheet: View {
    @EnvironmentObject private var settings: LeafSettings
    let linkedFiles: LinkedFilesStore?
    let onCancel: () -> Void
    let onDone: ([String]) -> Void
    @State private var draft: [ReadingListMember]

    init(members: [ReadingListMember], linkedFiles: LinkedFilesStore?,
         onCancel: @escaping () -> Void, onDone: @escaping ([String]) -> Void) {
        self.linkedFiles = linkedFiles
        self.onCancel = onCancel
        self.onDone = onDone
        _draft = State(initialValue: members)
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(draft) { member in
                        row(member)
                    }
                    .onMove { draft.move(fromOffsets: $0, toOffset: $1) }
                    .onDelete { draft.remove(atOffsets: $0) }
                } footer: {
                    Text("Removed comics stay in your library.")
                }
                .listRowBackground(settings.groundSoft)
            }
            .scrollContentBackground(.hidden)
            .background(settings.ground)
            .environment(\.editMode, .constant(.active))
            .navigationTitle("Edit order")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", action: onCancel).foregroundColor(Leaf.goldText)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { onDone(draft.map(\.id)) }.foregroundColor(Leaf.goldText)
                }
            }
        }
    }

    private func row(_ member: ReadingListMember) -> some View {
        HStack(spacing: 12) {
            CollectionThumb(url: member.url, linked: member.linked, linkedFiles: linkedFiles)
            Text(member.title)
                .leafControlFont(14, weight: 700)
                .foregroundColor(Leaf.text)
                .lineLimit(2)
        }
        .accessibilityIdentifier("readingList.order." + member.id)
    }
}

/// Pick comics to detach from a series.
struct RemoveFromSeriesSheet: View {
    @EnvironmentObject private var settings: LeafSettings
    let comics: [URL]
    let linkedFiles: LinkedFilesStore?
    let title: (URL) -> String
    let onCancel: () -> Void
    let onRemove: ([URL]) -> Void
    @State private var selected: Set<URL> = []

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(comics, id: \.self) { url in
                        row(url)
                    }
                } footer: {
                    Text("Removed comics stay in your library.")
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
                    Button("Remove (\(selected.count))", role: .destructive) {
                        onRemove(comics.filter { selected.contains($0) })
                    }
                    .disabled(selected.isEmpty)
                }
            }
        }
    }

    private func row(_ url: URL) -> some View {
        let isSelected = selected.contains(url)
        return Button {
            if isSelected { selected.remove(url) } else { selected.insert(url) }
        } label: {
            HStack(spacing: 12) {
                CollectionThumb(url: url, linked: linkedFiles?.comic(for: url), linkedFiles: linkedFiles)
                Text(title(url))
                    .leafControlFont(14, weight: 700)
                    .foregroundColor(Leaf.text)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 18))
                    .foregroundColor(isSelected ? Leaf.goldText : Leaf.secondaryText)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(isSelected ? Text("Selected") : Text("Not selected"))
    }
}

private struct CollectionThumb: View {
    let url: URL?
    let linked: LinkedComic?
    let linkedFiles: LinkedFilesStore?

    var body: some View {
        Group {
            if let linked, let linkedFiles {
                LinkedCoverThumb(comic: linked, store: linkedFiles)
            } else if let url {
                SmallCoverThumb(url: url)
            } else {
                Image(systemName: "book.closed")
                    .foregroundColor(Leaf.secondaryText)
                    .frame(width: 36, height: 50)
            }
        }
        .accessibilityHidden(true)
    }
}
