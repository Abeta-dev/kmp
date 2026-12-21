# AGENTS.md — AI Coding Agent Guide for `abeta-dev/kmp`

This file provides routing, mandatory grounding order, architectural invariants, and verification gates for autonomous coding agents working in `abeta-dev/kmp`.

---

## 0. Mandatory Grounding Before Generation (Non-Negotiable)

Before proposing designs, editing code, or writing specs, every AI coding agent MUST follow this exact 6-step analysis order to stay 100% grounded in verified contracts and exact `file:line` symbol anchors:

```text
AGENTS.md → Architecture Docs (docs/architecture.md) → Flow Docs (docs/flows/*.md) → Pattern Docs (docs/patterns/*.md) → CodeGraph Symbols (docs/codegraph/INDEX.md & symbols.json / ./scripts/generate_codegraph.py --query <symbol>) → Source Reads Only for Verification
```

1. **`AGENTS.md`**: Confirm layer rules, wire-parity invariants, and owning skills/personas.
2. **Architecture Docs ([docs/architecture.md](docs/architecture.md))**: Verify target matrix, module boundaries, and DIP ports (plus [docs/local-database-room3.md](docs/local-database-room3.md) & [docs/sdui-wire-protocol.md](docs/sdui-wire-protocol.md) as needed).
3. **Flow Docs ([docs/flows/README.md](docs/flows/README.md), `docs/flows/*.md`)**: Trace end-to-end runtime sequences (screen load/cache/manifest, action dispatch & offline sync, SSE delta streaming, wearable & Apple/Android hosts).
4. **Pattern Docs ([docs/patterns/README.md](docs/patterns/README.md), `docs/patterns/*.md`)**: Follow canonical recipes for new atoms/snippets, OCP actions & OS bridges, Go BFF `pkg/sdui/{cache,server}`, and KMP HMPP/ABI/Room 3 patterns.
5. **CodeGraph Symbols ([docs/codegraph/INDEX.md](docs/codegraph/INDEX.md), [docs/codegraph/symbols.json](docs/codegraph/symbols.json))**: Resolve exact Kotlin, Go, and Swift symbols and `file:line` anchors instantaneously via `./scripts/generate_codegraph.py --query <symbol>` instead of blind repository grepping.
6. **Source Reads Only for Verification**: Open targeted source files and line ranges only to verify implementation details before editing. Never guess symbols or file paths. After adding/moving public APIs, regenerate CodeGraph (`./scripts/generate_codegraph.py`) and verify freshness (`./scripts/generate_codegraph.py --check`).

---

## 1. Agent Skill & Code Owner Routing Table

Load the matching `SKILL.md` and per-module Code Owner persona (`agents/owners/<module>-owner.md`) before planning or editing code in any area:

