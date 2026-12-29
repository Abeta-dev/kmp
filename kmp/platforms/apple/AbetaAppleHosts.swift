// Single-file reference SwiftUI hosts for teams vendoring Apple source directly
// instead of importing the `AbetaSduiSwiftUI` and `AbetaWatchSwiftUI` SwiftPM libraries.

// MARK: - 1. iOS & iPadOS SDUI Host (`AbetaSduiKit.xcframework`)

#if canImport(SwiftUI) && os(iOS)
import SwiftUI
import UIKit
import AbetaSduiKit

struct AbetaIosSduiScreenView: UIViewControllerRepresentable {
    let screenId: String
    let bffBaseUrl: String?
    let initialDarkTheme: Bool
    let deepLinkUri: String?
    private let deepLinkEventId: UInt64
    // `bffBaseUrl` is required unless `offlinePreview` is true (bundled demo screens).
    let offlinePreview: Bool
    let accessTokenProvider: (() -> String?)?
    let refreshTokenProvider: (() -> String?)?
    let extraHeaders: [String: String]
    let certificatePins: [String: [String]]

    init(
        screenId: String = "store-home",
        bffBaseUrl: String? = nil,
        initialDarkTheme: Bool = false,
        deepLinkUri: String? = nil,
        deepLinkEventId: UInt64 = 0,
        offlinePreview: Bool = false,
        accessTokenProvider: (() -> String?)? = nil,
        refreshTokenProvider: (() -> String?)? = nil,
        extraHeaders: [String: String] = [:],
        certificatePins: [String: [String]] = [:]
    ) {
        self.screenId = screenId
        self.bffBaseUrl = bffBaseUrl
        self.initialDarkTheme = initialDarkTheme
        self.deepLinkUri = deepLinkUri
        self.deepLinkEventId = deepLinkEventId
        self.offlinePreview = offlinePreview
        self.accessTokenProvider = accessTokenProvider
        self.refreshTokenProvider = refreshTokenProvider
        self.extraHeaders = extraHeaders
        self.certificatePins = certificatePins
    }

