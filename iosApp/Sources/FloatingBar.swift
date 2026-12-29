import SwiftUI

/// The floating pill at the bottom of the library (its tabs) and of series and reading lists
/// (their actions). It fills a phone's width and stays a centered 460pt pill on wider screens.
enum FloatingBarLayout {
    static let maxWidth: CGFloat = 460
    static let itemHeight: CGFloat = 54
    /// Measured from the bottom of the screen, like the system tab bar.
    static let bottomInset: CGFloat = 24
    /// Room under scrolling content so its last row clears the bar.
    static let clearance: CGFloat = 96
}

private struct FloatingBarSurface: ViewModifier {
    @EnvironmentObject private var settings: LeafSettings
    @Environment(\.colorScheme) private var colorScheme

    private var fill: Color { colorScheme == .dark ? settings.groundSoft : settings.ground }

    func body(content: Content) -> some View {
        content
            .padding(4)
            .background(fill.opacity(0.86), in: Capsule())
            .background(.ultraThinMaterial, in: Capsule())
            .overlay(Capsule().stroke(Leaf.text.opacity(0.14), lineWidth: 1))
            .shadow(color: .black.opacity(0.22), radius: 12, y: 8)
            .frame(maxWidth: FloatingBarLayout.maxWidth)
            .padding(.horizontal, CollectionLayout.margin)
            // Five labels share one row, so they stop growing here. Larger sizes get the
            // system's large content viewer on touch and hold, as with a system tab bar.
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }
}

extension View {
    /// Pins a floating bar over scrolling content. The keyboard covers the bar instead of lifting it.
    func floatingBar<Bar: View>(isPresented: Bool = true, @ViewBuilder _ bar: () -> Bar) -> some View {
        let bar = bar()
        return overlay {
            if isPresented {
                VStack(spacing: 0) {
                    Spacer(minLength: 0)
                    bar.modifier(FloatingBarSurface())
                }
                .padding(.bottom, FloatingBarLayout.bottomInset)
                .ignoresSafeArea(.all, edges: .bottom)
            }
        }
    }
}

struct FloatingBarLabel: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.isEnabled) private var isEnabled
    let title: LocalizedStringKey
    let systemImage: String
    var selected = false

    private var selectedFill: Color { colorScheme == .dark ? Leaf.leafSecondary : Leaf.leafPrimary }

    var body: some View {
        VStack(spacing: 1) {
            Image(systemName: systemImage)
                .font(.system(size: 20, weight: .medium))
                .frame(height: 25)
                .accessibilityHidden(true) // A checkmark symbol can otherwise announce the action as selected.
            Text(title)
                .leafControlFont(12, weight: selected ? 700 : 600)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .foregroundColor(selected ? Leaf.paperWhite : Leaf.text)
        .padding(.horizontal, 2)
        .frame(maxWidth: .infinity, minHeight: FloatingBarLayout.itemHeight)
        .background(selected ? selectedFill : Color.clear, in: Capsule())
        .contentShape(Capsule())
        .opacity(isEnabled ? 1 : 0.45)
        .accessibilityShowsLargeContentViewer { Label(title, systemImage: systemImage) }
    }
}

struct FloatingBarButton: View {
    let title: LocalizedStringKey
    /// The full action name, for VoiceOver and Voice Control.
    let name: LocalizedStringKey
    let systemImage: String
    var selected = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            FloatingBarLabel(title: title, systemImage: systemImage, selected: selected)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(name))
        .accessibilityInputLabels([Text(title), Text(name)])
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Series, Lists, All and Offline.
struct LibraryTabBar: View {
    @Binding var selection: LibraryBrowseState.ViewMode

    var body: some View {
        HStack(spacing: 0) {
            ForEach(LibraryBrowseState.ViewMode.allCases) { view in
                FloatingBarButton(title: view.title, name: view.title, systemImage: view.icon,
                    selected: selection == view) { selection = view }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isTabBar)
        .accessibilityLabel(Text("Library view"))
        .accessibilityIdentifier("library.views")
    }
}

/// Every action for a series or reading list, with play in the middle. The last slot differs:
/// Remove for a series, a More menu for a reading list.
struct CollectionDock<Trailing: View>: View {
    @Binding var unreadOnly: Bool
    let isEmpty: Bool
    let allRead: Bool
    var canMarkAll = true
    let playName: String
    var canPlay = true
    let markAll: () -> Void
    let play: () -> Void
    let add: () -> Void
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 0) {
            if !isEmpty {
                readingActions
                FloatingBarPlayButton(name: playName, isEnabled: canPlay, action: play)
            }
            FloatingBarButton(title: "Add", name: "Add comics", systemImage: "plus", action: add)
                .accessibilityIdentifier("collection.add")
            trailing()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("collection.actions")
    }

