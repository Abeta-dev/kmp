#if canImport(SwiftUI) && os(iOS)
import SwiftUI
import UIKit
import AbetaSduiKit

// MARK: - UIKit Bridge

/// Ready-to-use `UIViewControllerRepresentable` hosting an `AbetaSduiKit` Compose Multiplatform
/// SDUI screen inside SwiftUI on iOS / iPadOS 15+.
/// Keeps a single `SduiViewControllerHandle` (Skiko Metal surface + isolated Koin graph) alive
/// across `screenId` and `deepLinkUri` updates and releases it deterministically on dismantle.
public struct AbetaIosSduiScreenView: UIViewControllerRepresentable {
    public let screenId: String
    public let bffBaseUrl: String?
    public let initialDarkTheme: Bool
    public let deepLinkUri: String?
    private let deepLinkEventId: UInt64

    public init(
        screenId: String = "store-home",
        bffBaseUrl: String? = nil,
        initialDarkTheme: Bool = false,
        deepLinkUri: String? = nil
    ) {
        self.screenId = screenId
        self.bffBaseUrl = bffBaseUrl
        self.initialDarkTheme = initialDarkTheme
        self.deepLinkUri = deepLinkUri
        self.deepLinkEventId = 0
    }

    internal init(
        screenId: String,
        bffBaseUrl: String?,
        initialDarkTheme: Bool,
        deepLinkUri: String?,
        deepLinkEventId: UInt64
    ) {
        self.screenId = screenId
        self.bffBaseUrl = bffBaseUrl
        self.initialDarkTheme = initialDarkTheme
        self.deepLinkUri = deepLinkUri
        self.deepLinkEventId = deepLinkEventId
    }

    public final class Coordinator {
        var handle: SduiViewControllerHandle?
        var lastScreenId: String?
        var lastDeepLinkUri: String?
        var lastDeepLinkEventId: UInt64 = 0

        public init() {}
    }

    public func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    public func makeUIViewController(context: Context) -> UIViewController {
        let handle = SduiViewControllerKt.createSduiViewControllerHandle(
            bffBaseUrl: bffBaseUrl,
            initialScreenId: screenId,
            initialDarkTheme: initialDarkTheme
        )
        context.coordinator.handle = handle
        context.coordinator.lastScreenId = screenId
        if let uri = deepLinkUri, !uri.isEmpty {
            context.coordinator.lastDeepLinkUri = uri
            context.coordinator.lastDeepLinkEventId = deepLinkEventId
            handle.handleDeepLink(uri: uri)
        }
        return handle.viewController
    }

    public func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        guard let handle = context.coordinator.handle else { return }
        if let uri = deepLinkUri, !uri.isEmpty,
           uri != context.coordinator.lastDeepLinkUri || deepLinkEventId != context.coordinator.lastDeepLinkEventId {
            context.coordinator.lastDeepLinkUri = uri
            context.coordinator.lastDeepLinkEventId = deepLinkEventId
            context.coordinator.lastScreenId = screenId
            handle.handleDeepLink(uri: uri)
            return
        }
        if deepLinkUri == nil {
            context.coordinator.lastDeepLinkUri = nil
        }
        if screenId != context.coordinator.lastScreenId {
            context.coordinator.lastScreenId = screenId
            handle.navigate(screenId: screenId)
        }
    }

    public static func dismantleUIViewController(
        _ uiViewController: UIViewController,
        coordinator: Coordinator
    ) {
        coordinator.handle?.close()
        coordinator.handle = nil
        coordinator.lastScreenId = nil
        coordinator.lastDeepLinkUri = nil
        coordinator.lastDeepLinkEventId = 0
    }
}

// MARK: - Root App View

/// Plug-and-play SwiftUI root view embedding `AbetaIosSduiScreenView` directly (without redundant
/// navigation chrome or `.id(...)` teardown) with `.onOpenURL` deep-link forwarding that preserves
/// query parameters (`abeta://screens/<id>?...`, `https://.../screens/<id>?...`, or `?screen=<id>`).
public struct AbetaIosRootAppView: View {
    @State private var activeScreenId: String
    @State private var activeDeepLinkUri: String? = nil
    @State private var deepLinkEventId: UInt64 = 0
    private let bffBaseUrl: String?
    private let initialDarkTheme: Bool
    private let customDeepLinkResolver: ((URL) -> String?)?

    public init(
        initialScreenId: String = "store-home",
        bffBaseUrl: String? = nil,
        initialDarkTheme: Bool = false,
        deepLinkResolver: ((URL) -> String?)? = nil
    ) {
        _activeScreenId = State(initialValue: initialScreenId)
        self.bffBaseUrl = bffBaseUrl
        self.initialDarkTheme = initialDarkTheme
        self.customDeepLinkResolver = deepLinkResolver
    }

    public var body: some View {
        AbetaIosSduiScreenView(
            screenId: activeScreenId,
            bffBaseUrl: bffBaseUrl,
            initialDarkTheme: initialDarkTheme,
            deepLinkUri: activeDeepLinkUri,
            deepLinkEventId: deepLinkEventId
        )
        .ignoresSafeArea(.container, edges: .all)
        .onOpenURL { url in
            handleIncomingUrl(url)
        }
    }

    private func handleIncomingUrl(_ url: URL) {
        if let resolver = customDeepLinkResolver {
            if let resolved = resolver(url), !resolved.isEmpty {
                activeDeepLinkUri = nil
                activeScreenId = resolved
            }
            return
        }
        if let resolved = Self.defaultResolveScreenId(from: url), !resolved.isEmpty {
            activeScreenId = resolved
            activeDeepLinkUri = url.absoluteString
            deepLinkEventId &+= 1
        }
    }

    /// Resolves an SDUI `screenId` from custom-scheme or universal link URLs.
    /// Root HTTP/HTTPS URLs (e.g. `https://abeta.dev/`) return `nil` rather than the host domain.
    public nonisolated static func defaultResolveScreenId(from url: URL) -> String? {
        if let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
           let queryScreen = components.queryItems?.first(where: { $0.name == "screen" })?.value?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !queryScreen.isEmpty {
            return queryScreen
        }
        let pathSegments = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
        if let screensIndex = pathSegments.firstIndex(of: "screens"),
           pathSegments.indices.contains(screensIndex + 1) {
            return pathSegments[screensIndex + 1]
        }
        let scheme = url.scheme?.lowercased()
        let isHttpScheme = scheme == "http" || scheme == "https"
        if !isHttpScheme, url.host == "screens", let firstSegment = pathSegments.first {
            return firstSegment
        }
        if let lastSegment = pathSegments.last {
            return lastSegment
        }
        if !isHttpScheme, let host = url.host?.trimmingCharacters(in: .whitespacesAndNewlines), !host.isEmpty {
            return host
        }
        return nil
    }
}
#endif