    final class Coordinator {
        var handle: SduiViewControllerHandle?
        var lastScreenId: String?
        var lastDeepLinkUri: String?
        var lastDeepLinkEventId: UInt64 = 0
    }

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIViewController(context: Context) -> UIViewController {
        let handle = SduiViewControllerKt.createSduiViewControllerHandle(
            bffBaseUrl: bffBaseUrl,
            initialScreenId: screenId,
            initialDarkTheme: initialDarkTheme,
            offlinePreview: offlinePreview,
            accessTokenProvider: accessTokenProvider,
            refreshTokenProvider: refreshTokenProvider,
            extraHeaders: extraHeaders,
            certificatePins: certificatePins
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

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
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

    static func dismantleUIViewController(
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

struct AbetaIosRootAppView: View {
    @State private var activeScreenId: String
    @State private var activeDeepLinkUri: String? = nil
    @State private var deepLinkEventId: UInt64 = 0
    private let bffBaseUrl: String?
    private let initialDarkTheme: Bool
    private let offlinePreview: Bool
    private let accessTokenProvider: (() -> String?)?
    private let refreshTokenProvider: (() -> String?)?
    private let extraHeaders: [String: String]
    private let certificatePins: [String: [String]]

    init(
        initialScreenId: String = "store-home",
        bffBaseUrl: String? = nil,
        initialDarkTheme: Bool = false,
        offlinePreview: Bool = false,
        accessTokenProvider: (() -> String?)? = nil,
        refreshTokenProvider: (() -> String?)? = nil,
        extraHeaders: [String: String] = [:],
        certificatePins: [String: [String]] = [:]
    ) {
        _activeScreenId = State(initialValue: initialScreenId)
        self.bffBaseUrl = bffBaseUrl
        self.initialDarkTheme = initialDarkTheme
        self.offlinePreview = offlinePreview
        self.accessTokenProvider = accessTokenProvider
        self.refreshTokenProvider = refreshTokenProvider
        self.extraHeaders = extraHeaders
        self.certificatePins = certificatePins
    }

    var body: some View {
        AbetaIosSduiScreenView(
            screenId: activeScreenId,
            bffBaseUrl: bffBaseUrl,
            initialDarkTheme: initialDarkTheme,
            deepLinkUri: activeDeepLinkUri,
            deepLinkEventId: deepLinkEventId,
            offlinePreview: offlinePreview,
            accessTokenProvider: accessTokenProvider,
            refreshTokenProvider: refreshTokenProvider,
            extraHeaders: extraHeaders,
            certificatePins: certificatePins
        )
        .ignoresSafeArea(.container, edges: .all)
        .onOpenURL { url in
            if let resolved = resolveScreenId(from: url), !resolved.isEmpty {
                activeScreenId = resolved
                activeDeepLinkUri = url.absoluteString
                deepLinkEventId &+= 1
            }
        }
    }

    private func resolveScreenId(from url: URL) -> String? {
        if let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
           let queryScreen = components.queryItems?.first(where: { $0.name == "screen" })?.value?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !queryScreen.isEmpty {
            return queryScreen
        }
        let pathSegments = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
        if let screensIdx = pathSegments.firstIndex(of: "screens"),
           pathSegments.indices.contains(screensIdx + 1) {
            return pathSegments[screensIdx + 1]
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

// MARK: - 2. Apple Watch (`AbetaWatchKit.xcframework`)

#if canImport(SwiftUI) && os(watchOS)
import Foundation
import SwiftUI
import AbetaWatchKit

private struct HostWatchEquatableBox<Value: NSObject>: @unchecked Sendable, Equatable {
    let value: Value

    static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.value === rhs.value || lhs.value.isEqual(rhs.value)
    }
}

private final class HostWatchCancelHandle: @unchecked Sendable {
    private let lock = NSLock()
    private var onCancel: (() -> Void)?
    private var isCancelled: Bool = false

    init(_ onCancel: (() -> Void)? = nil) {
        self.onCancel = onCancel
    }

    func set(_ onCancel: @escaping () -> Void) {
        lock.lock()
        if isCancelled {
            lock.unlock()
            onCancel()
            return
        }
        self.onCancel = onCancel
        lock.unlock()
    }

    func cancel() {
        lock.lock()
        isCancelled = true
        let block = onCancel
        onCancel = nil
        lock.unlock()
        block?()
    }
}

private final class HostWatchLifecycle: @unchecked Sendable {
    let holder: WatchCompanionHostHolder
    private let ownsHolder: Bool
    private let lock = NSLock()
    private var stateCancel: (() -> Void)?
    private var connectivityCancel: (() -> Void)?
    private var isObserving: Bool = false
    private var isClosed: Bool = false

    init(holder: WatchCompanionHostHolder, ownsHolder: Bool) {
        self.holder = holder
        self.ownsHolder = ownsHolder
    }

    func startIfNeeded(
        makeHandles: () -> (state: () -> Void, connectivity: () -> Void)
    ) {
        lock.lock()
        if isClosed || isObserving {
            lock.unlock()
            return
        }
        isObserving = true
        lock.unlock()

        let handles = makeHandles()

        lock.lock()
        if isClosed || !isObserving {
            lock.unlock()
            handles.state()
            handles.connectivity()
            return
        }
        let prevState = stateCancel
        let prevConnectivity = connectivityCancel
        stateCancel = handles.state
        connectivityCancel = handles.connectivity
        lock.unlock()
        prevState?()
        prevConnectivity?()
    }

    func stop() {
        lock.lock()
        isObserving = false
        let prevState = stateCancel
        let prevConnectivity = connectivityCancel
        stateCancel = nil
        connectivityCancel = nil
        lock.unlock()
        prevState?()
        prevConnectivity?()
    }

    func close() {
        lock.lock()
        isObserving = false
        let prevState = stateCancel
        let prevConnectivity = connectivityCancel
        stateCancel = nil
        connectivityCancel = nil
        let shouldClose = ownsHolder && !isClosed
        isClosed = true
        lock.unlock()
        prevState?()
        prevConnectivity?()
        if shouldClose {
            holder.close()
        }
    }
}

@MainActor
final class AbetaWatchViewModel: ObservableObject {
    private let lifecycle: HostWatchLifecycle
    private var lastAppliedState: NSObject?

    private var holder: WatchCompanionHostHolder { lifecycle.holder }

    @Published var metrics: [WatchMetricGlance] = []
    @Published var cards: [WatchActionCard] = []
    @Published var titleText: String = "Abeta Watch"
    @Published var activeScreenId: String
    @Published var isOffline: Bool = false
    @Published var isLoading: Bool = true
    @Published var errorMessage: String? = nil
    @Published var toastMessage: String? = nil

    convenience init(bffBaseUrl: String? = nil, initialScreenId: String = "watch-status") {
        let createdHolder = WatchAppleFactoryKt.createAppleWatchCompanionHost(bffBaseUrl: bffBaseUrl)
        self.init(holder: createdHolder, ownsHolder: true, initialScreenId: initialScreenId)
    }

    init(
        holder: WatchCompanionHostHolder,
        ownsHolder: Bool = false,
        initialScreenId: String = "watch-status"
    ) {
        self.lifecycle = HostWatchLifecycle(holder: holder, ownsHolder: ownsHolder)
        self.activeScreenId = initialScreenId
        startObserving()
        holder.controller.loadScreen(screenId: initialScreenId)
    }

    deinit {
        lifecycle.close()
    }

    func startObserving() {
        lifecycle.startIfNeeded {
            let stateCancel = holder.observeUiState { [weak self] _ in
                DispatchQueue.main.async { [weak self] in
                    MainActor.assumeIsolated {
                        self?.syncFromControllerState()
                    }
                }
            }
            let connectivityCancel = holder.startConnectivityObservation()
            return (state: stateCancel, connectivity: connectivityCancel)
        }
        syncFromControllerState()
    }

    func stopObserving() {
        lifecycle.stop()
    }

    func stop() {
        stopObserving()
    }

    func loadScreen(_ screenId: String) {
        let trimmed = screenId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        activeScreenId = trimmed
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        holder.controller.loadScreen(screenId: trimmed)
        syncFromControllerState()
    }

    func loadScreenAsync(_ screenId: String) async {
        let trimmed = screenId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !Task.isCancelled else { return }
        activeScreenId = trimmed
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        _ = await holder.loadScreenAndAwaitReady(trimmed)
        guard !Task.isCancelled else {
            isLoading = false
            return
        }
        syncFromControllerState()
    }

    func refresh() {
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        holder.controller.refresh()
        syncFromControllerState()
    }

    /// SwiftUI `.refreshable` compatible `async`/`await` reload awaiting the next settled state.
    func refreshAsync() async {
        guard !Task.isCancelled else { return }
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        _ = await holder.refreshAndAwaitReady()
        guard !Task.isCancelled else {
            isLoading = false
            return
        }
        syncFromControllerState()
    }

    func trigger(_ action: ActionRef?) {
        guard let action else { return }
        holder.controller.onAction(action: action)
        syncFromControllerState()
    }

    func dismissToast() {
        holder.controller.dismissToast()
        toastMessage = nil
        lastAppliedState = holder.controller.uiState.value as? NSObject
    }

    func syncFromControllerState() {
        apply(state: holder.controller.uiState.value)
    }

    private func apply(state rawState: Any?) {
        if let incoming = rawState as? NSObject {
            if let previous = lastAppliedState,
               incoming === previous || incoming.isEqual(previous) {
                return
            }
            lastAppliedState = incoming
        } else {
            lastAppliedState = nil
        }

        switch rawState {
        case is WatchUiStateIdle, is WatchUiStateLoading:
            isLoading = true
            errorMessage = nil

        case let ready as WatchUiStateReady:
            isLoading = false
            errorMessage = nil
            titleText = ready.page.title
            activeScreenId = ready.page.pageId
            isOffline = ready.page.isOffline
            metrics = ready.page.metrics
            cards = ready.page.cards
            toastMessage = ready.activeToast ?? ready.page.lastFeedbackMessage

        case let failed as WatchUiStateError:
            isLoading = false
            errorMessage = failed.error.message

        default:
            break
        }
    }
}

struct AbetaWatchSduiView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var viewModel: AbetaWatchViewModel
    @State private var isViewVisible: Bool = false

    @MainActor
    init(bffBaseUrl: String? = nil, initialScreenId: String = "watch-status") {
        _viewModel = StateObject(
            wrappedValue: AbetaWatchViewModel(bffBaseUrl: bffBaseUrl, initialScreenId: initialScreenId)
        )
    }

    var body: some View {
        observeScenePhase(
            navigationContainer {
                Group {
                    if viewModel.isLoading && viewModel.metrics.isEmpty && viewModel.cards.isEmpty {
                        ProgressView("Loading…")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else if let errorMessage = viewModel.errorMessage {
                        errorStateView(message: errorMessage)
                    } else {
                        readyContentView
                    }
                }
                .navigationTitle(viewModel.titleText)
                .navigationBarTitleDisplayMode(.inline)
            }
        )
        .onAppear {
            isViewVisible = true
            if scenePhase != .background {
                viewModel.startObserving()
            }
        }
        .onDisappear {
            isViewVisible = false
            viewModel.stopObserving()
        }
    }

    @ViewBuilder
    private func observeScenePhase<Content: View>(_ content: Content) -> some View {
        if #available(watchOS 10.0, *) {
            content.onChange(of: scenePhase) { _, newPhase in
                handleScenePhaseChange(newPhase)
            }
        } else {
            content.onChange(of: scenePhase) { newPhase in
                handleScenePhaseChange(newPhase)
            }
        }
    }

    private func handleScenePhaseChange(_ newPhase: ScenePhase) {
        switch newPhase {
        case .background:
            viewModel.stopObserving()
        case .active:
            if isViewVisible {
                viewModel.startObserving()
            }
        default:
            break
        }
    }

    @ViewBuilder
    private func navigationContainer<Content: View>(
        @ViewBuilder content: () -> Content
    ) -> some View {
        if #available(watchOS 9.0, *) {
            NavigationStack {
                content()
            }
        } else {
            NavigationView {
                content()
            }
        }
    }

    private var readyContentView: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                if viewModel.isOffline {
                    Label("Offline · Cached", systemImage: "wifi.slash")
                        .font(.caption2)
                        .foregroundStyle(.orange)
                        .accessibilityLabel("Offline mode showing cached screen")
                }

                if let toast = viewModel.toastMessage, !toast.isEmpty {
                    Button {
                        viewModel.dismissToast()
                    } label: {
                        Text(toast)
                            .font(.caption2)
                            .foregroundStyle(.primary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .buttonStyle(.bordered)
                    .tint(.green)
                    .accessibilityLabel(toast)
                    .accessibilityHint("Tap to dismiss notification")
                }

                ForEach(viewModel.metrics, id: \.id) { metric in
                    HostWatchMetricRow(metric: metric) { action in
                        viewModel.trigger(action)
                    }
                    .equatable()
                }

                ForEach(viewModel.cards, id: \.id) { card in
                    HostWatchActionCardView(card: card) { action in
                        viewModel.trigger(action)
                    }
                    .equatable()
                }
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 4)
        }
        .refreshable {
            await viewModel.refreshAsync()
        }
    }

    private func errorStateView(message: String) -> some View {
        VStack(spacing: 8) {
            Text(message)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button("Retry") {
                viewModel.refresh()
            }
            .buttonStyle(.borderedProminent)
            .accessibilityLabel("Retry loading screen")
        }
        .padding()
    }
}

private struct HostWatchMetricRow: View, Equatable {
    private let metricBox: HostWatchEquatableBox<WatchMetricGlance>
    let onAction: (ActionRef?) -> Void

    var metric: WatchMetricGlance { metricBox.value }

    init(metric: WatchMetricGlance, onAction: @escaping (ActionRef?) -> Void) {
        self.metricBox = HostWatchEquatableBox(value: metric)
        self.onAction = onAction
    }

    nonisolated static func == (lhs: HostWatchMetricRow, rhs: HostWatchMetricRow) -> Bool {
        lhs.metricBox == rhs.metricBox
    }

    var body: some View {
        if let action = metric.onClick {
            Button {
                onAction(action)
            } label: {
                metricContent
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
        } else {
            metricContent
                .accessibilityElement(children: .combine)
        }
    }

    private var metricContent: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(metric.label)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(metric.value)
                .font(.headline)
                .foregroundStyle(.primary)
            if let fraction = metric.progressFraction {
                ProgressView(value: Double(max(0, min(1, fraction.floatValue))))
                    .tint(.accentColor)
            }
            if let progressLabel = metric.progressLabel {
                Text(progressLabel)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(8)
        .background(.quaternary, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

private struct HostWatchActionCardView: View, Equatable {
    private let cardBox: HostWatchEquatableBox<WatchActionCard>
    let onAction: (ActionRef?) -> Void

    var card: WatchActionCard { cardBox.value }

    init(card: WatchActionCard, onAction: @escaping (ActionRef?) -> Void) {
        self.cardBox = HostWatchEquatableBox(value: card)
        self.onAction = onAction
    }

    nonisolated static func == (lhs: HostWatchActionCardView, rhs: HostWatchActionCardView) -> Bool {
        lhs.cardBox == rhs.cardBox
    }

    var body: some View {
        if card.primaryActionLabel == nil,
           card.secondaryActionLabel == nil,
           let cardAction = card.primaryAction {
            Button {
                onAction(cardAction)
            } label: {
                actionCardContent(interactiveHeaderAction: nil)
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(.isButton)
        } else {
            let headerAction = card.primaryActionLabel == nil ? card.primaryAction : nil
            actionCardContent(interactiveHeaderAction: headerAction)
        }
    }

    private var headerContent: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 4) {
                Text(card.title)
                    .font(.headline)
                    .foregroundStyle(.primary)
                    .lineLimit(2)
                if let badge = card.badgeLabel {
                    Text(badge)
                        .font(.caption2)
                        .foregroundStyle(.green)
                }
            }
            if let subtitle = card.subtitle {
                Text(subtitle)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func actionCardContent(interactiveHeaderAction: ActionRef?) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            if let headerAction = interactiveHeaderAction {
                Button {
                    onAction(headerAction)
                } label: {
                    headerContent
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(.isButton)
            } else {
                headerContent
            }
            if let primaryLabel = card.primaryActionLabel {
                Button {
                    onAction(card.primaryAction)
                } label: {
                    Text(primaryLabel)
                        .font(.caption2)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .disabled(card.primaryAction == nil)
                .accessibilityLabel(primaryLabel)
            }
            if let secondaryLabel = card.secondaryActionLabel {
                Button {
                    onAction(card.secondaryAction)
                } label: {
                    Text(secondaryLabel)
                        .font(.caption2)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .disabled(card.secondaryAction == nil)
                .accessibilityLabel(secondaryLabel)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(8)
        .background(.quaternary, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

// MARK: - 3. Swift Concurrency (`async`/`await` + `AsyncStream`) Ergonomics

extension WatchCompanionHostHolder {
    /// Emits `WatchUiState` updates as a reactive, conflated, cancellation-aware Swift `AsyncStream`
    /// backed by `observeUiState(onChange:onComplete:)` with zero polling overhead.
    func uiStateStream() -> AsyncStream<WatchUiState> {
        AsyncStream(bufferingPolicy: .bufferingNewest(1)) { continuation in
            let cancelBox = HostWatchCancelHandle()
            continuation.onTermination = { _ in
                cancelBox.cancel()
            }
            let cancel = self.observeUiState(
                onChange: { state in
                    continuation.yield(state)
                },
                onComplete: {
                    continuation.finish()
                }
            )
            cancelBox.set(cancel)
        }
    }

    /// Triggers `loadScreen(screenId:)` and suspends until a settled `Ready` or `Error` state arrives.
    /// Cancelling the surrounding Swift task cancels the underlying Kotlin load job cleanly.
    func loadScreenAndAwaitReady(
        _ screenId: String = "watch-status"
    ) async -> WatchUiState {
        await awaitSettledLoad {
            self.startLoadScreen(screenId: screenId)
        }
    }

    /// Triggers `refresh()` and suspends until the refreshed screen settles (`Ready` or `Error`).
    /// Cancelling the surrounding Swift task cancels the underlying Kotlin refresh job cleanly.
    func refreshAndAwaitReady() async -> WatchUiState {
        await awaitSettledLoad {
            self.startRefresh()
        }
    }

    private func awaitSettledLoad(
        trigger: () -> () -> Void
    ) async -> WatchUiState {
        if Task.isCancelled {
            return (controller.uiState.value as? WatchUiState) ?? WatchUiStateIdle.shared
        }
        let loadCancel = HostWatchCancelHandle()
        return await withTaskCancellationHandler {
            let cancel = trigger()
            loadCancel.set(cancel)
            if Task.isCancelled {
                loadCancel.cancel()
                return (controller.uiState.value as? WatchUiState) ?? WatchUiStateIdle.shared
            }
            for await state in uiStateStream() {
                if Task.isCancelled { break }
                if state is WatchUiStateReady || state is WatchUiStateError {
                    return state
                }
            }
            return (controller.uiState.value as? WatchUiState) ?? WatchUiStateIdle.shared
        } onCancel: {
            loadCancel.cancel()
        }
    }
}
#endif
