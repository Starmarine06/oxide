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

/// What is behind the screens. The player keeps its own.
enum Scenery: Int, CaseIterable, Identifiable {
    case plain, colours, cover
    var id: Int { rawValue }
    var name: String { ["Plain", "My colours", "From cover"][rawValue] }
}

/// The blocks Home is made of. The listener chooses which appear, and in what order.
enum HomeSection: String, CaseIterable, Identifiable {
    case shortcuts, playlists, dial, picks, cards, list, recap, mood, memories, recent, liked, downloads, feed
    var id: String { rawValue }

    var name: String {
        switch self {
        case .shortcuts: return "Shortcuts"
        case .playlists: return "Your playlists"
        case .dial: return "Speed dial"
        case .picks: return "Quick picks"
        case .cards: return "Big cards"
        case .list: return "Jump back in"
        case .recap: return "Recap"
        case .mood: return "Mood"
        case .memories: return "On this day"
        case .recent: return "Recently played"
        case .liked: return "Liked songs"
        case .downloads: return "Downloads"
        case .feed: return "From YouTube Music"
        }
    }

    static let usual: [HomeSection] = [.shortcuts, .dial, .picks, .playlists, .recap, .mood, .memories, .recent, .feed]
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

    @Published var scenery: Scenery { didSet { Self.store.set(scenery.rawValue, forKey: "background"); shareColours() } }
    @Published var top: Int { didSet { Self.store.set(top, forKey: "gradientTop"); shareColours() } }
    @Published var bottom: Int { didSet { Self.store.set(bottom, forKey: "gradientBottom"); shareColours() } }
    /// Shows the player's cover as a turning record.
    @Published var disc: Bool { didSet { Self.store.set(disc, forKey: "disc") } }
    @Published var sections: [HomeSection] {
        didSet { Self.store.set(sections.map { $0.rawValue }.joined(separator: ","), forKey: "homeSections") }
    }

    static let gradients = [(0xA8325F, 0x140D24), (0xF2762E, 0x190C14), (0x1FB6B0, 0x0B1226), (0x9B6BFF, 0x100C22), (0x2B2F3A, 0x08090C)]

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
        scenery = Scenery(rawValue: Int(number("background", 0))) ?? .plain
        top = Int(number("gradientTop", Double(Look.gradients[0].0)))
        bottom = Int(number("gradientBottom", Double(Look.gradients[0].1)))
        disc = store.bool(forKey: "disc")
        // An empty string is a Home the listener emptied; no value at all is one never edited.
        sections = store.string(forKey: "homeSections")
            .map { $0.split(separator: ",").compactMap { HomeSection(rawValue: String($0)) } } ?? HomeSection.usual
    }

    private var pending: DispatchWorkItem?

    /// The widgets use the same colours. A colour picker reports every step of a drag, so this waits.
    private func shareColours() {
        applyToWindows()
        pending?.cancel()
        let colours = scenery == .colours ? [top, bottom] : nil
        let work = DispatchWorkItem { WidgetBridge.colours(colours) }
        pending = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8, execute: work)
    }

    /// Text has to stay readable on whatever was picked.
    private var style: UIUserInterfaceStyle {
        switch scenery {
        case .cover: return .dark
        case .colours: return (Color.brightness(top) + Color.brightness(bottom)) / 2 < 0.6 ? .dark : .light
        case .plain: return theme == 1 ? .light : theme == 2 ? .dark : .unspecified
        }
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
        scenery = .plain
        (top, bottom) = Look.gradients[0]
        disc = false
        sections = HomeSection.usual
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
        let style = style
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
    /// 0 is black and 1 is white, as the eye sees it.
    static func brightness(_ hex: Int) -> Double {
        (0.299 * Double((hex >> 16) & 0xFF) + 0.587 * Double((hex >> 8) & 0xFF) + 0.114 * Double(hex & 0xFF)) / 255
    }

    var hex: Int {
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0, alpha: CGFloat = 0
        UIColor(self).getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        func byte(_ value: CGFloat) -> Int { Int((min(max(value, 0), 1) * 255).rounded()) }
        return byte(red) << 16 | byte(green) << 8 | byte(blue)
    }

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
