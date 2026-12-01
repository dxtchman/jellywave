import AVFoundation
import SwiftUI
import WebKit

/// Sonicwave on iPhone and iPad: the same app as on Android (its phone layout) and on the web, from the web build
/// bundled in the app (the "web" folder, made by CI from core/), shown full screen. It signs in to any server the way
/// the Android app does. (The older Compose version, core/ MainViewController.kt, is kept but isn't what opens.)
@main
struct JellywaveApp: App {
    init() {
        // A music app: keeps playing in the background, and with the silent switch on.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    var body: some Scene {
        WindowGroup {
            ZStack {
                Color(red: 11 / 255, green: 11 / 255, blue: 18 / 255).ignoresSafeArea()
                SonicwaveWeb()
            }
        }
    }
}

/// The web view showing the bundled app.
struct SonicwaveWeb: UIViewRepresentable {
    func makeCoordinator() -> Links { Links() }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.setURLSchemeHandler(BundledFiles(), forURLScheme: "sonicwave")
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.websiteDataStore = .default()
        let web = WKWebView(frame: .zero, configuration: config)
        let bg = UIColor(red: 11 / 255, green: 11 / 255, blue: 18 / 255, alpha: 1)
        web.isOpaque = false
        web.backgroundColor = bg
        web.scrollView.backgroundColor = bg
        web.scrollView.bounces = false
        web.scrollView.isScrollEnabled = false
        web.allowsBackForwardNavigationGestures = false
        web.uiDelegate = context.coordinator
        web.navigationDelegate = context.coordinator
        if #available(iOS 16.4, *) { web.isInspectable = true }
        web.load(URLRequest(url: URL(string: "sonicwave://app/index.html")!))
        return web
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    /// Links the app opens (help pages, Last.fm sign-in) go to Safari; the app itself stays in the web view.
    final class Links: NSObject, WKUIDelegate, WKNavigationDelegate {
        func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                     for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
            if let url = navigationAction.request.url { UIApplication.shared.open(url) }
            return nil
        }

        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if let url = navigationAction.request.url, url.scheme == "http" || url.scheme == "https",
               navigationAction.targetFrame?.isMainFrame ?? true {
                UIApplication.shared.open(url)
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }
    }
}

/// Serves the bundled web build to the web view, with the right types (WebAssembly must be application/wasm).
final class BundledFiles: NSObject, WKURLSchemeHandler {
    private let root = Bundle.main.resourceURL!.appendingPathComponent("web")

    func webView(_ webView: WKWebView, start task: WKURLSchemeTask) {
        guard let url = task.request.url else { return }
        var path = url.path
        if path.isEmpty || path == "/" { path = "/index.html" }
        let file = root.appendingPathComponent(String(path.dropFirst()))
        guard let data = try? Data(contentsOf: file) else {
            task.didFailWithError(NSError(domain: NSURLErrorDomain, code: NSURLErrorFileDoesNotExist))
            return
        }
        let type: String
        switch file.pathExtension.lowercased() {
        case "html": type = "text/html; charset=utf-8"
        case "js": type = "text/javascript; charset=utf-8"
        case "wasm": type = "application/wasm"
        case "json": type = "application/json"
        case "css": type = "text/css"
        case "png": type = "image/png"
        case "svg": type = "image/svg+xml"
        case "ttf": type = "font/ttf"
        default: type = "application/octet-stream"
        }
        let headers = [
            "Content-Type": type,
            "Content-Length": String(data.count),
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "no-cache",
        ]
        guard let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: headers) else {
            task.didFailWithError(NSError(domain: NSURLErrorDomain, code: NSURLErrorUnknown))
            return
        }
        task.didReceive(response)
        task.didReceive(data)
        task.didFinish()
    }

    func webView(_ webView: WKWebView, stop task: WKURLSchemeTask) {}
}
