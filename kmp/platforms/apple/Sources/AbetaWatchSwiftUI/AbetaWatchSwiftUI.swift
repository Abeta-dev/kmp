#if canImport(SwiftUI) && os(watchOS)
import Foundation
import SwiftUI
import AbetaWatchKit

// MARK: - Concurrency & Lifecycle Helpers

private struct WatchEquatableBox<Value: NSObject>: @unchecked Sendable, Equatable {
    let value: Value

    static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.value === rhs.value || lhs.value.isEqual(rhs.value)
    }
}

private final class WatchCancelHandle: @unchecked Sendable {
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

private final class WatchObservationLifecycle: @unchecked Sendable {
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

// MARK: - Theme Configuration

/// Visual theme tokens allowing Apple Watch & companion SwiftUI hosts to customize
/// `AbetaWatchSduiView`, `AbetaWatchMetricRow`, and `AbetaWatchActionCardView`.
public struct AbetaWatchTheme: Sendable, Equatable {
    public let accentColor: Color
    public let offlineTint: Color
    public let toastTint: Color
    public let badgeColor: Color
    public let cardCornerRadius: CGFloat
    public let itemSpacing: CGFloat
    public let cardPadding: CGFloat
    public let contentHorizontalPadding: CGFloat
    public let contentVerticalPadding: CGFloat

    public init(
        accentColor: Color = .accentColor,
        offlineTint: Color = .orange,
        toastTint: Color = .green,
        badgeColor: Color = .green,
        cardCornerRadius: CGFloat = 10,
        itemSpacing: CGFloat = 8,
        cardPadding: CGFloat = 8,
        contentHorizontalPadding: CGFloat = 6,
        contentVerticalPadding: CGFloat = 4
    ) {
        self.accentColor = accentColor
        self.offlineTint = offlineTint
        self.toastTint = toastTint
        self.badgeColor = badgeColor
        self.cardCornerRadius = cardCornerRadius
        self.itemSpacing = itemSpacing
        self.cardPadding = cardPadding
        self.contentHorizontalPadding = contentHorizontalPadding
        self.contentVerticalPadding = contentVerticalPadding
    }

    /// Default watchOS-tuned compact spacing and semantic color palette.
    public static let `default` = AbetaWatchTheme()
}

// MARK: - View Model

/// Observable SwiftUI view model wrapping `AbetaWatchKit`'s `WatchCompanionHostHolder`
/// and bridging Kotlin `StateFlow<WatchUiState>` reactively via `observeUiState`.
@MainActor
public final class AbetaWatchViewModel: ObservableObject {
    private let lifecycle: WatchObservationLifecycle
    private var lastAppliedState: NSObject?

    private var holder: WatchCompanionHostHolder { lifecycle.holder }

    @Published public private(set) var metrics: [WatchMetricGlance] = []
    @Published public private(set) var cards: [WatchActionCard] = []
    @Published public private(set) var titleText: String = "Abeta Watch"
    @Published public private(set) var activeScreenId: String
    @Published public private(set) var isOffline: Bool = false
    @Published public private(set) var isLoading: Bool = true
    @Published public private(set) var errorMessage: String? = nil
    @Published public private(set) var toastMessage: String? = nil

    /// Creates a self-contained watch view model backed by `WatchAppleFactoryKt.createAppleWatchCompanionHost`.
    /// Pass `bffBaseUrl: nil` to use the built-in offline starter screen for simulator previews.
    public convenience init(
        bffBaseUrl: String? = nil,
        initialScreenId: String = "watch-status"
    ) {
        let createdHolder = WatchAppleFactoryKt.createAppleWatchCompanionHost(bffBaseUrl: bffBaseUrl)
        self.init(holder: createdHolder, ownsHolder: true, initialScreenId: initialScreenId)
    }

    /// Creates a watch view model from a pre-configured `WatchCompanionHostHolder` (for custom TLS pins or DI).
    /// Set `ownsHolder` to `true` only when this view model should close `holder` upon deallocation.
    public init(
        holder: WatchCompanionHostHolder,
        ownsHolder: Bool = false,
        initialScreenId: String = "watch-status"
    ) {
        self.lifecycle = WatchObservationLifecycle(holder: holder, ownsHolder: ownsHolder)
        self.activeScreenId = initialScreenId
        startObserving()
        holder.controller.loadScreen(screenId: initialScreenId)
    }

