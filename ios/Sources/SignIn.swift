import UIKit
import WebKit

/// Google's own sign-in page. Only the YouTube cookies it leaves are kept.
final class SignIn: UIViewController, WKNavigationDelegate {
    private var done: ((String) -> Void)?
    private var web: WKWebView!

    static func screen(done: @escaping (String) -> Void) -> UIViewController {
        let page = SignIn()
        page.done = done
        return UINavigationController(rootViewController: page)
    }

    override func loadView() {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = .nonPersistent()
        web = WKWebView(frame: .zero, configuration: configuration)
        // Google refuses to sign in to a browser it takes for an embedded one.
        web.customUserAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
        web.navigationDelegate = self
        view = web
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "Sign in"
        navigationItem.leftBarButtonItem = UIBarButtonItem(systemItem: .cancel, primaryAction: UIAction { [weak self] _ in
            self?.dismiss(animated: true)
        })
        let address = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
        web.load(URLRequest(url: URL(string: address)!))
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        guard webView.url?.host == "music.youtube.com" else { return }
        webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { [weak self] cookies in
            let youtube = cookies.filter { $0.domain.hasSuffix("youtube.com") }
            guard youtube.contains(where: { $0.name == "SAPISID" }), let done = self?.done else { return }
            self?.done = nil
            done(youtube.map { "\($0.name)=\($0.value)" }.joined(separator: "; "))
            self?.dismiss(animated: true)
        }
    }
}
