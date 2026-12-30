import SwiftUI

extension View {
    /// Hard offset comic shadow (no blur) peeking bottom-right.
    func comicShadow(offset: CGFloat = 5, color: Color = .black.opacity(0.7), corner: CGFloat = 0) -> some View {
        background(
            RoundedRectangle(cornerRadius: corner)
                .fill(color)
                .offset(x: offset, y: offset)
        )
    }
}

/// Four L-shaped reticle corner brackets, drawn as an overlay.
struct Reticle: View {
    var color: Color = Leaf.cream
    var inset: CGFloat = 8
    var length: CGFloat = 14
    var stroke: CGFloat = 2.5

    var body: some View {
        Canvas { ctx, size in
            let i = inset, l = length, w = size.width, h = size.height
            func bracket(_ a: CGPoint, _ b: CGPoint) {
                var path = Path(); path.move(to: a); path.addLine(to: b)
                ctx.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: stroke, lineCap: .square))
            }
            bracket(CGPoint(x: i, y: i + l), CGPoint(x: i, y: i)); bracket(CGPoint(x: i, y: i), CGPoint(x: i + l, y: i))
            bracket(CGPoint(x: w - i - l, y: i), CGPoint(x: w - i, y: i)); bracket(CGPoint(x: w - i, y: i), CGPoint(x: w - i, y: i + l))
            bracket(CGPoint(x: i, y: h - i - l), CGPoint(x: i, y: h - i)); bracket(CGPoint(x: i, y: h - i), CGPoint(x: i + l, y: h - i))
            bracket(CGPoint(x: w - i - l, y: h - i), CGPoint(x: w - i, y: h - i)); bracket(CGPoint(x: w - i, y: h - i), CGPoint(x: w - i, y: h - i - l))
        }
        .allowsHitTesting(false)
    }
}

// MARK: - Logo system

/// The Leaf mark with a hard drop shadow.
struct LeafMark: View {
    var size: CGFloat
    var body: some View {
        Image("LeafMark")
            .resizable()
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.22))
            .comicShadow(offset: 3, color: .black.opacity(0.6), corner: size * 0.22)
    }
}

/// Approved Bracken artwork with one spoken name in either layout.
struct LeafWordmark: View {
    var color: Color = Color(hex: 0xF4F0E6)
    var markOnly = false

    var body: some View {
        Group {
            if markOnly {
                mark
            } else {
                ViewThatFits(in: .horizontal) {
                    Image("BrackenLockup")
                        .renderingMode(.template)
                        .resizable()
                        .scaledToFit()
                        .frame(width: 156, height: 32)
                    mark
                }
            }
        }
        .foregroundStyle(color)
        .frame(height: 36)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: "Bracken"))
    }

    private var mark: some View {
        Image("LeafMark")
            .renderingMode(.template)
            .resizable()
            .scaledToFit()
            .frame(width: 36, height: 36)
    }
}

/// The rotated ochre "kicker" banner (e.g. YOUR LIBRARY) with ink frame + hard shadow.
struct OchreBadge: View {
    let text: LocalizedStringKey
    var body: some View {
        Text(text)
            .font(.custom("SchibstedGrotesk-SemiBold", size: 15, relativeTo: .subheadline))
            .fixedSize(horizontal: false, vertical: true)
            .tracking(0.6)
            .foregroundColor(Leaf.ink)
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
            .background(Leaf.ochre)
            .overlay(RoundedRectangle(cornerRadius: 3).stroke(Leaf.ink, lineWidth: 2.5))
            .clipShape(RoundedRectangle(cornerRadius: 3))
            .comicShadow(offset: 3, color: .black.opacity(0.6), corner: 3)
            .rotationEffect(.degrees(-1.5))
    }
}

/// Dog-eared page-curl bookmark badge shape.
struct PageCurlBadgeShape: Shape {
    var corner: CGFloat = 10
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: rect.minX, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX - corner, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + corner))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
        p.closeSubpath()
        return p
    }
}

/// Folded corner triangle shape.
struct PageCurlFoldShape: Shape {
    var corner: CGFloat = 10
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: rect.maxX - corner, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + corner))
        p.addLine(to: CGPoint(x: rect.maxX - corner, y: rect.minY + corner))
        p.closeSubpath()
        return p
    }
}

/// Dog-eared page-curl bookmark badge showing current page and total page count horizontally.
struct PageCoin: View {
    let page: Int
    let total: Int
    var body: some View {
        HStack(spacing: 6) {
            Text("\(page)")
                .font(.leafText(15, weight: 500))
                .foregroundColor(Leaf.ink)
                .accessibilityIdentifier("PageCoinCurrentPage")
            Text("/")
                .font(.leafText(13, weight: 400))
                .foregroundColor(Leaf.ink.opacity(0.55))
            Text("\(total)")
                .font(.leafText(14, weight: 400))
                .foregroundColor(Leaf.ink.opacity(0.85))
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("PageCoin")
        .padding(.leading, 11)
        .padding(.trailing, 15)
        .padding(.vertical, 4)
        .background(
            ZStack {
                PageCurlBadgeShape(corner: 10).fill(Color.black.opacity(0.4)).offset(x: 2.5, y: 2.5)
                PageCurlBadgeShape(corner: 10).fill(Leaf.ochre)
                PageCurlFoldShape(corner: 10).fill(Color(red: 0.71, green: 0.57, blue: 0.16))
                PageCurlBadgeShape(corner: 10).stroke(Leaf.ink, lineWidth: 2)
                PageCurlFoldShape(corner: 10).stroke(Leaf.ink, lineWidth: 1.5)
            }
        )
    }
}
