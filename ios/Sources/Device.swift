import Foundation
import Shared

/// Storage and downloads. Kotlin calls this on the main thread.
final class PhoneDevice: NSObject, Device {
    private let files = FileManager.default
    private let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]

    func region() -> String {
        Locale.current.region?.identifier ?? "US"
    }

    func read(name: String) -> String? {
        try? String(contentsOf: documents.appendingPathComponent(name), encoding: .utf8)
    }

    func write(name: String, text: String) {
        try? text.write(to: documents.appendingPathComponent(name), atomically: true, encoding: .utf8)
    }

    private func song(_ id: String) -> URL {
        documents.appendingPathComponent("\(id).m4a")
    }

    func downloaded(id: String) -> String? {
        files.fileExists(atPath: song(id).path) ? song(id).absoluteString : nil
    }

    func deleteDownload(id: String) {
        try? files.removeItem(at: song(id))
    }

    func download(id: String, url: String, userAgent: String, callback: DownloadCallback) {
        guard let link = URL(string: url) else {
            callback.finished(error: "Bad download link")
            return
        }
        var request = URLRequest(url: link)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        // Without a range these links are served very slowly.
        request.setValue("bytes=0-", forHTTPHeaderField: "Range")
        let destination = song(id)
        URLSession.shared.downloadTask(with: request) { [files] temporary, response, error in
            var failure = error?.localizedDescription
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            if let temporary, failure == nil, status == 200 || status == 206 {
                // The temporary file is deleted as soon as this closure returns.
                do {
                    try? files.removeItem(at: destination)
                    try files.moveItem(at: temporary, to: destination)
                } catch {
                    failure = error.localizedDescription
                }
            } else if failure == nil {
                failure = "Download failed (\(status))"
            }
            DispatchQueue.main.async { callback.finished(error: failure) }
        }.resume()
    }
}