| Task Domain | Skill Path | Persona / Code Owner Reference |
| :--- | :--- | :--- |
| Monorepo navigation, cross-stack features, BOM setup | [skills/abeta-kmp-kit/SKILL.md](skills/abeta-kmp-kit/SKILL.md) | [agents/kmp-architect.md](agents/kmp-architect.md) |
| Repo usage, onboarding & `io.github.abeta-dev:bom` consumption | [skills/abeta-kmp-usage/SKILL.md](skills/abeta-kmp-usage/SKILL.md) | [agents/owners/bom-catalog-owner.md](agents/owners/bom-catalog-owner.md) |
| Demo & reference modules (`sample-app` 7-in-1 Super-App Showcase, `storybook` 21 stories / 37 atoms) | [skills/abeta-kmp-demo/SKILL.md](skills/abeta-kmp-demo/SKILL.md) | [agents/owners/sample-app-owner.md](agents/owners/sample-app-owner.md), [agents/owners/storybook-owner.md](agents/owners/storybook-owner.md) |
| Multi-OS platforms (Android, Wear OS, iOS, watchOS, macOS, Web) | [skills/abeta-kmp-platforms/SKILL.md](skills/abeta-kmp-platforms/SKILL.md) | [agents/owners/platforms-owner.md](agents/owners/platforms-owner.md), [agents/owners/core-owner.md](agents/owners/core-owner.md), [agents/owners/watch-companion-owner.md](agents/owners/watch-companion-owner.md) |
| Multiplatform local database (Room 3.0.3, SQLite drivers, schemas) | [skills/abeta-kmp-platforms/SKILL.md](skills/abeta-kmp-platforms/SKILL.md) | [agents/owners/database-owner.md](agents/owners/database-owner.md) |
| Design tokens, wire DTOs, stateless Compose atoms | [skills/abeta-kmp-atomic/SKILL.md](skills/abeta-kmp-atomic/SKILL.md) | [agents/atomic-designer.md](agents/atomic-designer.md), [agents/owners/ui-atoms-owner.md](agents/owners/ui-atoms-owner.md) |
| SDUI action decoders, handlers, `ActionRegistry`, dispatcher | [skills/abeta-kmp-actions/SKILL.md](skills/abeta-kmp-actions/SKILL.md) | [agents/action-engine-engineer.md](agents/action-engine-engineer.md), [agents/owners/action-engine-owner.md](agents/owners/action-engine-owner.md) |
| Go 1.26.0 SDUI BFF screens, `pkg/sdui/*`, `go-libs` handlers | [skills/abeta-kmp-bff/SKILL.md](skills/abeta-kmp-bff/SKILL.md) | [agents/bff-go-engineer.md](agents/bff-go-engineer.md), [agents/owners/bff-owner.md](agents/owners/bff-owner.md) |
| Architecture audits, PR review, Dependency Rule & BOM checks | [skills/abeta-kmp-architecture/SKILL.md](skills/abeta-kmp-architecture/SKILL.md) | [agents/solid-reviewer.md](agents/solid-reviewer.md) |
| Per-module Code Owner PR reviews (all 17 module owners) | [skills/abeta-kmp-module-review/SKILL.md](skills/abeta-kmp-module-review/SKILL.md) | [agents/owners/](agents/owners/) + [.github/CODEOWNERS](.github/CODEOWNERS) |
| CI/CD workflows, security gates & SemVer releases | [skills/abeta-kmp-cicd/SKILL.md](skills/abeta-kmp-cicd/SKILL.md) | [agents/owners/cicd-platform-owner.md](agents/owners/cicd-platform-owner.md) |

### Multi-IDE & Multi-Model Entrypoints
- **Claude Code**: `CLAUDE.md`, `.claude/settings.json`, `.claude/commands/`, `.claude/agents/`
- **Gemini / Antigravity**: `GEMINI.md`, `.gemini/settings.json`, `.geminiignore`, `.agent/rules/`, `.agent/workflows/`, `.antigravityignore`
- **Cursor**: `.cursor/rules/00-monorepo-core.mdc` .. `50-cicd-owners-skills.mdc`, `.cursorignore`
- **Android Studio / JetBrains Junie & AI**: `.junie/guidelines.md`, `.aiignore`, `GEMINI.md`
- **GitHub Copilot, Custom Agents & Codex**: `.github/copilot-instructions.md`, `.github/instructions/`, `.github/agents/` (`pr-reviewer`, `security-auditor`, `docs-sync`, `kmp-sdui-architect`), `.github/workflows/copilot-setup-steps.yml`, maintainer `/ai-review` (`.github/workflows/ai-pr-review.yml`), `AGENTS.md` (see [docs/ide-and-ai-setup.md](docs/ide-and-ai-setup.md))

---

## 2. Architectural Truth Gates (Non-Negotiable)

All changes MUST satisfy these invariants:

