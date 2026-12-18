import SwiftUI

struct SettingsScreen: View {
    @EnvironmentObject var model: Model
    @EnvironmentObject var look: Look
    @Environment(\.dismiss) private var dismiss
    @State private var path: [String] = []

    var body: some View {
        NavigationStack(path: $path) {
            List {
                account
                Section("Look") {
                    NavigationLink(value: "appearance") { row("Appearance", look.preset.name) }
                }
                Section {
                    Toggle("Offline mode", isOn: Binding(get: { model.manualOffline }, set: { model.setOffline($0) }))
                } footer: {
                    Text("Plays only the songs you downloaded and fetches nothing else.")
                }
                Section("Playback") { sleepTimer }
                Section("On this iPhone") {
                    row("Downloaded songs", "\(model.library.data.downloads.count)")
                    row("Cached songs", "\(model.library.cachedSongs().count)")
                    Button("Clear Cache", role: .destructive) { model.library.clearCache() }
                    Button("Clear Listening History", role: .destructive) { model.library.clearHistory() }
                }
                Section("About") {
                    row("Version", Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .navigationDestination(for: String.self) { _ in AppearanceScreen() }
        }
        .onAppear {
            #if targetEnvironment(simulator)
            if UserDefaults.standard.string(forKey: "screen") == "appearance" { path = ["appearance"] }
            #endif
        }
    }

    private var account: some View {
        Section {
            if model.account.signedIn {
                HStack(spacing: 12) {
                    if let photo = model.account.avatar {
                        Artwork(url: photo, radius: 100, shines: false).frame(width: 44, height: 44).clipShape(Circle())
                    }
                    Label("Signed in to YouTube Music", systemImage: "checkmark.circle.fill")
                }
                Button("Sign Out", role: .destructive) { model.account.signOut() }
            } else {
                Button("Sign in to YouTube Music") { model.account.signIn() }
            }
        } header: {
            Text("Account")
        } footer: {
            Text("Brings your likes and playlists.")
        }
    }

    private var sleepTimer: some View {
        Picker("Sleep timer", selection: Binding(
            get: { Int(model.playback.sleepMinutes) },
            set: { model.playback.sleep(minutes: Int32($0)) }
        )) {
            Text("Off").tag(0)
            ForEach([15, 30, 60], id: \.self) { Text("\($0) minutes").tag($0) }
        }
    }

    private func row(_ title: String, _ value: String) -> some View {
        HStack {
            Text(title)
            Spacer()
            Text(value).foregroundStyle(.secondary)
        }
    }
}

struct AppearanceScreen: View {
    @EnvironmentObject var look: Look

    var body: some View {
        List {
            layout
            scenery
            presets
            preview
            sliders
            colours
            Section {
                Button("Reset to Default") { look.reset() }
            } footer: {
                Text("Apple's own menus and alerts keep their usual look.")
            }
        }
        .navigationTitle("Appearance")
        .navigationBarTitleDisplayMode(.inline)
    }

    private var layout: some View {
        Section("Layout") {
            NavigationLink("Edit Home") { HomeEditor() }
            Toggle("Disc in the player", isOn: $look.disc)
        }
    }

    private var scenery: some View {
        Section {
            Picker("Background", selection: $look.scenery) {
                ForEach(Scenery.allCases) { Text($0.name).tag($0) }
            }
            .pickerStyle(.segmented)
            if look.scenery == .colours {
                ColorPicker("Top colour", selection: colour($look.top), supportsOpacity: false)
                ColorPicker("Bottom colour", selection: colour($look.bottom), supportsOpacity: false)
                HStack {
                    ForEach(Array(Look.gradients.enumerated()), id: \.offset) { _, pair in
                        Button { (look.top, look.bottom) = pair } label: {
                            Circle()
                                .fill(LinearGradient(colors: [Color(hex: pair.0), Color(hex: pair.1)], startPoint: .top, endPoint: .bottom))
                                .frame(width: 34, height: 34)
                        }
                        .buttonStyle(.plain)
                        .frame(maxWidth: .infinity)
                    }
                }
            }
        } header: {
            Text("Background")
        } footer: {
            Text("Your colours also go on the widgets.")
        }
    }

    private func colour(_ value: Binding<Int>) -> Binding<Color> {
        Binding(get: { Color(hex: value.wrappedValue) }, set: { value.wrappedValue = $0.hex })
    }

    private var presets: some View {
        Section {
            Picker("Look", selection: Binding(get: { look.preset }, set: { look.choose($0) })) {
                ForEach(Preset.allCases) { Text($0.name).tag($0) }
            }
            .pickerStyle(.segmented)
            if look.preset == .glossy {
                Picker("Glossy style", selection: Binding(get: { look.shine }, set: { look.choose(.glossy, $0) })) {
                    ForEach(Shine.allCases) { Text($0.name).tag($0) }
                }
                .pickerStyle(.segmented)
            }
        }
    }

    /// A mini player over something colourful, so transparency and blur can be judged.
    private var preview: some View {
        Section("Preview") {
            HStack(spacing: 12) {
                Image(systemName: "music.note").frame(width: 38, height: 38)
                    .background(look.accent, in: RoundedRectangle(cornerRadius: look.radius(8)))
                Text("Midnight Drive").font(.subheadline.weight(.semibold))
                Spacer()
                Image(systemName: "pause.fill")
                Image(systemName: "forward.fill")
            }
            .padding(.horizontal, 12)
            .frame(height: 56)
            .surface(28)
            .padding(18)
            .background(LinearGradient(colors: [.pink, .purple, .teal, .orange], startPoint: .leading, endPoint: .trailing))
            .listRowInsets(EdgeInsets())
        }
    }

    private var sliders: some View {
        Section {
            slider("Transparency", "\(Int(look.transparency))%", $look.transparency, 0...75, 1)
            slider("Blur", "\(Int(look.blur)) of 4", $look.blur, 0...4, 1)
            slider("Gloss", "\(Int(look.gloss))%", $look.gloss, 0...100, 1)
            slider("Rounded corners", "\(Int(look.corners))%", $look.corners, 0...200, 5)
            slider("Artwork colour", "\(Int(look.colour))%", $look.colour, 0...100, 1)
        }
    }

    private var colours: some View {
        Section {
            VStack(alignment: .leading, spacing: 12) {
                Text("Accent")
                HStack {
                    ForEach(Look.accents, id: \.self) { value in swatch(value) }
                }
            }
            .padding(.vertical, 4)
            ColorPicker("Any other colour", selection: colour($look.accentValue), supportsOpacity: false)
            Picker("Theme", selection: $look.theme) {
                Text("Automatic").tag(0)
                Text("Light").tag(1)
                Text("Dark").tag(2)
            }
        }
    }

    private func swatch(_ value: Int) -> some View {
        Button { look.accentValue = value } label: {
            Circle().fill(Color(hex: value)).frame(width: 30, height: 30)
                .padding(3)
                .overlay(Circle().stroke(Color(hex: value), lineWidth: look.accentValue == value ? 2 : 0))
        }
        .buttonStyle(.plain)
        .frame(maxWidth: .infinity)
    }

    private func slider(
        _ title: String, _ value: String, _ binding: Binding<Double>, _ range: ClosedRange<Double>, _ step: Double
    ) -> some View {
        VStack(spacing: 4) {
            HStack {
                Text(title)
                Spacer()
                Text(value).foregroundStyle(.secondary)
            }
            Slider(value: binding, in: range, step: step)
                .accessibilityLabel(title)
        }
        .padding(.vertical, 4)
    }
}
