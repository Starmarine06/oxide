import SwiftUI
import UIKit

enum Preset: String, CaseIterable, Identifiable {
    case glass, frosted, glossy, matte
    var id: String { rawValue }
    var name: String { rawValue.capitalized }
}

enum Shine: String, CaseIterable, Identifiable {
    case liquid, lacquer
    var id: String { rawValue }
    var name: String { rawValue.capitalized }
}

/// How the app looks, kept between launches.
final class Look: ObservableObject {
    private static let store = UserDefaults.standard

    @Published var preset: Preset { didSet { Self.store.set(preset.rawValue, forKey: "look") } }
    @Published var shine: Shine { didSet { Self.store.set(shine.rawValue, forKey: "shine") } }
    /// Per cent, up to 75 so that labels stay readable.
    @Published var transparency: Double { didSet { Self.store.set(transparency, forKey: "transparency") } }
    /// 0 to 4: the strengths the system offers.
    @Published var blur: Double { didSet { Self.store.set(blur, forKey: "blur") } }
    @Published var gloss: Double { didSet { Self.store.set(gloss, forKey: "gloss") } }
    @Published var corners: Double { didSet { Self.store.set(corners, forKey: "corners") } }
    @Published var colour: Double { didSet { Self.store.set(colour, forKey: "colour") } }
    @Published var accentValue: Int { didSet { Self.store.set(accentValue, forKey: "accent"); applyToWindows() } }
    /// 0 follows the phone, 1 is light, 2 is dark.
    @Published var theme: Int { didSet { Self.store.set(theme, forKey: "theme"); applyToWindows() } }

    static let accents = [0xF4672B, 0xFA2D48, 0xFFB000, 0x30D158, 0x0A84FF, 0xBF5AF2]

    init() {
        let store = Self.store
        func number(_ key: String, _ fallback: Double) -> Double {
            store.object(forKey: key) == nil ? fallback : store.double(forKey: key)
        }
        let preset = Preset(rawValue: store.string(forKey: "look") ?? "") ?? .glass
        let shine = Shine(rawValue: store.string(forKey: "shine") ?? "") ?? .liquid
        let start = Look.values(preset, shine)
        self.preset = preset
        self.shine = shine
        transparency = number("transparency", start.0)
        blur = number("blur", start.1)
        gloss = number("gloss", start.2)
        corners = number("corners", 100)
        colour = number("colour", 65)
        accentValue = Int(number("accent", Double(Look.accents[0])))
        theme = Int(number("theme", 0))
    }

    /// Transparency, blur and gloss for a preset.
    static func values(_ preset: Preset, _ shine: Shine) -> (Double, Double, Double) {
        switch preset {
        case .glass: return (55, 2, 45)
        case .frosted: return (30, 4, 8)
        case .matte: return (0, 0, 0)
        case .glossy: return shine == .liquid ? (74, 1, 100) : (4, 3, 100)
        }
    }

    func choose(_ preset: Preset, _ shine: Shine? = nil) {
        self.preset = preset
        if let shine { self.shine = shine }
        (transparency, blur, gloss) = Look.values(preset, self.shine)
    }

    func reset() {
        choose(.glass, .liquid)
        corners = 100
        colour = 65
        accentValue = Look.accents[0]
        theme = 0
    }

    var accent: Color { Color(hex: accentValue) }

    var lacquer: Bool { preset == .glossy && shine == .lacquer }

    /// Untouched Glass uses Apple's own bars where the phone has Liquid Glass.
    var systemBars: Bool {
        guard #available(iOS 26.0, *) else { return false }
        return preset == .glass && transparency == 55 && blur == 2 && gloss == 45 && corners == 100
    }

    func radius(_ base: CGFloat) -> CGFloat { base * CGFloat(corners / 100) }

    func applyToWindows() {
        let style: UIUserInterfaceStyle = theme == 1 ? .light : theme == 2 ? .dark : .unspecified
        let tint = UIColor(accent)
        for scene in UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }) {
            for window in scene.windows {
                window.overrideUserInterfaceStyle = style
                window.tintColor = tint
            }
        }
    }
}

extension Color {
    init(hex: Int) {
        self.init(
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255
        )
    }
}

