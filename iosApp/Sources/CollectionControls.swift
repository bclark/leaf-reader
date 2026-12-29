import SwiftUI

/// Shared controls for the series and reading list screens: a header that carries progress and one
/// options menu, a single gold action, and a quiet line that only appears while a filter is on.
enum CollectionLayout {
    static let margin: CGFloat = 16
    static let gutter: CGFloat = 12
    static let sectionSpacing: CGFloat = 16
    static let controlHeight: CGFloat = 48
    static let controlRadius: CGFloat = 12
}

struct CollectionHeader<Options: View>: View {
    let title: String
    let subtitle: String
    let optionsLabel: LocalizedStringKey
    let onBack: () -> Void
    @ViewBuilder let options: () -> Options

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
                    .lineLimit(1)
                    .accessibilityAddTraits(.isHeader)
                Text(subtitle)
                    .leafControlFont(13, weight: 500)
                    .lineLimit(1)
                    .accessibilityIdentifier("collection.summary")
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Menu(content: options) {
                Image(systemName: "ellipsis")
                    .font(.system(size: 18, weight: .bold))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel(Text(optionsLabel))
            .accessibilityIdentifier("collection.options")
        }
        .foregroundColor(Leaf.paperWhite)
        .tint(Leaf.paperWhite)
        .padding(.horizontal, 4)
        .padding(.vertical, 8)
        .background(Leaf.leafPrimary.ignoresSafeArea(edges: .top))
    }
}

/// The one gold button on a collection screen.
struct CollectionPrimaryButton: View {
    @Environment(\.isEnabled) private var isEnabled
    let title: String
    let systemImage: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: systemImage)
                    .font(.system(size: 14, weight: .bold))
                    .accessibilityHidden(true)
                Text(title)
                    .leafControlFont(16, weight: 700)
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
            }
            .foregroundColor(Leaf.ink)
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, minHeight: CollectionLayout.controlHeight)
            .background(Leaf.ochre, in: RoundedRectangle(cornerRadius: CollectionLayout.controlRadius, style: .continuous))
        }
        .buttonStyle(.plain)
        .opacity(isEnabled ? 1 : 0.45)
        .accessibilityIdentifier("collection.primary")
    }
}

struct CollectionFilterRow: View {
    let text: String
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
            .accessibilityIdentifier("collection.showAll")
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
                    .lineLimit(2)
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
