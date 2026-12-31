import SwiftUI

/// One batch of comics on its way into the library.
struct Delivery: Equatable {
    let total: Int
    /// 1-based place of the current comic in the batch.
    var number = 1
    var title: String?
    /// Progress of the current comic alone. Nil while it is unknown.
    var fraction: Double?
    /// Size and speed on the way; after a single failure, what went wrong.
    var detail: String?
    var delivered = 0
    var failed: [String] = []
    var landed = false

    init(total: Int, detail: String? = nil) {
        self.total = total
        self.detail = detail
    }

    var lost: Bool { landed && !failed.isEmpty }

    mutating func start(_ title: String, number: Int) {
        self.number = number
        self.title = title
        fraction = nil
        detail = nil
    }

    mutating func fail(_ title: String, reason: String) {
        failed.append(title)
        failure = failed.count == 1 ? reason : nil
    }

    mutating func land() {
        landed = true
        title = nil
        fraction = nil
        detail = failure
    }

    private var failure: String?
}

/// A wren brings each comic across, then waits beside the pile and reports the result.
/// Matches Android's DeliveryCard.
struct DeliveryCard: View {
    let delivery: Delivery
    var canCancel = true
    /// A success leaves by itself. A failure always stays until it is dismissed.
    var closesItself = true
    let onCancel: () -> Void
    let onShow: () -> Void
    let onRetry: () -> Void
    let onDismiss: () -> Void
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @ScaledMetric(relativeTo: .body) private var wordsWidth: CGFloat = 150

    private var title: String {
        if delivery.lost {
            if delivery.failed.count == 1 { return String(localized: "Couldn’t import \(delivery.failed[0])") }
            return String(localized: "Couldn’t import \(delivery.failed.count) comics")
        }
        if delivery.landed { return String(localized: "\(delivery.delivered) comics delivered") }
        if let title = delivery.title { return String(localized: "Bringing \(title)") }
        return String(localized: "Importing…")
    }