1. **Uncle Bob Dependency Rule (Strict Layering)**:
   - **Supported KMP Targets & Reference Host Glue**:
     - Headless/contract publishable modules (`core`, `state`, `analytics`, `database`, `sdui-contracts`, `action-engine`, `network`, `push`, `watch-companion`): native `android` `.aar` (`com.android.kotlin.multiplatform.library` `9.5.3`, `compileSdk = 37.2`, `minSdk = 24`), `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, and `wasmJs`.
     - Compose UI publishable modules (`design-tokens`, `ui-atoms`, `sdui-layout`): native `android` `.aar` (`compileSdk = 37.2`, `minSdk = 24`), `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, and `wasmJs`.
     - `storybook`: `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, and `wasmJs`.
     - `sample-app`: JVM Desktop & `--headless` CLI.
     - Published Maven Central artifacts (`io.github.abeta-dev:*:0.12.0`, **12** library modules + `bom` + `dependencies` = **14** artifacts) ship native `-android` `.aar` publications (`io.github.abeta-dev:<module>-android:0.12.0`) alongside `jvm`, `ios*`, `macosArm64`, `watchos*`, and `wasmJs`. Drop-in reference host glue lives under `kmp/platforms/` (`android/{AndroidPlatformBridgeFactory,AbetaAndroidHostActivity,AndroidDatabaseFactory}.kt`, `wearos/{WearCompanionHostActivity,WearSduiRenderer}.kt`, `apple/AbetaAppleHosts.swift` & `apple/Sources/{AbetaSduiSwiftUI,AbetaWatchSwiftUI}/`, `web/README.md`, `README.md`); Android/Wear apps call `AbetaAndroidContext.initialize(applicationContext)` once at startup so native `androidMain` actuals activate immediately.
   - **Layer 0** (`core`, `state`, `analytics`, `database`): zero dependencies on Layers 1–3. `core` owns OS, Voice, Desktop, Security & AI bridges/ports (`SecretScrubber`, `OnDeviceAiPorts` (`StreamingTextInferencePort`, `ModelOtaPreflightEvaluator`, `OcrAndMediaExtractionPort`), `CompanionMediaPorts` (`CameraCapturePort`, `DocumentScannerPort`, `BackgroundAudioRecorderPort`, `GeofenceMonitorPort`, `LanPeerDiscoveryPort`), `AbetaAndroidContext`, `PlatformCapabilities`/`currentPlatformCapabilities()`, `PlatformKind.{WATCHOS, WEAR_OS, LINUX_NATIVE, WINDOWS_NATIVE}`, `HapticEngine`/`HapticStyle`, `ClipboardPort`, `ExternalLauncherPort`, `SharePort`/`ShareRequest`, `ConnectivityMonitor`/`ConnectivityStatus`, `PermissionPort`, `LocationPort` w/ real `wasmJs` `navigator.geolocation`, `FilePickerPort` w/ real `jvm` AWT `FileDialog`, `macos` AppKit `NSOpenPanel`, & `wasmJs` `<input type="file">`, `PushNotificationPort`, `AudioCapturePort` w/ real `jvm` `javax.sound.sampled` 16 kHz PCM & live RMS telemetry, `SpeechToTextPort`, `DesktopSystemPort` w/ native `macosMain` AppKit `NSApp` dock badge / `NSWorkspace` System Settings / `requestUserAttention` & `jvm` desktop support, `LocaleFormatter`, `DeepLinkParser`/`DeepLinkTarget`, `SecureKeyValueStore` (`AndroidKeyStore` w/ file AES-256-GCM fallback on Android, `AppleKeychain` `SecItem*` w/ `NSLock` on Apple, `0600`/`0700` file-backed AES-256-GCM on JVM, `sessionStorage` on WasmJS), `BiometricAuthenticator` (`LAContext` on Apple), plus full native `androidMain` actuals for Clipboard, ExternalLauncher, Haptics, Connectivity, LocaleFormatter, and PlatformInfo). `state` (`SessionStore`, `DataStoreKeyValueStore`, `createDiskKeyValueStore`, `PreferenceStore`, `createSecurePersistentKeyValueStore(namespace)`, `FeatureFlagProvider`, `OfflineMutationQueue`, `BidirectionalLwwSyncEngine`, plus native `androidMain` `SharedPreferences`/`DataStore`/file actuals), `analytics`, and `database` (Room 3 `3.0.3` KMP SQLite database: `AbetaDatabase` schema **v2** w/ `MIGRATION_1_2`, `AbetaLocalDatabase`, `DatabaseKeyValueStore` (`ObservableKeyValueStore` adapter enabling opt-in Room 3 backing for `CachedScreenRepository`, `OfflineMutationQueue`, and `PersistentSessionStore` while keeping `sdui-layout` Room-free by default), `HybridRrfScorer` (cosine similarity, FTS5 sanitization, Reciprocal Rank Fusion), native `androidMain` Room 3 builder via `AbetaAndroidContext` + `BundledSQLiteDriver`, `cached_screens` incl. `pageVersion`/`appVersion`, `offline_mutations`, `key_value_records`, `sqlite-bundled:2.7.1`, `sqlite-web:2.7.1`, KSP `2.3.16` incl. `kspAndroid`, schema exports `1.json` & `2.json` under `kmp/database/schemas/` — see [docs/local-database-room3.md](docs/local-database-room3.md)) depend only on `core`.
   - **Layer 1** (`design-tokens`, `sdui-contracts`, `ui-atoms`): `design-tokens` owns all design tokens including `ResponsiveTokens.kt` (`WindowWidthClass`, `WindowHeightClass`, `DeviceFormFactor`, `AdaptiveLayoutMetrics`, `resolveAdaptiveLayoutMetrics`, `LocalAdaptiveLayoutMetrics`, `ProvideAdaptiveLayoutMetrics`) exposed via `ThemeTokens.adaptiveMetrics`. `sdui-contracts` owns all pure `@Serializable` wire DTOs (**29 Wire Atoms** incl. `StepperAtom`, `CountdownAtom` w/ `expires_at_epoch_ms`, `MediaPagerAtom`, & 12 `ExtendedAtoms.kt` primitives, **23 `SnippetTypes`** incl. `product_card`, `swipe_deck`/`search_bar`/`chip_group`, `nudge_bar`/`marquee_strip`/`order_tracker`, **`composed_block`** + **36 `ComposedNodeKind`s**, `custom_slot`, and `graph_canvas`, **6 `SnippetDeltaOp`s** (`append_text`, `patch_snippet_data`, `replace_snippet`, `insert_snippet`, `remove_snippet`, `update_page_meta`), `ScreenManifestResponse` w/ `sdui_schema_version`, `OsPermissionKind`, `ScreenLayoutMode`, `AdaptiveContracts.kt`, `PageResponse` versioning/streaming/adaptive fields, `MotionContracts.kt` + `AtomEnums.kt` with **7 Ambient `MotionLoopEffect`s** (`pulse`, `shimmer`, `wiggle`, `float`, `heartbeat`, `glow_ring`, `marquee` + `none`), `FloatingCartSpec` with free-delivery threshold nudge fields, `PaginationSpec`, `OverlayPresentation`, `TabItemSpec.title: String`; neither depends on other KMP modules). `ui-atoms` (**37 stateless Compose atoms** incl. `UiSurfaceCard`, `UiSwitch`, `UiCheckbox`, `UiSlider`, `UiAvatar`, `UiSkeleton`, animated `UiStepper`, live urgency `UiCountdown`, odometer `UiRollingCounter`, `UiMediaPager`, plus 12 extended atoms `UiRadioGroup`, `UiSelect`, `UiOtpInput`, `UiChip`, `UiSegmentedControl`, `UiRating`, `UiPrice`, `UiBadge`, `UiAlertBanner`, `UiStatTile`, `UiKeyValueRow`, real ISO/IEC 18004 `UiQrCode`, plus `UiUndoToast`, `UiInlineExpandableCard`, and `UiStreamingText` w/ linear-time `parseSafeInlineMarkdown`, plus `UiCelebrationOverlay`, `UiHapticFeedback.kt`, `MotionModifier.kt` + `MotionLoopModifiers.kt` incl. **7 Ambient `MotionLoopEffect`s**, `Modifier.pressBounce`, `Modifier.shakeOnError` honoring `ThemeTokens.motion.reducedMotion`) depends only on `design-tokens` and `sdui-contracts`. Layer 1 must NEVER depend on `core`, `action-engine`, `network`, or `sdui-layout`.
   - **Layer 2** (`action-engine`, `network`, `push`): `action-engine` (**18 built-in `ActionTypes`** incl. `open_url`, `share`, `request_permission`, `biometric_auth`, `trigger_feedback` + `ActionOutcome.*`, bounded `DispatchBudget`) depends only on `core` and `sdui-contracts`; `network` (`HttpClientFactory`, `KtorHttpTransport` with HTTP/2 ALPN, Brotli `br`, `If-None-Match`/`304`, `SseTransport`/`KtorSseTransport`, `CsrfTokenProvider` + single `403` retry, `NetworkConfig.appVersion` -> `X-Client-App-Version`, bearer refresh, validated `sha256/` `CertificatePinMatcher` for Android/JVM OkHttp (`PlatformHttpEngine.android.kt` & `.jvm.kt`) & Apple Darwin `NSURLSession` across iOS, macOS, and watchOS, plus pure-Kotlin `HmacRequestSigner` (`signRequest`, `verifyRequest`, `constantTimeEquals`) and `RouteFailoverResolver`) depends only on `core`; `push` (`PushGateway`, `HttpPushGateway`, `PushCoordinator`, `PushClickPathSanitizer`, `AndroidPushChannelHelper`, `ApplePushTokenFormatter`, `DesktopNotificationStreamBridge`) depends only on `core` and `network` (zero Compose or direct Ktor imports). None of Layer 2 may depend on `ui-atoms`, `sdui-layout`, `watch-companion`, `sample-app`, or `storybook`.
   - **Layer 3** (`sdui-layout`, `watch-companion`, `storybook`, `sample-app`): `sdui-layout` orchestrates Layer 0–2 modules while staying Room-free by default (opt-in Room 3 via `DatabaseKeyValueStore` in `io.github.abeta-dev:database`): `LayoutController` with `observeConnectivity`, `handleDeepLink`, `isOffline`, `applyDeltaPatch`/`observeStream`, `errorShakeSequence`, `dismissFeedback()`, `SduiLayoutViewModel` + `SavedState`, `PlatformBridgeBundle.createPlatformDefault()` (wiring native OS bridges incl. `DesktopSystemPort`, `FilePickerPort`, `AudioCapturePort`, `LocationPort`), `PlatformBridgeOutcomeExecutor`, `AdaptiveScreenContainers.kt`, **23 snippet renderers** via `BuiltInSnippetModule` incl. `NudgeBar`, `MarqueeStrip`, `OrderTracker`, **`ComposedBlock`** w/ **36 `ComposedNodeKind`s**, `CustomSlot` + `CustomSlotRegistry`, and `GraphCanvas`, `FloatingCartDockHost` w/ free-delivery threshold nudge + `PageCartCalculator`, `UiCelebrationOverlay`, rich SDUI `ModalBottomSheet` & `AlertDialog`, `PullToRefreshBox`, `SkeletonScreenPlaceholder`, `loadMore()`, `CachedScreenRepository` (`VERSION_GATED`, `304`, `/manifest`), `RemoteBffAnalyticsTracker`, `OfflineActionCoordinator`, `KtorImageRenderer` (w/ native `androidMain` `BitmapFactory` decoder), `createSduiKoinModule`, `SduiHostedRoot`, iOS `createSduiViewController` + `AbetaSduiKit.xcframework`, macOS Cocoa `launchMacOsSduiWindow`, `SduiScreenComposeTest`; `watch-companion` provides headless wearable orchestration (`WatchGlanceModels.kt`, `WatchScreenMapper`, `RemoteWatchPageSource` w/ ETag/304 cache, `WatchRemoteApiCallExecutor`, `WatchCompanionController`, `createWatchCompanionModule`, `createAppleWatchCompanionHost`, `AbetaWatchKit.xcframework`, depending only on `core`, `state`, `analytics`, `sdui-contracts`, `action-engine`, `network`—no Compose UI, opt-in Room 3 via `database`); `storybook` provides **21 interactive stories across 5 categories** (`LIVE_DEMOS`, `FOUNDATIONS`, `ATOMS` — 8 stories covering all **34** atoms, `SNIPPETS` — `"All 23 Snippets"`, `PLAYGROUND`, featuring **Live 7-in-1 Super-App Demos** `super-app-demos`, `ResponsiveAndBridgesStory` w/ `Voice & Desktop OS Bridges`, `DiscoveryAndSearchStory`, **Animation & Nudges Lab** `animation-nudges`, **Atomic Snippet Crafter** `snippet-crafter`, **End-to-End App Journeys** `e2e-journeys`, and `LiveBffStory`, `launchStorybookMacOsWindow`, `AbetaStorybookKit.xcframework`, `StorybookComposeTest`); `sample-app` binds concrete implementations (**7-in-1 Super-App Showcase Launcher** featuring **Abeta Fresh**, **Abeta Bites**, **Abeta Pulse**, **Abeta Mart**, **Abeta Spark**, **Abeta Trade**, and **Abeta Pay** + core reference screens + `watch-status`, `--headless`, `--verticals`, `--bff-url`).
   - **Go BFF (`bff/` — `bff@v0.11.3`)**: strict Clean Architecture (`internal/handler` -> `internal/usecase` -> `internal/domain` <- `internal/infra`), exporting **8 packages** under `pkg/sdui/`: `actions` (**18 Action Types**), `analytics`, `atoms` (**29 Wire Atoms** incl. `MediaPagerAtom` & `CountdownAtom.ExpiresAtEpochMs`, **7 Ambient `MotionLoopEffect`s**), `cache` (`UpstreamCachedScreenRepository` w/ `singleflight`, prefix/tag/all invalidation, O(1) `BuildManifest`), `molecules`, `server` (fail-closed `CORSMiddleware`, `private, no-cache` `ETagMiddleware` honoring `page.ETag` & version headers, pooled `CompressionMiddleware`, per-router `JWTAuthMiddleware`, `HTTPUpstreamFetcher`, `StreamProvider`), `snippets` (**23 Snippet Types** incl. `composed_block` w/ **36 `ComposedNodeKind`s**, `custom_slot`, `graph_canvas`, **6 `SnippetDeltaOp`s**), and `theming`. Serves **12 built-in screens** in `InMemoryScreenRepository` (`home`, `catalog`, `containers`, `profile`, `form-demo`, `fresh-home`, `store-home`, `watch-status`, `pay-home`, `pay-transfer`, `pay-cards`, `pay-receipt`) across live routes `/healthz`, `/readyz`, `/metrics`, `/openapi.json`, `/docs`, `/api/v1/screens`, `/api/v1/manifest`, `/api/v1/screens/manifest`, `/api/v1/screens/:screenId`, `/api/v1/streams/:streamId` (SSE w/ `Last-Event-ID` & `204` catch-up), `POST /api/v1/actions/execute`, `POST /api/v1/orders/express`, `POST /api/v1/pay/transfer`, `GET /api/v1/catalog/tokens`, `POST /api/v1/analytics/events`, and `GET /api/v1/analytics/summary`.
2. **Atomic / Action Separation**:
   - `sdui-contracts` defines only pure serializable wire references (`ActionRef`, `ValidationRuleContract`, `TrackingContract`).
   - `ui-atoms` renders **37 stateless Compose atoms** (`UiText`, `UiIcon`, `UiTag`, `UiButton`, `UiImage`, `UiTextField`, `UiDivider`, `UiSpacer`, `UiProgress`, `UiSurfaceCard`, `UiSwitch`, `UiCheckbox`, `UiSlider`, `UiAvatar`, `UiSkeleton`, `UiStepper`, `UiCountdown`, `UiRollingCounter`, `UiMediaPager`, `UiRadioGroup`, `UiSelect`, `UiOtpInput`, `UiChip`, `UiSegmentedControl`, `UiRating`, `UiPrice`, `UiBadge`, `UiAlertBanner`, `UiStatTile`, `UiKeyValueRow`, ISO/IEC 18004 `UiQrCode`, `UiUndoToast`, `UiInlineExpandableCard`, `UiStreamingText`), plus `UiCelebrationOverlay`, `UiHapticFeedback.kt`, and `MotionModifier.kt` + `MotionLoopModifiers.kt` (**7 Ambient `MotionLoopEffect`s**, `Modifier.pressBounce`, `Modifier.shakeOnError`), and emits `ActionRef` callbacks (`onAction: (ActionRef) -> Unit`). It NEVER imports `core`, `ActionHandler`, `ActionDispatcher`, or Ktor.
   - `action-engine` implements Open/Closed (`OCP`) registration via `ActionPayloadDecoder` / `ActionDecoderRegistry`, `ActionHandler` / `ActionRegistry`, and `DefaultActionDispatcher`. No monolithic `when (actionType)` switch inside UI or core layers.
3. **Gradle BOM, Catalog & ABI Discipline**:
   - Declare all external dependency versions in `kmp/dependencyManagement/gradle/libs.versions.toml` and internal coordinates in `kmp/dependencyManagement/gradle/internal.versions.toml`.
   - Never hardcode dependency versions inside module `build.gradle.kts` files.
   - Register every publishable module in `kmp/kmp-bom/build.gradle.kts`, `kmp/build.gradle.kts` (`publishableModules`), and `kmp/settings.gradle.kts` (`moduleMappings` for `abeta.kmpLocalBuild`).
   - Maintain public ABI descriptors via Binary Compatibility Validator (`./gradlew apiDump` / `apiCheck`) across all **12 publishable KMP library modules** (`core`, `state`, `analytics`, `database`, `design-tokens`, `sdui-contracts`, `ui-atoms`, `action-engine`, `network`, `push`, `sdui-layout`, `watch-companion` + `bom` + `dependencies` = **14 Maven Central artifacts**; Android+JVM KMP modules store BCV baselines under `kmp/<module>/api/jvm/<module>.api`). See [docs/publishing-and-hosting.md](docs/publishing-and-hosting.md) for Maven Central (`io.github.abeta-dev:*:0.12.0` incl. native `*-android` `.aar` artifacts), Cloudsmith Open Source, 4-product SwiftPM (`Abeta-dev/kmp-spm` `0.12.0`: `AbetaSduiKit`, `AbetaWatchKit`, `AbetaSduiSwiftUI`, `AbetaWatchSwiftUI`), and Go proxy (`bff@v0.11.3`) releases.
4. **Zero Legacy Brand Leaks & Zero Machine-Specific Paths**:
   - Strictly use `abeta-dev`, `io.github.abeta-dev` (Maven), `github.com/abeta-dev/kmp`, and `dev.abeta.kmp` (Kotlin packages).
   - Never introduce machine-specific absolute paths (e.g., home directory paths) into committed code, docs, scripts, or workflows.
   - Run `./scripts/check_brand_hygiene.sh` before concluding any task.
5. **1:1 Wire Protocol Parity**:
   - Any schema change in `kmp/sdui-contracts` or `kmp/action-engine` (`ActionTypes`, payloads) MUST have a matching change in `bff/pkg/sdui/*` and all **11** golden JSON parity tests in `bff/testdata/golden/` (`home_screen.json`, `form_screen.json`, `action_batch.json`, `containers_screen.json`, `store_home.json`, `interactive_screen.json`, `nudges_and_composed_screen.json`, `extended_atoms_screen.json`, `express_molecules_and_analytics_screen.json`, `streaming_and_versioned_screen.json`, `spatial_custom_and_graph_screen.json`).
6. **PR Freshness Guardrails (Storybook, Docs, `llms*.txt`, CodeGraph, Knowledge Graph & `/impeccable`)**:
   - Every PR MUST pass `./scripts/check_docs_and_llms_freshness.py` (invoked automatically by `./scripts/check_architecture_and_owners.sh` on every PR and release) and follow `.github/PULL_REQUEST_TEMPLATE.md`:
     - Deep code, security, concurrency, and performance review across all changed modules.
     - `/impeccable` review: `impeccable doctor --json` (`0` findings), `impeccable detect --json --changed` (`0` findings), and native Compose/SwiftUI accessibility + WCAG AA contrast audit for any UI changes.
     - Keep `kmp/storybook/` (every public `Ui*` atom & snippet showcased interactively), `llms.txt`, `llms-full.txt`, `docs/site/index.html`, `PRODUCT.md`, `DESIGN.md`, `.impeccable/design.json`, `CHANGELOG.md`, `wiki/`, `docs/flows/`, `docs/patterns/`, `skills/`, `agents/`, and all `.md`/`.mdc` docs strictly synchronized with `kmp/gradle.properties`, `libs.versions.toml`, `internal.versions.toml`, `bff/go.mod`, actual UI atom counts, and `docs/codegraph/symbols.json`.
     - Regenerate deterministic CodeGraph (`./scripts/generate_codegraph.py` & `--check`) and refresh local Knowledge Graph (`graphify-out/`, gitignored) on structural or public API changes.

---

## 3. Verification Commands

Run only the checks relevant to your changes—or the full suite before release/PRs:

```bash
# 1. Brand hygiene, architecture / module-owner / wire-parity / docs+Storybook+llms freshness, & CodeGraph gates
./scripts/check_brand_hygiene.sh
./scripts/check_architecture_and_owners.sh
./scripts/check_docs_and_llms_freshness.py
./scripts/generate_codegraph.py --check

# 2. KMP formatting, static analysis, ABI apiCheck, compilation & tests (Java 21, Gradle 9.9.4)
(cd kmp && ./gradlew check)

# 3. Sample app headless smoke check (home, form-demo, containers, store-home + celebration)
(cd kmp && ./gradlew :sample-app:run --args="--headless")

# 4. Binary Compatibility Validator dump & Dokka v2 HTML docs
(cd kmp && ./gradlew apiDump)
(cd kmp && ./gradlew :core:dokkaGenerateHtml) # or ./gradlew dokkaGenerateHtml

# 5. Storybook (Desktop JVM & WasmJS) and Apple XCFrameworks
(cd kmp && ./gradlew :storybook:run)
(cd kmp && ./gradlew :storybook:wasmJsBrowserDevelopmentRun)
(cd kmp && ./gradlew :sdui-layout:assembleAbetaSduiKitXCFramework :watch-companion:assembleAbetaWatchKitXCFramework :storybook:assembleAbetaStorybookKitXCFramework)

# 6. Go BFF vet & race-enabled unit/golden tests (Go 1.26.0)
(cd bff && go vet ./... && go test -race -cover ./...)

# 7. Full monorepo gate
./scripts/verify_all.sh
```

> **Honesty Rule**: Never claim a build, lint, or test suite passed unless you executed it after your final edit and directly observed its passing output.
