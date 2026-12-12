import AppIntents

/// The app fills this in as it starts. The widgets only need the button type below.
enum WidgetControls {
    static var press: ((String) async -> Void)?
}

/// Play, pause and skip from a widget. An audio intent runs inside the app, without opening it.
@available(iOS 17.0, *)
struct PlayerButtonIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Control Oxide"
    static var isDiscoverable = false

    @Parameter(title: "Action")
    var action: String

    init() {}

    init(_ action: String) {
        self.action = action
    }

    func perform() async throws -> some IntentResult {
        await WidgetControls.press?(action)
        return .result()
    }
}