/// A bar or button drawn by Oxide, following the chosen look.
private struct Surface: ViewModifier {
    @EnvironmentObject var look: Look
    @Environment(\.colorScheme) var scheme
    let radius: CGFloat

    private var shape: RoundedRectangle {
        RoundedRectangle(cornerRadius: look.radius(radius), style: .continuous)
    }

    private var shine: Double { look.gloss / 100 }

    func body(content: Content) -> some View {
        content
            // Lacquer is black in either theme, so what is on it must be light.
            .environment(\.colorScheme, look.lacquer ? .dark : scheme)
            .background(fill.clipShape(shape))
            .overlay(rim.allowsHitTesting(false))
            .contentShape(shape)
            .shadow(color: .black.opacity(look.preset == .matte ? 0.18 : 0.32), radius: look.lacquer ? 16 : 10, y: look.lacquer ? 10 : 6)
    }

    @ViewBuilder private var fill: some View {
        if look.lacquer {
            ZStack {
                LinearGradient(
                    stops: [
                        .init(color: Color(hex: 0x2C2932), location: 0),
                        .init(color: Color(hex: 0x060508), location: 0.52),
                        .init(color: Color(hex: 0x0E0C12), location: 1),
                    ],
                    startPoint: .top, endPoint: .bottom
                )
                .opacity(1 - look.transparency / 100)
                if look.blur > 0 { Rectangle().fill(material).opacity(look.transparency / 100) }
                streak
            }
        } else {
            ZStack {
                if look.blur > 0 {
                    Rectangle().fill(material).opacity(look.preset == .frosted ? 1 : 1 - look.transparency / 250)
                }
                (scheme == .dark ? Color(hex: 0x222026) : Color.white)
                    .opacity((1 - look.transparency / 100) * (look.blur > 0 ? 0.6 : 1))
                if look.preset == .glossy {
                    corner(.topLeading, 0.55)
                    corner(.bottomTrailing, 0.38)
                } else {
                    LinearGradient(
                        stops: [
                            .init(color: .white.opacity(shine * 0.3), location: 0),
                            .init(color: .white.opacity(shine * 0.05), location: 0.48),
                            .init(color: .clear, location: 0.52),
                            .init(color: .white.opacity(shine * 0.12), location: 1),
                        ],
                        startPoint: .top, endPoint: .bottom
                    )
                }
            }
        }
    }

    private var material: Material {
        switch Int(look.blur.rounded()) {
        case ...1: return .ultraThinMaterial
        case 2: return .thinMaterial
        case 3: return .regularMaterial
        default: return .thickMaterial
        }
    }

    private var streak: some View {
        LinearGradient(
            stops: [
                .init(color: .clear, location: 0.2),
                .init(color: .white.opacity(shine * 0.2), location: 0.205),
                .init(color: .white.opacity(shine * 0.05), location: 0.36),
                .init(color: .clear, location: 0.365),
                .init(color: .clear, location: 0.6),
                .init(color: .white.opacity(shine * 0.1), location: 0.605),
                .init(color: .clear, location: 0.7),
            ],
            startPoint: .topLeading, endPoint: .bottomTrailing
        )
    }

    private func corner(_ point: UnitPoint, _ strength: Double) -> some View {
        RadialGradient(colors: [.white.opacity(shine * strength), .clear], center: point, startRadius: 0, endRadius: 90)
    }

    private var rim: some View {
        shape.strokeBorder(
            LinearGradient(
                stops: [
                    .init(color: .white.opacity(0.1 + shine * (look.preset == .glossy ? 0.85 : 0.4)), location: 0),
                    .init(color: .white.opacity(0.04 + shine * 0.12), location: 0.35),
                    .init(color: .white.opacity(0.03 + shine * 0.05), location: 0.6),
                    .init(color: .white.opacity(0.06 + shine * (look.preset == .glossy ? 0.6 : 0.2)), location: 1),
                ],
                startPoint: .topLeading, endPoint: .bottomTrailing
            ),
            lineWidth: look.preset == .glossy ? 1.4 : 0.8
        )
        .opacity(look.preset == .matte ? 0 : 1)
    }
}

extension View {
    func surface(_ radius: CGFloat) -> some View {
        modifier(Surface(radius: radius))
    }
}