    private var note: String {
        if delivery.landed && !delivery.lost { return String(localized: "Ready to read offline.") }
        var parts: [String] = []
        if delivery.lost {
            if let detail = delivery.detail { parts.append(detail) }
            if delivery.delivered > 0 {
                parts.append(String(localized: "The other \(delivery.delivered) comics arrived safely."))
            }
            return parts.joined(separator: " ")
        }
        if delivery.total > 1 { parts.append(String(localized: "Comic \(delivery.number) of \(delivery.total)")) }
        if let detail = delivery.detail { parts.append(detail) }
        return parts.joined(separator: " · ")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            WrenSky(fraction: delivery.fraction, number: delivery.number,
                delivered: delivery.delivered, landed: delivery.landed)
            // Large text puts the buttons on their own line instead of squeezing the comic's name.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) {
                    words.frame(minWidth: wordsWidth, idealWidth: wordsWidth, maxWidth: .infinity, alignment: .leading)
                    buttons
                }
                VStack(alignment: .leading, spacing: 8) { words; buttons }
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 10)
        .padding(.bottom, 12)
        .background(Leaf.leafPrimary, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(Leaf.paperWhite.opacity(0.16), lineWidth: 1))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("delivery.card")
        .task(id: delivery.landed) {
            guard delivery.landed else { return }
            if voiceOver { AccessibilityNotification.Announcement(title).post() }
            guard closesItself, !delivery.lost else { return }
            try? await Task.sleep(for: .seconds(voiceOver ? 20 : 8))
            guard !Task.isCancelled else { return }
            onDismiss()
        }
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: title).leafControlFont(16, weight: 700).foregroundStyle(Leaf.paperWhite)
                .lineLimit(delivery.lost ? 3 : 2)
            if !note.isEmpty {
                Text(verbatim: note).leafControlFont(13, weight: 500).foregroundStyle(Color(hex: 0xD5DDD7))
                    .lineLimit(3)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(delivery.fraction.map { Text($0, format: .percent.precision(.fractionLength(0))) } ?? Text(verbatim: ""))
        .accessibilityAddTraits(delivery.landed ? [] : .updatesFrequently)
    }

    private var buttons: some View {
        HStack(spacing: 4) {
            if delivery.lost {
                button("Try again", gold: true, action: onRetry).accessibilityIdentifier("delivery.retry")
            } else if delivery.landed {
                button("Show", gold: true, action: onShow).accessibilityIdentifier("delivery.show")
            } else {
                button("Cancel", gold: false, action: onCancel).disabled(!canCancel).opacity(canCancel ? 1 : 0.45)
                    .accessibilityIdentifier("delivery.cancel")
            }
            if delivery.landed {
                Button(action: onDismiss) {
                    Image(systemName: "xmark").font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(Leaf.paperWhite)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Close"))
            }
        }
    }

    private func button(_ title: LocalizedStringKey, gold: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).leafControlFont(14, weight: 700).lineLimit(1).fixedSize()
                .foregroundStyle(gold ? Leaf.deepInk : Leaf.paperWhite)
                .padding(.horizontal, 18)
                .frame(minHeight: 48)
                .background(gold ? Leaf.leafAccent : Leaf.paperWhite.opacity(0.14), in: Capsule())
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// The wren on its own, for screens that already show a download's name and Cancel.
struct WrenDownload: View {
    let fraction: Double?

    var body: some View {
        WrenSky(fraction: fraction, number: 1, delivered: 0, landed: false, ground: false)
            .padding(.horizontal, 10)
            .background(Leaf.leafPrimary, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .accessibilityElement()
            .accessibilityLabel(Text("Importing…"))
            .accessibilityValue(fraction.map { Text($0, format: .percent.precision(.fractionLength(0))) } ?? Text(verbatim: ""))
            .accessibilityAddTraits(.updatesFrequently)
    }
}

/// The strip the wren crosses.
private struct WrenSky: View {
    static let height: CGFloat = 84
    let fraction: Double?
    let number: Int
    let delivered: Int
    let landed: Bool
    var ground = true

    var body: some View {
        GeometryReader { area in
            ZStack(alignment: .topLeading) {
                if ground {
                    Rectangle().fill(Leaf.leafSecondary).frame(height: 2).offset(y: Self.height - 2)
                }
                ComicPile(count: delivered).frame(width: area.size.width, height: Self.height, alignment: .bottomTrailing)
                if landed {
                    WrenLanded().offset(x: area.size.width - 142, y: Self.height - 47)
                } else {
                    // A new comic is a new flight from the left edge.
                    WrenFlight(fraction: fraction, distance: max(0, area.size.width - 116)).id(number)
                }
            }
        }
        .frame(height: Self.height)
        .clipped()
        .accessibilityHidden(true)
    }
}

private struct WrenFlight: View {
    /// Where the wren hovers while the size is unknown.
    private static let hover = 0.4
    let fraction: Double?
    let distance: CGFloat
    @State private var position = 0.0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var target: Double { min(1, max(0, fraction ?? Self.hover)) }

    var body: some View {
        TimelineView(.animation(paused: reduceMotion)) { timeline in
            let time = reduceMotion ? 0 : timeline.date.timeIntervalSinceReferenceDate
            let sway = CGFloat(sin(time * 2 * .pi / 1.2))
            WrenDrawing(sitting: false, wing: 0.225 + 0.775 * CGFloat(cos(time * .pi / 0.24)), swing: 8 * sway)
                .offset(y: 6 + 4 * sway)
        }
        .offset(x: distance * position)
        .onAppear { fly() }
        .onChange(of: target) { _, _ in fly() }
    }

    private func fly() {
        withAnimation(reduceMotion ? nil : .easeOut(duration: 0.6)) { position = target }
    }
}

private struct WrenLanded: View {
    @State private var hop: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        WrenDrawing(sitting: true)
            .offset(y: -9 * hop)
            .task {
                guard !reduceMotion else { return }
                for height in [1, 0, 1, 0] as [CGFloat] {
                    withAnimation(.easeInOut(duration: 0.18)) { hop = height }
                    try? await Task.sleep(for: .seconds(0.18))
                }
            }
    }
}

/// Up to four delivered comics, the newest dropping onto the top.
private struct ComicPile: View {
    let count: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private static let tilt: [Double] = [-7, 4, -3, 6]

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            ForEach(0..<min(count, Self.tilt.count), id: \.self) { index in
                RoundedRectangle(cornerRadius: 2).fill(WrenArt.cream)
                    .overlay(alignment: .top) { Rectangle().fill(Leaf.leafAccent).frame(height: 4) }
                    .clipShape(RoundedRectangle(cornerRadius: 2))
                    .overlay(RoundedRectangle(cornerRadius: 2).stroke(Leaf.leafPrimary, lineWidth: 1))
                    .frame(width: 28, height: 38)
                    .rotationEffect(.degrees(Self.tilt[index]))
                    .offset(x: CGFloat(-12 - 5 * index), y: CGFloat(-2 - 2 * index))
                    .transition(reduceMotion ? .identity : .offset(y: -26).combined(with: .opacity))
            }
        }
        .animation(reduceMotion ? nil : .easeIn(duration: 0.35), value: count)
    }
}