    deinit {
        lifecycle.close()
    }

    /// Starts (or restarts) reactive UI state and connectivity observations.
    /// Safe to call repeatedly across `.onAppear` and foreground `scenePhase` transitions.
    public func startObserving() {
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

    /// Pauses active state and connectivity observations without closing the host holder.
    /// Call `startObserving()` to resume when returning to the screen or foreground.
    public func stopObserving() {
        lifecycle.stop()
    }

    /// Cancels active state and connectivity observations without closing the host holder.
    public func stop() {
        stopObserving()
    }

    /// Loads another SDUI watch screen by identifier.
    public func loadScreen(_ screenId: String) {
        let trimmed = screenId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        activeScreenId = trimmed
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        holder.controller.loadScreen(screenId: trimmed)
        syncFromControllerState()
    }

    /// Loads another SDUI watch screen and suspends until a settled `Ready` or `Error` state arrives.
    public func loadScreenAsync(_ screenId: String) async {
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

    /// Reloads the currently active watch screen.
    public func refresh() {
        lastAppliedState = nil
        isLoading = true
        errorMessage = nil
        holder.controller.refresh()
        syncFromControllerState()
    }

    /// SwiftUI `.refreshable`-compatible `async`/`await` reload awaiting the next settled state.
    public func refreshAsync() async {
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

    /// Dispatches a wearable `ActionRef` tap through `WatchCompanionController`.
    public func trigger(_ action: ActionRef?) {
        guard let action else { return }
        holder.controller.onAction(action: action)
        syncFromControllerState()
    }

    /// Dismisses the active transient toast message.
    public func dismissToast() {
        holder.controller.dismissToast()
        toastMessage = nil
        lastAppliedState = holder.controller.uiState.value as? NSObject
    }

    /// Synchronously pulls the latest snapshot from `WatchCompanionController.uiState`.
    public func syncFromControllerState() {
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

// MARK: - Root SwiftUI View

/// Plug-and-play SwiftUI root view rendering SDUI watch screens powered by `AbetaWatchKit`.
/// Supports metrics, 1-tap action cards, offline cache indicator, `.refreshable` pull-to-refresh,
/// error retry state, scene-phase observation pausing, and dismissible toast notifications.
public struct AbetaWatchSduiView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var viewModel: AbetaWatchViewModel
    @State private var isViewVisible: Bool = false
    private let theme: AbetaWatchTheme

    @MainActor
    public init(
        bffBaseUrl: String? = nil,
        initialScreenId: String = "watch-status",
        theme: AbetaWatchTheme = .default
    ) {
        _viewModel = StateObject(
            wrappedValue: AbetaWatchViewModel(
                bffBaseUrl: bffBaseUrl,
                initialScreenId: initialScreenId
            )
        )
        self.theme = theme
    }

    @MainActor
    public init(
        viewModel: @autoclosure @escaping () -> AbetaWatchViewModel,
        theme: AbetaWatchTheme = .default
    ) {
        _viewModel = StateObject(wrappedValue: viewModel())
        self.theme = theme
    }

    public var body: some View {
        observeScenePhase(
            navigationContainer {
                contentBody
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

    @ViewBuilder
    private var contentBody: some View {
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

    private var readyContentView: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.itemSpacing) {
                if viewModel.isOffline {
                    Label("Offline · Cached", systemImage: "wifi.slash")
                        .font(.caption2)
                        .foregroundStyle(theme.offlineTint)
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
                    .tint(theme.toastTint)
                    .accessibilityLabel(toast)
                    .accessibilityHint("Tap to dismiss notification")
                }

                ForEach(viewModel.metrics, id: \.id) { metric in
                    AbetaWatchMetricRow(metric: metric, theme: theme) { action in
                        viewModel.trigger(action)
                    }
                    .equatable()
                }

                ForEach(viewModel.cards, id: \.id) { card in
                    AbetaWatchActionCardView(card: card, theme: theme) { action in
                        viewModel.trigger(action)
                    }
                    .equatable()
                }
            }
            .padding(.horizontal, theme.contentHorizontalPadding)
            .padding(.vertical, theme.contentVerticalPadding)
        }
        .refreshable {
            await viewModel.refreshAsync()
        }
    }

    private func errorStateView(message: String) -> some View {
        VStack(spacing: theme.itemSpacing) {
            Text(message)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button("Retry") {
                viewModel.refresh()
            }
            .buttonStyle(.borderedProminent)
            .tint(theme.accentColor)
            .accessibilityLabel("Retry loading screen")
        }
        .padding()
    }
}

// MARK: - Reusable Building Blocks

/// Reusable SwiftUI glance metric row rendering a `WatchMetricGlance` with optional linear progress.
public struct AbetaWatchMetricRow: View, Equatable {
    private let metricBox: WatchEquatableBox<WatchMetricGlance>
    public let theme: AbetaWatchTheme
    public let onAction: (ActionRef?) -> Void

    public var metric: WatchMetricGlance { metricBox.value }

    public init(
        metric: WatchMetricGlance,
        theme: AbetaWatchTheme = .default,
        onAction: @escaping (ActionRef?) -> Void = { _ in }
    ) {
        self.metricBox = WatchEquatableBox(value: metric)
        self.theme = theme
        self.onAction = onAction
    }

    public nonisolated static func == (lhs: AbetaWatchMetricRow, rhs: AbetaWatchMetricRow) -> Bool {
        lhs.metricBox == rhs.metricBox && lhs.theme == rhs.theme
    }

    public var body: some View {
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
                    .tint(theme.accentColor)
            }
            if let progressLabel = metric.progressLabel {
                Text(progressLabel)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(theme.cardPadding)
        .background(
            .quaternary,
            in: RoundedRectangle(cornerRadius: theme.cardCornerRadius, style: .continuous)
        )
    }
}

/// Reusable SwiftUI action card rendering a `WatchActionCard` with optional badge, subtitle, and CTAs.
public struct AbetaWatchActionCardView: View, Equatable {
    private let cardBox: WatchEquatableBox<WatchActionCard>
    public let theme: AbetaWatchTheme
    public let onAction: (ActionRef?) -> Void

    public var card: WatchActionCard { cardBox.value }

    public init(
        card: WatchActionCard,
        theme: AbetaWatchTheme = .default,
        onAction: @escaping (ActionRef?) -> Void = { _ in }
    ) {
        self.cardBox = WatchEquatableBox(value: card)
        self.theme = theme
        self.onAction = onAction
    }

    public nonisolated static func == (lhs: AbetaWatchActionCardView, rhs: AbetaWatchActionCardView) -> Bool {
        lhs.cardBox == rhs.cardBox && lhs.theme == rhs.theme
    }

    public var body: some View {
        if card.primaryActionLabel == nil,
           card.secondaryActionLabel == nil,
           let cardAction = card.primaryAction {
            Button {
                onAction(cardAction)
            } label: {
                cardContent(interactiveHeaderAction: nil)
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(.isButton)
        } else {
            let headerAction = card.primaryActionLabel == nil ? card.primaryAction : nil
            cardContent(interactiveHeaderAction: headerAction)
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
                        .foregroundStyle(theme.badgeColor)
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

    private func cardContent(interactiveHeaderAction: ActionRef?) -> some View {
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
                .tint(theme.accentColor)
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
        .padding(theme.cardPadding)
        .background(
            .quaternary,
            in: RoundedRectangle(cornerRadius: theme.cardCornerRadius, style: .continuous)
        )
    }
}

// MARK: - Swift Concurrency Extensions

public extension WatchCompanionHostHolder {
    /// Emits `WatchUiState` updates as a reactive, conflated, cancellation-aware Swift `AsyncStream`
    /// backed by `observeUiState(onChange:onComplete:)` with zero polling overhead.
    func uiStateStream() -> AsyncStream<WatchUiState> {
        AsyncStream(bufferingPolicy: .bufferingNewest(1)) { continuation in
            let cancelBox = WatchCancelHandle()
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
        let loadCancel = WatchCancelHandle()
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