    @ViewBuilder private var readingActions: some View {
        FloatingBarButton(title: "Unread", name: "Unread only", systemImage: "book.closed",
            selected: unreadOnly) { unreadOnly.toggle() }
            .accessibilityIdentifier("collection.unread")
        FloatingBarButton(title: allRead ? "Unread all" : "Read all",
            name: allRead ? "Mark all as unread" : "Mark all as read",
            systemImage: allRead ? "arrow.uturn.backward" : "checkmark.circle.fill", action: markAll)
            .disabled(!canMarkAll)
            .accessibilityIdentifier("collection.markAll")
    }
}

/// The round play button in the middle of a floating bar. While a comic downloads it shows a
/// spinner, and its action cancels.
struct FloatingBarPlayButton: View {
    let name: String
    var isEnabled = true
    var isBusy = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            symbol
                .frame(width: 60, height: 60)
                .background(Leaf.ochre, in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .opacity(isEnabled ? 1 : 0.45)
        .disabled(!isEnabled)
        .padding(.horizontal, 6)
        .accessibilityLabel(Text(verbatim: name))
        .accessibilityShowsLargeContentViewer { Label(name, systemImage: isBusy ? "xmark" : "play.fill") }
        .accessibilityIdentifier("collection.primary")
    }

    @ViewBuilder private var symbol: some View {
        if isBusy {
            ProgressView().tint(Leaf.ink)
        } else {
            Image(systemName: "play.fill")
                .font(.system(size: 22, weight: .bold))
                .foregroundColor(Leaf.ink)
                .offset(x: 2)
        }
    }
}

/// A change that can be taken back for a few seconds. For Read all, Undo puts back each comic's
/// exact page and read state.
struct MarkAllUndo: Identifiable {
    let id = UUID()
    let message: String
    private let putBack: () -> Void

    init(message: String, restore: @escaping () -> Void) {
        self.message = message
        putBack = restore
    }

    init(urls: [URL], read: Bool) {
        let saved = ReadingProgress.snapshot(urls)
        self.init(message: read ? String(localized: "Marked all as read") : String(localized: "Marked all as unread")) {
            ReadingProgress.restore(saved, for: urls)
        }
    }

    func restore() { putBack() }
}

private struct MarkAllUndoToast: ViewModifier {
    @Binding var undo: MarkAllUndo?
    let onRestored: () -> Void
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .overlay(alignment: .top) {
                if let undo { toast(undo) }
            }
            .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: undo?.id)
            .task(id: undo?.id) {
                guard let current = undo else { return }
                if voiceOver { AccessibilityNotification.Announcement(current.message).post() }
                try? await Task.sleep(for: .seconds(voiceOver ? 20 : 5))
                guard !Task.isCancelled, undo?.id == current.id else { return }
                undo = nil
            }
    }

    private func toast(_ current: MarkAllUndo) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).accessibilityHidden(true)
            Text(verbatim: current.message).leafControlFont(13, weight: 600)
            Button {
                current.restore()
                undo = nil
                onRestored()
            } label: {
                Text("Undo").leafControlFont(13, weight: 800).underline()
                    .padding(.horizontal, 10)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("collection.undo")
        }
        .foregroundColor(Leaf.ink)
        .padding(.leading, 16)
        .padding(.trailing, 6)
        .background(Leaf.ochre, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .shadow(color: .black.opacity(0.3), radius: 7, y: 4)
        .frame(maxWidth: 340)
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .transition(.move(edge: .top).combined(with: .opacity))
    }
}

extension View {
    func markAllUndoToast(_ undo: Binding<MarkAllUndo?>, onRestored: @escaping () -> Void) -> some View {
        modifier(MarkAllUndoToast(undo: undo, onRestored: onRestored))
    }
}
