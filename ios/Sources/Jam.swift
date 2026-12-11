import Foundation
import Shared

/// Passes requests to the Rust Jam and its events back to Kotlin.
final class RustJam: NSObject, JamBridge {
    /// One at a time, so requests arrive in order, and never on the main thread: Rust may be posting.
    private let sending = DispatchQueue(label: "oxide.jam.send")

    func call(request: String) {
        sending.async { request.withCString { oxide_jam_call($0) } }
    }

    func listen(listener: JamListener) {
        let thread = Thread {
            while true {
                guard let raw = oxide_jam_next(60_000) else { continue }
                let event = String(cString: raw)
                oxide_jam_free(raw)
                DispatchQueue.main.async { listener.event(json: event) }
            }
        }
        thread.name = "oxide.jam"
        thread.start()
    }
}