/// Drawn on a 74 by 53 grid whose top edge is at -4, facing right.
private struct WrenDrawing: View {
    let sitting: Bool
    var wing: CGFloat = 1
    var swing: CGFloat = 0

    var body: some View {
        Canvas { context, _ in
            let unit: CGFloat = 64.0 / 74.0
            context.scaleBy(x: unit, y: unit)
            context.translateBy(x: 0, y: 4)
            let round = { (width: CGFloat) in StrokeStyle(lineWidth: width, lineCap: .round) }
            if sitting { context.stroke(WrenArt.legs, with: .color(Leaf.leafAccent), style: round(2)) }
            context.fill(WrenArt.tail, with: .color(WrenArt.wing))
            context.fill(WrenArt.body, with: .color(WrenArt.feather))
            context.fill(WrenArt.belly, with: .color(WrenArt.cream))
            context.stroke(WrenArt.brow, with: .color(WrenArt.cream), style: round(2.4))
            context.fill(Path(ellipseIn: CGRect(x: 51.7, y: 16.2, width: 4.6, height: 4.6)), with: .color(Leaf.deepInk))
            context.fill(WrenArt.beak, with: .color(Leaf.leafAccent))
            if sitting {
                context.fill(WrenArt.foldedWing, with: .color(WrenArt.wing))
            } else {
                drawFlight(context)
            }
        }
        .frame(width: 90, height: 78)
    }

    private func drawFlight(_ context: GraphicsContext) {
        var flap = context
        flap.translateBy(x: 26, y: 26)
        flap.scaleBy(x: 1, y: wing)
        flap.translateBy(x: -26, y: -26)
        flap.fill(WrenArt.openWing, with: .color(WrenArt.wing))

        var comic = context
        comic.translateBy(x: 70, y: 20)
        comic.rotate(by: .degrees(Double(swing)))
        comic.translateBy(x: -70, y: -20)
        comic.fill(Path(CGRect(x: 69, y: 20, width: 2, height: 11)), with: .color(WrenArt.cream))
        comic.fill(Path(roundedRect: CGRect(x: 56, y: 30, width: 29, height: 39), cornerRadius: 2), with: .color(WrenArt.cream))
        comic.fill(Path(CGRect(x: 56, y: 30, width: 29, height: 5)), with: .color(Leaf.leafAccent))
        comic.fill(Path(CGRect(x: 61, y: 40, width: 19, height: 2.4)), with: .color(Leaf.leafPrimary))
        comic.fill(Path(CGRect(x: 61, y: 45, width: 13, height: 2.4)), with: .color(Leaf.leafPrimary))
        comic.fill(WrenArt.picture, with: .color(Leaf.leafSecondary))
    }
}

