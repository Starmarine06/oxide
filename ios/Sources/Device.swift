import CryptoKit
import Foundation
import Security
import Shared
import UIKit

/// Storage and downloads. Kotlin calls this on the main thread.
final class PhoneDevice: NSObject, Device {
    private let files = FileManager.default
    private let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]

    func sha1(text: String) -> String {
        Insecure.SHA1.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    private let keychain: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "oxide.youtube",
    ]

    func secret() -> String? {
        var query = keychain
        query[kSecReturnData as String] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess,
              let data = found as? Data
        else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func setSecret(value: String?) {
        SecItemDelete(keychain as CFDictionary)
        guard let value else { return }
        var item = keychain
        item[kSecValueData as String] = Data(value.utf8)
        // Readable while locked, so the queue can carry on in the background.
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(item as CFDictionary, nil)
    }

    func share(text: String) {
        present(UIActivityViewController(activityItems: [text], applicationActivities: nil))
    }

    func signIn(callback: SignInCallback) {
        present(SignIn.screen { callback.finished(cookie: $0) })
    }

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

    /// Songs kept while listening. The system may empty this folder when space runs short.
    private let cacheFolder: URL = {
        let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("songs")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }()

    private func kept(_ id: String) -> URL {
        cacheFolder.appendingPathComponent("\(id).m4a")
    }

    func cached(id: String) -> String? {
        files.fileExists(atPath: kept(id).path) ? kept(id).absoluteString : nil
    }

    func deleteCached(id: String) {
        try? files.removeItem(at: kept(id))
    }

    func cache(id: String, url: String, userAgent: String, callback: DownloadCallback) {
        save(url: url, userAgent: userAgent, to: kept(id), callback: callback)
    }

    func download(id: String, url: String, userAgent: String, callback: DownloadCallback) {
        save(url: url, userAgent: userAgent, to: song(id), callback: callback)
    }

    private func save(url: String, userAgent: String, to destination: URL, callback: DownloadCallback) {
        guard let link = URL(string: url) else {
            callback.finished(error: "Bad download link")
            return
        }
        var request = URLRequest(url: link)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        // Without a range these links are served very slowly.
        request.setValue("bytes=0-", forHTTPHeaderField: "Range")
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

/// Puts the keyboard away, wherever it was opened.
func hideKeyboard() {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
}

/// Puts a screen on top of whatever is showing.
func present(_ screen: UIViewController) {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    var top = scene?.windows.first(where: \.isKeyWindow)?.rootViewController
    while let next = top?.presentedViewController { top = next }
    top?.present(screen, animated: true)
}
