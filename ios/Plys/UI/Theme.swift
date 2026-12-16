import SwiftUI
import UIKit

/// Design tokens shared with the web client (`web/src/style.css`) and the Android apps: blue-grey surfaces, the
/// slate-blue brand accent and lifted secondary text. Keep them in sync when the brand changes.
enum Plys {
    static let surface950 = Color(hex: 0x10141B)
    static let surface900 = Color(hex: 0x161B24)
    static let surface800 = Color(hex: 0x1D2430)
    static let surface700 = Color(hex: 0x28303E)
    static let surface600 = Color(hex: 0x343E4F)

    static let accent300 = Color(hex: 0x9ADBFC)
    static let accent400 = Color(hex: 0x75CAF2)
    static let accent500 = Color(hex: 0x5EB3DA)
    static let accent600 = Color(hex: 0x3D94BA)

    static let text = Color(hex: 0xE2E8F0)
    static let textStrong = Color(hex: 0xF8FAFC)
    static let muted = Color(hex: 0xAAB4C3)
    static let subtle = Color(hex: 0x8C97A8)
    static let error = Color(hex: 0xFFB4AB)
    static let warning = Color(hex: 0xFCD34D)
    /// Filled watchlist heart.
    static let favorite = Color(hex: 0xF43F5E)

    /// Subtle outline of resting cards and fields, like the web's `ring-white/5`.
    static let hairline = Color.white.opacity(0.06)

    static let small: CGFloat = 8
    static let card: CGFloat = 12
    static let large: CGFloat = 16

    /// Gutter of every screen: rows, grids and titles start at it.
    static let gutter: CGFloat = 16
    /// Width of a card in a home row: posters show three and a bit on a phone held upright, thumbnails one and a half.
    static let posterCardWidth: CGFloat = 112
    static let thumbCardWidth: CGFloat = 200

    /// Gradients of the home library tiles, as on the web home page.
    static func gradient(_ kind: CatalogKind?) -> LinearGradient {
        let colors: [Color]
        switch kind {
        case .movies: colors = [accent500.opacity(0.45), Color(hex: 0x0369A1).opacity(0.3), Color(hex: 0x3730A3).opacity(0.4)]
        case .series: colors = [Color(hex: 0x818CF8).opacity(0.45), Color(hex: 0x7C3AED).opacity(0.3), Color(hex: 0x334155).opacity(0.4)]
        case .other: colors = [Color(hex: 0xFB7185).opacity(0.38), Color(hex: 0xBE185D).opacity(0.22), Color(hex: 0x334155).opacity(0.4)]
        case nil: colors = [Color.white.opacity(0.12), Color.white.opacity(0.03)]
        }
        return LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

/// Nunito, the web's typeface, at a size that follows the user's text size setting.
extension Font {
    static func nunito(_ size: CGFloat, weight: UIFont.Weight = .regular, relativeTo style: UIFont.TextStyle = .body) -> Font {
        let descriptor = UIFontDescriptor(fontAttributes: [
            .family: "Nunito",
            .traits: [UIFontDescriptor.TraitKey.weight: weight],
        ])
        let font = UIFont(descriptor: descriptor, size: size)
        return Font(UIFontMetrics(forTextStyle: style).scaledFont(for: font))
    }

    static let plysDisplay = nunito(40, weight: .heavy, relativeTo: .largeTitle)
    static let plysHeadline = nunito(26, weight: .bold, relativeTo: .title1)
    static let plysTitle = nunito(20, weight: .bold, relativeTo: .title2)
    static let plysTitleSmall = nunito(15, weight: .semibold, relativeTo: .headline)
    static let plysSection = nunito(17, weight: .semibold, relativeTo: .headline)
    static let plysBody = nunito(16, relativeTo: .body)
    static let plysBodyMedium = nunito(14, relativeTo: .subheadline)
    static let plysCaption = nunito(12, relativeTo: .caption1)
    static let plysLabel = nunito(13, weight: .semibold, relativeTo: .footnote)
}

/// Buttons follow the web's `BaseButton`: the primary one is filled with the accent, the others are quiet glass.
struct PlysButtonStyle: ButtonStyle {
    var primary = false
    var transparent = false
    var circle = false
    var padding = EdgeInsets(top: 10, leading: 16, bottom: 10, trailing: 16)
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: circle ? 999 : Plys.small, style: .continuous)
        configuration.label
            .font(.plysBodyMedium.weight(.semibold))
            .foregroundStyle(enabled ? (primary ? Plys.surface950 : Plys.text) : Plys.subtle.opacity(0.75))
            .padding(padding)
            .frame(minWidth: 40, minHeight: 40)
            .background(shape.fill(background))
            .overlay(shape.strokeBorder(primary || transparent ? Color.clear : Plys.hairline, lineWidth: 1))
            .opacity(configuration.isPressed ? 0.7 : 1)
            .contentShape(shape)
    }

    private var background: Color {
        if primary { return enabled ? Plys.accent500 : Plys.accent600.opacity(0.4) }
        if transparent { return .clear }
        return Color.white.opacity(enabled ? 0.07 : 0.03)
    }
}

extension ButtonStyle where Self == PlysButtonStyle {
    static var plys: PlysButtonStyle { PlysButtonStyle() }
    static var plysPrimary: PlysButtonStyle { PlysButtonStyle(primary: true) }
    static var plysIcon: PlysButtonStyle { PlysButtonStyle(circle: true, padding: EdgeInsets(top: 10, leading: 10, bottom: 10, trailing: 10)) }
}