private enum WrenArt {
    static let feather = Color(hex: 0xB57F3A)
    static let wing = Color(hex: 0x76502A)
    static let cream = Color(hex: 0xF4F0E6)
    static let tail = Path { p in
        p.move(to: CGPoint(x: 16, y: 28))
        p.addLine(to: CGPoint(x: 3, y: 9))
        p.addLine(to: CGPoint(x: 11, y: 5))
        p.addLine(to: CGPoint(x: 24, y: 23))
        p.closeSubpath()
    }
    static let body = Path { p in
        p.move(to: CGPoint(x: 10, y: 28))
        p.addCurve(to: CGPoint(x: 42, y: 12), control1: CGPoint(x: 12, y: 15), control2: CGPoint(x: 29, y: 10))
        p.addCurve(to: CGPoint(x: 62, y: 19), control1: CGPoint(x: 50, y: 6), control2: CGPoint(x: 62, y: 10))
        p.addCurve(to: CGPoint(x: 32, y: 42), control1: CGPoint(x: 62, y: 32), control2: CGPoint(x: 48, y: 42))
        p.addCurve(to: CGPoint(x: 10, y: 28), control1: CGPoint(x: 19, y: 42), control2: CGPoint(x: 9, y: 38))
        p.closeSubpath()
    }
    static let belly = Path { p in
        p.move(to: CGPoint(x: 24, y: 41))
        p.addCurve(to: CGPoint(x: 61, y: 22), control1: CGPoint(x: 34, y: 32), control2: CGPoint(x: 48, y: 32))
        p.addCurve(to: CGPoint(x: 32, y: 42), control1: CGPoint(x: 60, y: 34), control2: CGPoint(x: 47, y: 42))
        p.closeSubpath()
    }
    static let brow = Path { p in
        p.move(to: CGPoint(x: 47, y: 14.5))
        p.addQuadCurve(to: CGPoint(x: 59, y: 14.5), control: CGPoint(x: 53, y: 11))
    }
    static let beak = Path { p in
        p.move(to: CGPoint(x: 61, y: 17))
        p.addLine(to: CGPoint(x: 72, y: 20))
        p.addLine(to: CGPoint(x: 61, y: 23.5))
        p.closeSubpath()
    }
    static let openWing = Path { p in
        p.move(to: CGPoint(x: 20, y: 26))
        p.addCurve(to: CGPoint(x: 4, y: -4), control1: CGPoint(x: 18, y: 12), control2: CGPoint(x: 12, y: 2))
        p.addCurve(to: CGPoint(x: 38, y: 23), control1: CGPoint(x: 18, y: -2), control2: CGPoint(x: 34, y: 8))
        p.addCurve(to: CGPoint(x: 20, y: 26), control1: CGPoint(x: 34, y: 30), control2: CGPoint(x: 26, y: 31))
        p.closeSubpath()
    }
    static let foldedWing = Path { p in
        p.move(to: CGPoint(x: 18, y: 25))
        p.addCurve(to: CGPoint(x: 46, y: 28), control1: CGPoint(x: 27, y: 19), control2: CGPoint(x: 42, y: 21))
        p.addCurve(to: CGPoint(x: 18, y: 30), control1: CGPoint(x: 39, y: 36), control2: CGPoint(x: 26, y: 36))
        p.closeSubpath()
    }
    static let legs = Path { p in
        p.move(to: CGPoint(x: 32, y: 41))
        p.addLine(to: CGPoint(x: 32, y: 48))
        p.move(to: CGPoint(x: 40, y: 40))
        p.addLine(to: CGPoint(x: 40, y: 48))
        p.move(to: CGPoint(x: 28, y: 48))
        p.addLine(to: CGPoint(x: 36, y: 48))
        p.move(to: CGPoint(x: 37, y: 48))
        p.addLine(to: CGPoint(x: 45, y: 48))
    }
    static let picture = Path { p in
        p.move(to: CGPoint(x: 62, y: 63))
        p.addLine(to: CGPoint(x: 70, y: 52))
        p.addLine(to: CGPoint(x: 75, y: 58))
        p.addLine(to: CGPoint(x: 78, y: 55))
        p.addLine(to: CGPoint(x: 82, y: 63))
        p.closeSubpath()
    }
}

extension View {
    /// Floats the delivery card just above the floating bar, at the bar's width.
    func floatingDelivery(_ delivery: Delivery?, onCancel: @escaping () -> Void, onShow: @escaping () -> Void,
                          onRetry: @escaping () -> Void, onDismiss: @escaping () -> Void) -> some View {
        overlay {
            if let delivery {
                VStack(spacing: 0) {
                    Spacer(minLength: 0)
                    DeliveryCard(delivery: delivery, onCancel: onCancel, onShow: onShow, onRetry: onRetry, onDismiss: onDismiss)
                        .shadow(color: .black.opacity(0.22), radius: 12, y: 8)
                        .frame(maxWidth: FloatingBarLayout.maxWidth)
                        .padding(.horizontal, CollectionLayout.margin)
                }
                .padding(.bottom, FloatingBarLayout.clearance)
                .ignoresSafeArea(.all, edges: .bottom)
            }
        }
    }
}
