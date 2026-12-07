import SwiftUI
import UIKit
import CoreText

/// Leaf brand palette — kept in sync with the Android theme (Color.kt).
enum Leaf {
    static func adaptive(light: UInt32, dark: UInt32) -> Color {
        Color(uiColor: UIColor { traits in
            let hex = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat((hex >> 16) & 255) / 255,
                           green: CGFloat((hex >> 8) & 255) / 255,
                           blue: CGFloat(hex & 255) / 255, alpha: 1)
        })
    }
    static let text = adaptive(light: 0x14191C, dark: 0xF9F9FB)
    static let secondaryText = adaptive(light: 0x4A544C, dark: 0xA0A2A3)
    static let surface = adaptive(light: 0xFAFAF7, dark: 0x14191C)
    static let raisedSurface = adaptive(light: 0xEAEDE5, dark: 0x1E2529)
    static let goldText = adaptive(light: 0x795C00, dark: 0xD4AF37)

    // Leaf Brand Primary & Secondary
    static let leafPrimary = Color(hex: 0x1C3A27)      // Forest Primary
    static let leafPrimaryDark = Color(hex: 0x122519)  // Deep Forest
    static let leafSecondary = Color(hex: 0x4A7C59)    // Sage Secondary
    static let leafAccent = Color(hex: 0xD4AF37)       // Accent Gold

    // Interface and Support
    static let comicRose = Color(hex: 0x935B6D)        // Warm accent / label
    static let paperWhite = Color(hex: 0xF9F9FB)       // Light BG / Text
    static let deepInk = Color(hex: 0x14191C)          // Dark Mode BG
    static let deepInkSurface = Color(hex: 0x1E2529)   // Cards / bars in Dark Mode

    // Compatibility aliases for existing design components
    static let ink = deepInk
    static let inkSoft = deepInkSurface
    static let crimson = leafPrimary
    static let crimsonBright = leafSecondary
    static let maroon = leafPrimaryDark
    static let maroonDeep = Color(hex: 0x0E1D13)
    static let cream = paperWhite
    static let paper = paperWhite
    static let ochre = leafAccent
    static let ochreBright = Color(hex: 0xE5C158)
    static let creamMuted = paperWhite.opacity(0.55)
}

/// Brand type: Fraunces (display — wordmark, screen and comic titles at 15pt and up) and Archivo
/// (UI labels, body). Small labels, chips, badges and button text use Archivo Bold caps, never Fraunces.
/// Fraunces ships as a variable TTF (PS name "Fraunces-SemiBold", SOFT 100 / WONK 0 baked in) with
/// `wght` 400–800 and `opsz` 9–144; CoreText applies optical size automatically.
/// Archivo ships as a single variable TTF (PS name "Archivo-SemiBold") with a `wght` axis 100–900.
extension Font {
    static func fraunces(_ size: CGFloat) -> Font { .custom("Fraunces-SemiBold", fixedSize: size) }

    /// Archivo at a specific weight (100–900) by driving the variable font's `wght` axis directly —
    /// SwiftUI's `.weight()` can't pick a variable-font instance (it would synthesize a fake bold),
    /// so Android's real ExtraBold/Bold/Medium weights are matched via the CoreText variation axis.
    /// Defaults to 600 (SemiBold), the baseline UI weight. If the axis can't be applied the font
    /// stays at its SemiBold base — never dropping to the system font.
    static func archivo(_ size: CGFloat, weight: CGFloat = 600) -> Font {
        let wghtAxis = UInt32(0x77676874) // 'wght'
        let descriptor = UIFontDescriptor(fontAttributes: [
            .name: "Archivo-SemiBold",
            UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): [wghtAxis: weight],
        ])
        return Font(UIFont(descriptor: descriptor, size: size))
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: 1
        )
    }
}

/// Archivo kicker: uppercase, wide tracking — the tag/label style used across the UI.
struct KickerText: View {
    let text: String
    var size: CGFloat = 11
    var color: Color = Leaf.creamMuted
    init(_ text: String, size: CGFloat = 11, color: Color = Leaf.creamMuted) {
        self.text = text; self.size = size; self.color = color
    }
    var body: some View {
        Text(text.uppercased())
            .font(.archivo(size))
            .tracking(2)
            .foregroundColor(color)
    }
}

/// Opt-in Dynamic Type for Archivo controls, preserving the variable-font weight.
private struct LeafControlFont: ViewModifier {
    @ScaledMetric private var size: CGFloat
    let weight: CGFloat

    init(size: CGFloat, weight: CGFloat) {
        _size = ScaledMetric(wrappedValue: size, relativeTo: .body)
        self.weight = weight
    }

    func body(content: Content) -> some View {
        content.font(.archivo(size, weight: weight))
    }
}

extension View {
    func leafControlFont(_ size: CGFloat, weight: CGFloat = 600) -> some View {
        modifier(LeafControlFont(size: size, weight: weight))
    }
}

/// Stack before labels compress; menu groups can expand to fill their card.
struct LeafAdaptiveControls<Content: View>: View {
    var spacing: CGFloat = 8
    var fillsWidth = false
    @ViewBuilder let content: Content

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: spacing) { content }
                .fixedSize(horizontal: !fillsWidth, vertical: false)
            VStack(alignment: .leading, spacing: spacing) { content }
        }
    }
}
