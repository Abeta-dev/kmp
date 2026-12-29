# Changelog

All notable changes to **Abeta KMP Kit (`abeta-dev/kmp`)** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

---

## [0.14.0] / [bff/v0.12.0] - 2026-12-29

> KMP Kit **`v0.14.0`** (12 publishable modules + BOM + Version Catalog = 14 Maven Central artifacts, 4 Apple SwiftPM products) paired with Go BFF **`bff@v0.12.0`** (`APP_VERSION=0.14.0`). Security fixes from the Dec 28 review. Several defaults change; each breaking change has a migration line.

### Breaking Changes & Migration

- **Hosted SDUI roots need a BFF URL or an explicit offline preview (`kmp/sdui-layout`, `kmp/platforms/apple`)**: `SduiHostedRoot(...)`, `createSduiViewControllerHandle(...)`, legacy `createSduiViewController(...)`, `launchMacOsSduiWindow(...)`, and the `AbetaIosSduiScreenView` / `AbetaIosRootAppView` SwiftUI wrappers now throw `IllegalArgumentException` when `bffBaseUrl` is blank, instead of silently rendering offline demo screens.
  - *Migration*: pass a real `bffBaseUrl`, or pass `offlinePreview = true` (Swift: `offlinePreview: true`) for previews and demos.
- **Android secure storage fails loudly without `AbetaAndroidContext` (`kmp/core`)**: on a device or emulator, `createSecureKeyValueStore(...)` (and anything built on it, such as `PlatformBridgeBundle.createPlatformDefault()` and `createSecurePersistentKeyValueStore(...)`) now throws `IllegalStateException` if `AbetaAndroidContext.initialize(context)` has not run. It no longer falls back to a software-key AES file store in the cache directory with the key stored beside the data. Plain-JVM Android host unit tests keep the file fallback.
  - *Migration*: call `AbetaAndroidContext.initialize(applicationContext)` in `Application.onCreate()` (the reference `AbetaAndroidHostActivity` / `WearCompanionHostActivity` already do).
- **`BidirectionalLwwSyncEngine.merge(..., stampOriginDeviceId = true)` by default (`kmp/state`)**: incoming envelopes now get `originDeviceId = deviceId` (when `deviceId` is non-blank) before tie-breaking and echo suppression, the same default that open go-libs PR #129 proposes for `deltasync` (not merged yet; until it is, go-libs `deltasync` still defaults to no stamping). The hidden binary-compatibility overload follows the same default.
  - *Migration*: pass `stampOriginDeviceId = false` only when merging records relayed from a trusted peer that already set `originDeviceId`.
- **Go BFF JWTs must carry `exp` (`bff/pkg/sdui/server`)**: `JWTAuthMiddleware` rejects tokens without an expiration claim.
  - *Migration*: mint tokens with `exp` (as `GenerateHS256Token` already does); optionally set `JWT_ISSUER` / `JWT_AUDIENCE` (see below).
- **ABI changes (source-compatible for Kotlin callers using named/default arguments)**: `PersistentSessionStore` constructor gains `transientKeys`, `writeScope`, `writeDebounceMillis`; `SessionStore` gains a default `markTransient(keys)`; `TextFieldAtom` gains `sensitive`; `OfflineQueueStatus` gains `quarantinedStorageKey`; `createSduiKoinModule` gains `authTokenProvider` and `defaultHeaders`; `SduiHostedRoot` gains `authTokenProvider`, `extraHeaders`, `certificatePins`, `offlinePreview`. BCV baselines (`kmp/{state,sdui-contracts,sdui-layout,network}/api/jvm/*.api`) are updated.

### Security

- **Sensitive SDUI form values are never persisted (`kmp/state`, `kmp/sdui-contracts`, `kmp/sdui-layout`, `bff/pkg/sdui/atoms`)**:
  - `LayoutController` registers password fields (`keyboard_type: "password"`), every `OtpInputAtom`, and text fields with the new `TextFieldAtom.sensitive` wire flag (Go: `atoms.TextFieldAtom.Sensitive`, JSON `sensitive`, omitted when false) through `SessionStore.markTransient`. Their values stay in memory for action dispatch but are never written to the disk session store (and are scrubbed from it if an older build wrote them).
  - `SduiLayoutViewModel.saveStateTo` / `snapshotState` (via `LayoutController.currentFormValuesSnapshot`) exclude the same fields from Android `SavedState`, and sensitive values restored from an older build's `SavedState` are dropped.
  - `PersistentSessionStore` adds `transientKeys`, `markTransient`, `flush()`, and optional `writeScope` / `writeDebounceMillis` (default `250` ms) that coalesce per-keystroke writes off the caller's thread. `createSduiKoinModule` wires it on an I/O-dispatcher scope and flushes on Koin close.
- **Hosted roots accept auth, headers, and certificate pins (`kmp/sdui-layout`, `kmp/platforms/apple`)**: `SduiHostedRoot` / `launchMacOsSduiWindow` take `authTokenProvider`, `extraHeaders`, and `certificatePins`; iOS `createSduiViewControllerHandle` and the SwiftUI wrappers take `accessTokenProvider` / `refreshTokenProvider` closures (Swift cannot implement Kotlin `suspend` functions), `extraHeaders`, and `certificatePins`. They are passed to `createSduiKoinModule(authTokenProvider = ..., defaultHeaders = ..., certificatePins = ...)` and on to `HttpClientFactory` / `NetworkConfig` (same-origin bearer auth with 401 refresh, same-origin static headers, SPKI pinning). The SwiftPM mirror `Abeta-dev/kmp-spm` picks up the wrapper changes at the next release, together with the matching `AbetaSduiKit` binary.
- **Go BFF JWT claim checks and loud insecure defaults (`bff/`)**: added `server.JWTOptions{Issuer, Audience, Leeway}` and `server.JWTAuthMiddlewareWithOptions`; the router verifies `iss` / `aud` when the new `JWT_ISSUER` / `JWT_AUDIENCE` env vars (`bff/.env.example`) are set. The BFF logs a startup warning while `AUTH_REQUIRED` or `RATE_LIMIT_ENABLED` is false, or when auth is on without issuer/audience checks. Both stay opt-in for local development.
- **Offline mutation queue never silently drops writes (`kmp/state`)**: when the persisted `OfflineMutationQueue` blob cannot be fully decoded, the raw blob is copied to `<storageKey>.corrupt.<epochMillis>` (`OfflineMutationQueue.QUARANTINE_KEY_SUFFIX`), entries that still decode are kept, and `OfflineQueueStatus.quarantinedStorageKey` surfaces the problem.
- **Host-covering HMAC request signing (`kmp/network`)**: added `HmacCanonicalRequest`, `HmacRequestSigner.signCanonicalRequest`, and `HmacRequestSigner.verifyCanonicalRequest` implementing `HMACAUTH-SHA256-HOST-V1` (`HmacRequestSigner.CANONICAL_REQUEST_VERSION`), byte-compatible with `go-libs` `hmacauth.SignCanonicalRequest` (host, canonical query, signed headers framed as `name:count`, timestamp, nonce, body hash). Verification enforces a replay window (`DEFAULT_MAX_CLOCK_SKEW_SECONDS = 300`). The legacy path-only `signRequest` / `verifyRequest` remain available but are deprecated.
- **Release workflows pin actions to commit SHAs (`.github/workflows/release.yml`, `.github/workflows/snapshot-publish.yml`)**: `actions/checkout`, `actions/setup-go`, `actions/setup-java`, `gradle/actions/setup-gradle`, `actions/upload-artifact`, and `actions/download-artifact` are pinned to the SHAs their major tags resolved to in this repository's Dec 28 runs, with `# vN` comments for Dependabot.

### Docs

- Corrected the stale UI atom count (**34** → **37**, matching the `Ui*.kt` atoms the freshness gate counts) across `AGENTS.md`, `CLAUDE.md`, `skills/`, `agents/`, `.github/agents/`, `wiki/`, and `docs/`; refreshed CodeGraph to **1,498** symbols in `llms.txt`, `llms-full.txt`, and `PRODUCT.md`; documented the new hosted-root, secure-storage, HMAC, and BFF JWT options in `README.md`, `SECURITY.md`, `docs/`, `skills/`, `wiki/`, and `kmp/platforms/`.

---

## [0.13.0] / [bff/v0.11.4] - 2026-12-28

> KMP Kit **`v0.13.0`** (12 publishable modules + BOM + Version Catalog = 14 Maven Central artifacts, 4 Apple SwiftPM products) paired with Go BFF **`bff@v0.11.4`** (upgraded to `go-libs@v0.24.0`, `APP_VERSION=0.13.0`).

### Added & Security Hardening

- **LWW Delta-Sync Clock-Skew Clamping & Origin Stamping (`kmp/state` — `dev.abeta.kmp.state.sync`)**:
  - Added `BidirectionalLwwSyncEngine.DEFAULT_MAX_CLOCK_SKEW_MS` (`300_000L`, 5 minutes) and backwards-compatible optional parameters `nowEpochMs: Long = SystemClock().nowEpochMillis()`, `maxClockSkewMs: Long = DEFAULT_MAX_CLOCK_SKEW_MS`, and `stampOriginDeviceId: Boolean = false` on `BidirectionalLwwSyncEngine.merge` (retaining `HIDDEN` binary-compatibility overloads/constructors and `LwwMergeStats.copy(IIII)` + `copy$default` for 100% JVM ABI compatibility).
  - Fails safe by default: when `maxClockSkewMs > 0L` (pass `<= 0L` to disable), incoming `updatedAtMs` exceeding `nowEpochMs + maxClockSkewMs` (overflow-safe, floored at `0L`) is clamped prior to LWW conflict resolution and counted in `LwwMergeStats.clamped` (exposed via computed `BidirectionalLwwMergeResult.clampedCount` without altering wire JSON, preserving 1:1 Go `deltasync.MergeResult` JSON parity) while preventing cursor poisoning.
  - When `stampOriginDeviceId = true` and `deviceId.isNotBlank()`, stamps incoming records' `originDeviceId` to `deviceId` prior to tie-breaking and echo suppression, matching `Abeta-dev/go-libs/deltasync`.
- **`X-Cache-Epoch` Invalidation Protocol & `KtorHttpTransport` Integration (`kmp/network` — `dev.abeta.kmp.network.cache`, `dev.abeta.kmp.network.client`)**:
  - Added `CacheEpochs` (`formatHeader()`, `formatGlobalHeader()`), `CacheEpochInvalidation`, `CacheEpochHeader` (`DEFAULT_CACHE_EPOCH_HEADER = "X-Cache-Epoch"`, `parse`, `format`, `formatGlobal`, `parseFromHeaders`), and lock-free pure-KMP `CacheEpochTracker` (`headerName`, `observe`, `observeHeader`, `observeHeaderValues`, `observeHeaders`, `reset`, `resetUserEpoch`, `epochs: StateFlow<CacheEpochs>`, plus stateless `CacheEpochTracker.observe(previous, observed)`).
  - Strict single-value parser accepts canonical `"g:<global>:u:<user>"` and global-only `"g:<global>"` wire formats with 1:1 parity against `Abeta-dev/go-libs/cacheepoch` within Kotlin's `[0, Long.MAX_VALUE]` signed 64-bit interop ceiling (rejecting negative values, leading zeros, whitespace/CR/LF injection, malformed tags, and `Long` overflow above `Long.MAX_VALUE` fail-closed), while `observeHeaderValues` atomically merges duplicate and RFC 9110 comma-folded header values.
  - Wired optional `cacheEpochTracker: CacheEpochTracker? = null` into `KtorHttpTransport` (preserving a `HIDDEN` 5-arg binary-compatibility constructor) to automatically observe `X-Cache-Epoch` across `2xx`, `304 Not Modified`, and non-`2xx` (including `401`) HTTP responses.
- **HTTP Basic Auth, URL Userinfo & Header Map Scrubbing (`kmp/core` — `dev.abeta.kmp.core.security`)**:
  - Extended `SecretScrubber.scrubOtpsAndSecrets` to redact RFC 7617 HTTP `Basic` credentials (including 2-byte payloads such as `Basic YTo=` / `Basic OmE=`, URL-encoded `%2B`/`%2F`/`%3D` tokens, and UTF-8 passwords) to `Basic [REDACTED_TOKEN]` (`SecretScrubber.REDACTED_BASIC_PLACEHOLDER`) and `https?://user:pass@host` URL passwords using WasmJS-safe, ReDoS-free linear regexes while preserving ordinary phrases (`"Basic One"`, `"Basic api"`, `"Basic plan"`).
  - Added `SecretScrubber.scrubHeaders(headers: Map<String, String>): Map<String, String>` combining case-insensitive substring matching (`authorization`, `cookie`, `api-key`/`apikey`, `token`, `secret`, `password`/`passwd`/`passcode`, `credential`, `session`, `private-key`/`privatekey`) with delimiter/camelCase token-boundary matching (`otp`, `cvv`, `cvc`, `mpin`, sharing `SensitiveDataRedactor.tokenizeKey`) so `X-OTP`, `X-User-OTP`, `X-MPIN`, `X-Card-CVV`, `X-Passcode`, and `X-PrivateKey` are redacted without false-positiving `X-Footprint`, while scrubbing remaining header values via `scrubOtpsAndSecrets`.

### Changed

- **Go BFF Dependency & CI Workflow Upgrade (`bff/go.mod`, `.github/workflows/`)**:
  - Upgraded `github.com/abeta-dev/go-libs` `v0.17.0` → **`v0.24.0`** (updating `golang.org/x/crypto` `v0.61.0` → **`v0.62.0`** and `golang.org/x/net` `v0.64.0` → **`v0.65.0`**) in `bff/go.mod` and synchronized `go-libs@v0.24.0` across `.github/agents/*`, `PRODUCT.md`, `SECURITY.md`, `agents/bff-go-engineer.md`, `docs/bff-integration.md`, `llms.txt`, `llms-full.txt`, `skills/abeta-kmp-bff/SKILL.md`, `wiki/Go-BFF-Guide.md`, and `wiki/Home.md`.
  - Pinned `Abeta-dev/abeta-aidlc` reusable workflows and `harness_ref` in `.github/workflows/ai-pr-review.yml` and `.github/workflows/aidlc-gates.yml` to `e5275ff777f550369bcbf28e985b96800914688e` (`# v0.6.10`).
- **KotlinX DateTime & Release Version Alignment (`kmp/dependencyManagement/gradle/libs.versions.toml`, `bff/`)**:
  - Upgraded `org.jetbrains.kotlinx:kotlinx-datetime` `0.8.0` → **`0.9.1`** in `kmp/dependencyManagement/gradle/libs.versions.toml` and bumped BFF `DefaultAppVersion` (`bff/internal/usecase/services.go`) and `bff/.env.example` `APP_VERSION` to **`0.13.0`** (`bff/v0.11.4`).
  - Synchronized `v0.13.0` and `bff@v0.11.4` across manifests, docs, `llms*.txt`, Storybook, docs portal, `.impeccable/design.json`, platform templates, skills, rules, and agent specs.

---

## [0.12.0] - 2026-12-16

> Go BFF remains at **`bff@v0.11.3`** (100% binary and wire compatible with `v0.12.0`; default `APP_VERSION` updated to `0.12.0`).

### Added

- **New Layer 2 Publishable KMP Module `:push` (`io.github.abeta-dev:push`)**:
  - Multiplatform push notification contracts, gateway, and coordinator aligned 1:1 with `Abeta-dev/sdui-bff@v0.6.0`, `Abeta-dev/go-app-kit@v0.11.0`, and `@abeta.dev/push@v0.26.0` across all 9 KMP targets (`android`, `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, `wasmJs`).
  - `PushGateway` & `HttpPushGateway` (backed by `:network` `HttpTransport` and `SseTransport` — zero direct Ktor or Compose imports) covering `/api/v1/push/{config,devices,preferences,receipts}` and `/api/v1/notifications{/read,/stream}`.
  - `PushCoordinator` with single-flight `Mutex`, OS permission/token registration, token rotation (`onTokenRotated`), shared-device logout revocation (`revokeOnLogout`), preference updates, durable inbox state, and live SSE notification ingestion.
  - `PushClickPathSanitizer` open-redirect guard (rejecting `//`, backslashes, external schemes, and ASCII control chars) bridged directly to `:core`'s `DeepLinkParser`.
  - Platform helpers: `AndroidPushChannelHelper` (Android O+ NotificationChannels & API-33 `POST_NOTIFICATIONS` check), `ApplePushTokenFormatter` (APNs hex token encoding & `UNNotificationInterruptionLevel` mapping), and `DesktopNotificationStreamBridge` (JVM SSE stream bridge).
  - Registered in `settings.gradle.kts`, `kmp-bom`, `dependencyManagement/gradle/internal.versions.toml`, `scripts/check_architecture_and_owners.sh`, `.github/CODEOWNERS`, `agents/owners/push-owner.md`, and BCV ABI baseline `kmp/push/api/jvm/push.api`.
- **3 New Stateless WCAG AA Compose Multiplatform UI Atoms (`kmp/ui-atoms`) & Interactive Storybook Story (`kmp/storybook`)**:
  - `UiPushPermissionBanner`: soft-ask and denied-recovery banner with `LiveRegionMode.Polite`, remembered shapes, semantic tokens, and `>=48dp` touch targets.
  - `UiNotificationPreferencesCard`: per-category `Role.Switch` controls with locked security alerts and quiet-hours scheduling toggle.
  - `UiNotificationInboxRow`: durable notification inbox row with semantic unread indicator, `semantics(mergeDescendants = true)` + `stateDescription`, and `>=48dp` touch height.
  - Added interactive `PushNotificationsStory` (`STORY_PUSH_NOTIFICATIONS`, 21 live Storybook stories total) and `PushAtomsComposeTest` Compose UI accessibility tests.

---

## [bff/v0.11.3] - 2026-12-14

> KMP Kit remains at **`v0.11.1`** (already live on Maven Central & SwiftPM `Abeta-dev/kmp-spm`).

### Changed & Security

- **Go BFF Companion Dependency & Security Upgrade (`bff/go.mod`)**:
  - Upgraded `github.com/abeta-dev/go-libs` `v0.8.1` → **`v0.10.0`**, adding `fieldcrypto`, `urlguard`, `markdownutil`, `configlayer`, and `sse.Hub`, plus `httputil` CORS/URL/filename hardening, `cryptoutil` AEAD / `ginmw` / `tenantguard` / `httpmw` timeout / `piimask` / `logger` security hardening, `securityheaders.WithCSPResolver`, and `recovery.WithPanicHook`, while retaining `golang.org/x/net` **`v0.64.0`** (`GO-2026-7051` fix) and `golang.org/x/crypto` **`v0.60.0`**.
  - Synchronized `go-libs@v0.10.0` and `bff@v0.11.3` across `README.md`, `PRODUCT.md`, `SECURITY.md`, `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, `llms.txt`, `llms-full.txt`, `docs/site/index.html`, docs, wiki, skills, agents, and rules.

---

## [0.11.1] - 2026-12-14

> Go BFF remains at **`bff@v0.11.2`** (already published on `proxy.golang.org` and GitHub Releases; 100% binary and wire compatible with `v0.11.0`).

### Fixed & Security Hardening

- **HMAC Request Signing & Route Failover (`kmp/network` — `#28`)**:
  - Hardened `HmacRequestSigner.signRequest` and `HmacRequestSigner.verifyRequest` to reject CR/LF (`\r`, `\n`) line breaks in canonical request components (`method`, `path`, `timestamp`, `nonce`), mitigating CWE-347 canonical delimiter smuggling and nonce replay bypasses.
  - Added cooperative coroutine cancellation checks in `RouteFailoverResolver.resolveFirstHealthy`.
- **WasmJS Regex Compatibility, ReDoS Elimination & Expanded Redaction (`kmp/core` — `#28`)**:
  - Replaced inline `(?i)` regex flags in `SecretScrubber` with `RegexOption.IGNORE_CASE`, fixing a WasmJS `RegExp` `SyntaxError` runtime crash.
  - Eliminated quadratic `O(N^2)` ReDoS whitespace backtracking in CVV/OTP regexes.
  - Expanded redaction coverage for standalone JWTs, URL-encoded `Bearer` tokens, trailing-hyphen API keys, GitHub fine-grained PATs, and JSON/quoted OTP/CVV values while guarding leading OTP matches against currency-prefix false positives (`Rs.`, `INR`, `USD`).
- **Deterministic Total-Order CRDT Convergence (`kmp/state` — `#28`)**:
  - Extended `BidirectionalLwwSyncEngine` precedence tie-breaking into a strict total order (`entityType`, `payloadJson`) so concurrent peers with tied `updatedAtMs`/`deleted`/`originDeviceId` converge commutatively instead of diverging permanently.
- **Hybrid RRF Weight Guard (`kmp/database` — `#28`)**:
  - Hardened `HybridRrfScorer.fuseReciprocalRank` to clamp negative and non-finite (`NaN`, `±Infinity`) weights to `0.0`, preventing ranking inversion and JSON serialization failures.
- **WCAG 2.1 AA Contrast & Zero-Recomposition Animation Frames (`kmp/ui-atoms` — `#28`)**:
  - Updated `UiStreamingText` streaming indicator color to `colors.icon.brand` to meet WCAG 2.1 AA `3.0:1` non-text contrast across all 6 theme presets and polarities (fixing `2.33:1` in Indigo Dark).
  - Deferred animated `State<Float>` reads in `UiStreamingText` and `UiInlineExpandableCard` into `graphicsLayer` so animation frames skip recomposition.

### Added & Changed

- **GitHub Custom Agents, Copilot Setup, Security Workflows & Issue Templates (`.github/` — `#27`)**:
  - Added GitHub Copilot custom agents (`.github/agents/{pr-reviewer,security-auditor,docs-sync,kmp-sdui-architect}.agent.md`), `.github/workflows/copilot-setup-steps.yml`, CVE-2026-54316-hardened maintainer `/ai-review` (`.github/workflows/ai-pr-review.yml`), zero-secret `.github/workflows/issue-triage.yml`, CodeQL (`.github/workflows/codeql.yml`), OpenSSF Scorecard (`.github/workflows/scorecard.yml`), and structured `.github/ISSUE_TEMPLATE/` forms.
- **Toolchain Patch Upgrades (`kmp/` — `#25`, `#26`)**:
  - Upgraded Gradle Wrapper `9.9.3` → **`9.9.4`** (`#25`) and Detekt `2.0.0-alpha.7` → **`2.0.0-alpha.8`** (`#26`).

---

## [bff/v0.11.2] - 2026-12-14

> KMP Kit remains at **`v0.11.0`** (already live on Maven Central & SwiftPM `Abeta-dev/kmp-spm`).

### Changed & Security

- **Go BFF Companion Dependency & Security Upgrade (`bff/go.mod`)**:
  - Upgraded `github.com/abeta-dev/go-libs` `v0.7.1` → **`v0.8.1`**, updating indirect dependencies `golang.org/x/net` `v0.62.0` → **`v0.64.0`** (patching **`GO-2026-7051`**) and `golang.org/x/crypto` `v0.59.0` → **`v0.60.0`**.
  - Synchronized `go-libs@v0.8.1` and `bff@v0.11.2` across `README.md`, `PRODUCT.md`, `SECURITY.md`, `AGENTS.md`, `llms.txt`, `llms-full.txt`, `docs/site/index.html`, wiki, skills, and rules.

---

## [0.11.0] - 2026-12-10

> Go BFF remains at **`bff@v0.11.1`** (already published on `proxy.golang.org` and GitHub Releases; zero breaking wire changes).

### Added

- **Deterministic Bidirectional LWW Delta-Sync Engine (`kmp/state` — `dev.abeta.kmp.state.sync`)**:
  - Added `SyncEntityEnvelope`, `LwwMergeStats`, `BidirectionalLwwMergeResult`, and `BidirectionalLwwSyncEngine` (`merge`, `pruneTombstones`) with deterministic conflict resolution (higher `updatedAtMs` wins, tombstones win on exact ties to prevent zombie resurrection, lexicographically higher `originDeviceId` breaks remaining ties), echo suppression, entity-type allowlisting, and snake_case wire compatibility.
- **Secret Scrubbing, On-Device AI & Companion Media Ports (`kmp/core`)**:
  - Added `SecretScrubber` (`dev.abeta.kmp.core.security`) for scrubbing Google `G-XXXXXX` codes, context-anchored 4–8 digit OTP/MPIN/CVV/passcode/verification codes, `Bearer` tokens, and API keys (`sk-...`, `AIza...`, `ghp_...`) while preserving currency values, ISO dates, and ordinary numbers.
  - Added `OnDeviceAiPorts` (`dev.abeta.kmp.core.ai`): `AiRouteTier`, `InferenceChunk`, `TextInferenceRequest`, `StreamingTextInferencePort`, `ModelArtifactSpec`, `ModelOtaPolicy`, `ModelOtaPreflightResult`, `ModelOtaPreflightEvaluator`, `ExtractedMediaPayload`, and `OcrAndMediaExtractionPort`.
  - Added `CompanionMediaPorts` (`dev.abeta.kmp.core.platform`): `CameraCapturePort`, `DocumentScannerPort`, `BackgroundAudioRecorderPort`, `GeofenceMonitorPort`, and `LanPeerDiscoveryPort` with `@Serializable` request/result models and safe `Unavailable*` defaults.
- **Pure-Kotlin HMAC-SHA256 Signing & Route Failover (`kmp/network` — `dev.abeta.kmp.network.auth`)**:
  - Added pure-Kotlin FIPS 180-4 SHA-256 & RFC 2104 HMAC-SHA256 `HmacRequestSigner` (`sha256Hex`, `hmacSha256Hex`, canonical `signRequest`, `verifyRequest`, `constantTimeEquals`) running identically across Android, JVM, iOS, macOS, watchOS, and WasmJS with zero platform crypto imports and 1:1 wire parity with `go-libs/hmacauth`.
  - Added `RouteCandidate` and `RouteFailoverResolver.resolveFirstHealthy` for priority-ordered endpoint failover with proper `CancellationException` propagation.
- **Hybrid Lexical + Vector Search Utilities (`kmp/database` — `dev.abeta.kmp.database.search`)**:
  - Added `ScoredHit` and `HybridRrfScorer` (`cosineSimilarity`, FTS5 `sanitizeFtsQuery`, and weighted `fuseReciprocalRank`).
- **New Stateless Compose Atoms (`kmp/ui-atoms` — `dev.abeta.kmp.atoms.atoms`, 34 UI atoms total) & Storybook Showcases (`kmp/storybook`)**:
  - Added `UiUndoToast` (polite live-region semantics, WCAG AA inverse container contrast across all 6 theme presets/polarities, localizable dismiss label), `UiInlineExpandableCard` (`mergeDescendants` + `stateDescription` + `onClickLabel` accessibility), and `UiStreamingText` (with provably linear-time `O(N)` per-line `parseSafeInlineMarkdown` and polite live-region streaming indicator) built strictly on `ThemeTokens` with accessible touch targets and reduced-motion support.
  - Added interactive Storybook specimens (`PrimitivesV11StorySections.kt` inside `ExtendedAtomTelemetryStory.kt`) and `StorybookComposeTest` coverage for all 3 new `v0.11.0` atoms.

---

## [bff/v0.11.1] - 2026-12-10

> KMP Kit remains at **`v0.10.1`** (already live on Maven Central & SwiftPM `Abeta-dev/kmp-spm`).

### Changed

- **Go BFF Companion Dependency Upgrade (`bff/go.mod`)**:
  - Upgraded `github.com/abeta-dev/go-libs` `v0.7.0` → **`v0.7.1`** for full alignment across the Abeta Go ecosystem (`go-libs v0.7.1`, `layout-engine v0.5.0`, `sdui-bff v0.5.0`).
- **Release Workflow & Ecosystem Sync**:
  - Serialized `publish-apple-xcframeworks` after `publish-maven` in `.github/workflows/release.yml` so concurrent macOS jobs cannot starve on GitHub's macOS runner queue during `v*` releases.
  - Updated sibling GHCR container references (`layout-engine:0.5.0`, `sdui-bff:0.5.0`) and `bff@v0.11.1` across docs, portal, and `llms*.txt`, and enhanced `scripts/check_docs_and_llms_freshness.py` to support independent `## [bff/vX.Y.Z]` changelog releases.

---

## [0.10.1] - 2026-12-10

> Go BFF remains at **`bff@v0.11.0`** (already published on `proxy.golang.org` and GitHub Releases; zero breaking wire changes).

### Fixed

- **Android Compose `1.13.0` AAR Metadata (`compileSdk = 37.2`) Across All 11 Publishable Modules**:
  - Upgraded `compileSdk` from `37` (`37.0`) to **`37.2`** (`compileSdk { version = release(37) { minorApiLevel = 2 } }`) across all 11 publishable KMP library modules (`core`, `state`, `analytics`, `database`, `design-tokens`, `sdui-contracts`, `ui-atoms`, `action-engine`, `network`, `sdui-layout`, `watch-companion`) and `kmp/platforms/android/build.gradle.template.kts` to satisfy `androidx.compose.*:1.13.0` AAR `minCompileSdk >= 37.1` metadata requirements.
- **Permanent Android AAR Metadata CI Guardrail (`bundleAndroidMainAar`)**:
  - Updated `scripts/verify_all.sh`, `.github/workflows/ci-quality-gate.yml`, `.github/workflows/kmp-ci.yml`, `.github/workflows/release.yml`, and all Android SDK provisioning steps to install `platforms;android-37.2` and execute `bundleAndroidMainAar` (enforcing `checkAndroidMainAarMetadata`) on every PR before merge.

---

## [0.10.0] / [bff/v0.11.0] - 2026-12-10

### Toolchain & Dependency Upgrades

- **KMP, Compose Multiplatform & Gradle (`kmp/`)**:
  - Upgraded Gradle Wrapper from `9.7.0` to **`9.9.3`** (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, `gradle-wrapper.properties`).
  - Upgraded Kotlin `2.4.21` → **`2.5.0`**, Compose Multiplatform `1.12.2` → **`1.13.0`**, and Compose Material3 `1.12.0-alpha03` → **`1.13.0`** (stable).
  - Upgraded Ktor `3.6.1` → **`3.6.2`**, Kermit `2.2.0` → **`2.2.1`**, Spotless `8.11.0` → **`8.12.0`**, Detekt `2.0.0-alpha.6` → **`2.0.0-alpha.7`**, Dokka `2.3.0` → **`2.3.1`**, and KSP `2.3.14` → **`2.3.15`**.
  - Configured `kmp/detekt.yml` (`style.StringShouldBeRawString.active: false`) for Detekt `2.0.0-alpha.7` to keep explicit `\n` / `\r\n` / `\"` JSON and SSE wire test literals readable.
- **Go BFF (`bff/` — `bff@v0.11.0`)**:
  - Upgraded `github.com/abeta-dev/go-libs` `v0.4.0` → **`v0.7.0`**, `github.com/golang-jwt/jwt/v5` `v5.3.1` → **`v5.4.0`**, and `golang.org/x/sync` `v0.24.0` → **`v0.25.0`** (with tidied indirects `pgx v5.13.0`, `otel v1.48.0`, `validator/v10 v10.30.6`).
  - Updated `DefaultAppVersion` (`bff/internal/usecase/services.go`) and `bff/.env.example` to **`0.10.0`**.
- **GitHub Actions (`.github/workflows/*.yml`)**:
  - Upgraded workflow actions across all CI/CD pipelines: `actions/checkout@v7`, `actions/setup-java@v6`, `actions/setup-go@v7`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`, `actions/download-artifact@v8`, `actions/configure-pages@v6`, `actions/deploy-pages@v5`, `actions/upload-pages-artifact@v5`, and `actions/github-script@v9`.

### Local-Path Agnostic Build, Hygiene & Permanent PR Guardrails

- **Local-Path Agnosticism (`kmp/build.gradle.kts`, `scripts/check_brand_hygiene.sh`, `docs/codegraph/README.md`)**:
  - Replaced hardcoded `/Documents/` iCloud build-directory heuristics with opt-in `-Pabeta.noSyncBuildDir=true` (`ABETA_NOSYNC_BUILD_DIR=true`).
  - Extended `scripts/check_brand_hygiene.sh` to block user-local Documents/Downloads references alongside machine-specific absolute home paths, and documented the strictly relative POSIX path invariant for `docs/codegraph/`.
- **Automated PR Freshness Guardrails & Release Automation (`scripts/check_docs_and_llms_freshness.py`, `scripts/extract_release_notes.py`, `.github/PULL_REQUEST_TEMPLATE.md`)**:
  - Added deterministic `scripts/check_docs_and_llms_freshness.py` wired into `scripts/check_architecture_and_owners.sh` (enforced on every PR, push, and release) to verify lockstep versions across `kmp/gradle.properties`, `internal.versions.toml`, `bff/internal/usecase/services.go`, `bff/.env.example`, `CHANGELOG.md`, Storybook (`IntroductionStory.kt`, `AtomStories.kt`), `llms.txt`, `llms-full.txt`, `PRODUCT.md`, `.impeccable/design.json`, `docs/site/index.html` (incl. screenshot asset existence), platform templates, and all tracked `.md`/`.mdc` documentation.
  - Added `.github/PULL_REQUEST_TEMPLATE.md` and automated PR synchronized-surface summaries in `module-owner-architecture-review.yml`.
  - Wired `scripts/extract_release_notes.py` into `.github/workflows/release.yml` so `v*` and `bff/v*` GitHub Releases automatically publish structured release notes from `CHANGELOG.md` with zero-auth install snippets.

### Storybook, Portal, Docs, `llms.txt` / `llms-full.txt` & `/impeccable` Sync

- Updated `kmp/storybook` (`IntroductionStory.kt` responsive `FlowRow` with `v0.10.0`, `Kotlin 2.5.0`, `Compose 1.13.0`; `AtomStories.kt` `v0.10.0 BOM`), `docs/site/index.html`, `PRODUCT.md`, `.impeccable/design.json`, `llms.txt`, `llms-full.txt`, `docs/demo-screenshots.md` (added `vertical-pay-phone.png`), all `agents/owners/*-owner.md` files, flow/pattern docs, and wiki pages (`impeccable doctor`: `0` findings; `impeccable detect`: `0` findings; `8/8` Foundations; `1,395` verified CodeGraph symbols).

---

## [0.9.0] / [bff/v0.10.0] - 2026-11-29

### Performance, Concurrency & Memory-Leak Hardening

- **Compose Stability, Recomposition Isolation & Rendering (`design-tokens`, `ui-atoms`, `sdui-layout`, `storybook`, `sample-app`)**:
  - Added repository-wide `kmp/compose-stability.conf` wired into all 5 Compose modules (`design-tokens`, `ui-atoms`, `sdui-layout`, `storybook`, `sample-app`) and marked `DesignTokenBundle` `@Immutable` with memoized M3 `ColorScheme` and `Typography` conversions.
  - Eliminated full-screen recomposition storms by switching `LocalUiHapticFeedback`, `LocalFormValidationErrors`, `LocalNodeImpressionHandler`, `LocalMotionStaggerIndex`, and `LocalCustomSlotRegistry` to `compositionLocalOf`, adding `HapticEngine.rememberUiHapticCallback()`, memoizing `rememberComposeHapticFallback()`, and adding structural `equals`/`hashCode` on `CustomSlotRegistry`.
  - Hardened `KtorImageRenderer` & `KtorImageBytesFetcher`: streaming `prepareGet` + bounded `readBuffer(max = MAX_IMAGE_BYTES + 1)` (`10 MiB` cap), off-main `decodeDispatcher`, RGBA byte-budgeted LRU (`maxCacheBytes = 32 MiB`), Android two-pass `inSampleSize` downsampling (`<= 2048 px`), flicker-free `peekCachedBitmap()`, `clearCacheSync()`, and Koin `onClose` hooks.
  - Removed composition-phase snapshot writes in `SearchAndChipSnippetRenderers`, fixed double window insets (`consumeWindowInsets(innerPadding)`), preserved scroll position via `rememberSaveable(..., saver = LazyListState.Saver)`, moved `GraphCanvas` pan/zoom/node reads into draw/layout phases with cached `Path`/`Stroke`/`drawPoints`, cached `UiQrCode` dark-module `Path` in `drawWithCache`, offloaded `FloatingCartDockHost` product-catalog extraction onto `defaultDispatcher` (skipped when `floatingCart == null`), gated `MarqueeStrip` on `Lifecycle.State.STARTED` (capped copies), and added dynamic `key(...)`/`contentType` across containers and `ComposedBlock`.
  - Improved native accessibility across `ui-atoms` and `sdui-layout`: `minimumInteractiveComponentSize()`, explicit `Role.Button` / `.toggleable(..., Role.Switch/Checkbox)`, merged semantics on `UiRating`/`UiOtpInput`/`UiPrice`, and font-scale-safe `.toSp()` sizing in `UiIcon`/`UiAvatar`.
- **KMP Coroutines, Threading, Resource Leaks & Apple Interop (`core`, `state`, `analytics`, `database`, `network`, `sdui-layout`, `watch-companion`, `platforms/*`)**:
  - Fixed Apple Main-Thread Checker violations across `DesktopSystemPort.macos`, `HapticEngine.macos`, `LauncherAndShare.ios`, `ClipboardPort.{ios,macos}`, `PlatformCapabilities.ios`, `FilePickerPort.macos`, and `BiometricAuth.apple`.
  - Fixed `AbetaAndroidContext` `Application`-only leak guard, `AndroidConnectivityMonitor` & `AndroidKeyStoreSecureStore` synchronization, `WeakReference<FragmentActivity>` bridges in `AndroidPlatformBridgeFactory`, `JvmAudioCapturePort` `AutoCloseable` + `16 MiB` capture cap + `ioDispatcher`, and cancellable EDT `JvmFilePickerPort`.
  - Fixed lock-safe FIFO write signaling (`Channel.CONFLATED`) and external-scope cancellation wakeups (`!storeJob.isActive` + `close()`) in both `DataStoreKeyValueStore` and `DatabaseKeyValueStore`; offloaded `OfflineMutationQueue`, `CachedScreenRepository` (bounded LRU `maxCachedScreens = 64`), `RemoteWatchPageSource` (`maxCachedScreens = 32`), and `BufferedAnalyticsTracker` persistence onto `ioDispatcher`.
  - Enforced `MIN_RECONNECT_DELAY_MS = 250L`, rapid-close loop capping, and non-retryable oversized frame `SerializationError` in `KtorSseTransport`; wired cooperative cancellation (`parent = Job` + `ensureActive()`) into `BrotliContentEncoder`.
  - Eliminated multi-thread races and leaks in `LayoutController`, `LayoutStreamController`, `WatchCompanionController`, and `SduiKoinModule` / `WatchKoinModule` (`onClose` lifecycle hooks); added `SduiViewControllerHandle` + `createSduiViewControllerHandle(...)` on iOS so `AbetaSduiSwiftUI` updates screens and deep links in place without Skiko Metal teardown, and fixed `AbetaWatchSwiftUI` retain cycles, FIFO main-thread delivery, `ownsHolder`, `scenePhase` observation, `LazyVStack` + `Equatable` rows, and `withTaskCancellationHandler` cancellation.
- **Go BFF Performance, Memory/Goroutine-Leak Fixes & Micro-Benchmarks (`bff@v0.10.0`)**:
  - Replaced `LGWin=22` (~8–10 MiB/writer) Brotli pool with level-indexed `LGWin=18` (~512 KiB/writer) pools, skipping pooling above `256 KiB` and pooling `*bytes.Buffer`s without retaining oversized backing arrays.
  - Hardened `UpstreamCachedScreenRepository` with bounded manifest LRU (`WithMaxManifestEntries`, default `256`), anti-poisoning `invalidationGen`/`structureGen` guards, `singleflight` manifest coalescing, zero-reflection recursive `snippets.ClonePage`, and `WithFetchTimeout` (`15s`) + panic recovery in `singleflight.DoChan`.
  - Added per-frame SSE write deadlines, graceful shutdown context propagation, `ETagMiddleware` SSE bypass & overflow `Cache-Control` restoration, pooled `HTTPUpstreamFetcher` transport (`MaxIdleConnsPerHost: 64`) with single-pass decode, pre-normalized O(1) `InMemoryScreenRepository` + `ManifestProvider`, `MaxHeaderBytes: 64 KiB`, analytics/action payload byte caps, and `TrustedProxies`-aware rate limiting.
- **Web Portal & WasmJS Cold-Start Optimization (`docs/site/`, `kmp/storybook/`)**:
  - Generated 9 responsive RGB WebP showcase derivatives (`-82.1%` desktop / `-83.6%` mobile showcase image transfer; `-60.3%` Pages screenshot artifact), deduplicated 42 repeated inline SVGs into an SVG `<symbol>` sprite, added `content-visibility: auto`, reduced sticky-header blur, added theme-aware WasmJS Storybook loading shell + WasmGC check + `defer`, and deferred Storybook `HttpClient` initialization lazily.
- **New Benchmark Suites (`bff/`, `kmp/sdui-layout/`)**:
  - Added Go micro-benchmarks across `pkg/sdui/server`, `pkg/sdui/cache`, and `internal/handler` (e.g., manifest cache hit `~992 ns/op`, ETag 304 hit `~5.4 µs/op`, parallel Brotli throughput `~895 MB/s`).
  - Added `ComposeRecompositionBenchmarkTest` (`runComposeUiTest` recomposition isolation, `KtorImageRenderer` byte-budget LRU + streaming limit verification, and KMP hot-path micro-benchmarks).

---

## [0.8.0] - 2026-11-28

> Go BFF remains at **`bff@v0.9.0`** (zero breaking wire changes).

### Added

- **Native Android KMP `.aar` Targets Across All 11 Publishable Libraries (`com.android.kotlin.multiplatform.library` `9.5.3`)**:
  - Enabled the modern Google Android KMP Library plugin (`compileSdk = 37`, `minSdk = 24`) across all **11 publishable KMP modules** (`io.github.abeta-dev:<module>-android:0.8.0` aligned via `io.github.abeta-dev:bom:0.8.0`).
  - Added thread-safe `AbetaAndroidContext` (`AbetaAndroidContext.initialize(context)`) in `core` alongside native `androidMain` actuals for `ClipboardPort`, `ExternalLauncherPort`, `HapticEngine`, `ConnectivityMonitor`, `SharePort`, `LocaleFormatter`, `PlatformInfo`, `PlatformCapabilities`, `AndroidKeyStore`-backed `SecureKeyValueStore` (with restricted AES-256-GCM file fallback), `SharedPreferences`/DataStore/file stores in `state`, Room 3 Android builder (`BundledSQLiteDriver` + `MIGRATION_1_2`) in `database`, OkHttp SPKI pinning (`PlatformHttpEngine.android.kt`) in `network`, and `BitmapFactory` image decoding (`KtorImageRenderer.android.kt`) in `sdui-layout`.
- **Deferred OS Bridge Ports (`core`, `sdui-layout`)**:
  - Added native `macosMain` AppKit `DesktopSystemPort` (`NSApp` dock badge, `NSWorkspace` System Settings deep links, `requestUserAttention`).
  - Implemented real multiplatform `FilePickerPort` (`jvm` AWT `FileDialog`, `macos` AppKit `NSOpenPanel`, `wasmJs` `<input type="file">`), real `AudioCapturePort` (`jvm` `javax.sound.sampled` `TargetDataLine` 16 kHz PCM with live RMS telemetry), and real `LocationPort` (`wasmJs` `navigator.geolocation`), wired into `PlatformBridgeBundle.createPlatformDefault()`.
- **Room 3 `DatabaseKeyValueStore` Adapter (`database`)**:
  - Added `DatabaseKeyValueStore` (`ObservableKeyValueStore` implementation over Room 3 `key_value_records`) in `io.github.abeta-dev:database`, providing opt-in Room 3 SQLite persistence for `CachedScreenRepository`, `OfflineMutationQueue`, and `PersistentSessionStore` while keeping `sdui-layout` Room-free by default.
- **Mandatory Grounding Before Generation & Deterministic CodeGraph (`docs/flows/`, `docs/patterns/`, `docs/codegraph/`, `scripts/generate_codegraph.py`)**:
  - Established a repository-wide 6-step grounding workflow across every IDE/AI entrypoint (`AGENTS.md`, `GEMINI.md`, `CLAUDE.md`, `.cursor/rules/`, `.github/copilot-instructions.md`, `.junie/guidelines.md`, `.agent/rules/`): `AGENTS.md` → `docs/architecture.md` → `docs/flows/*.md` (4 end-to-end runtime flow guides) → `docs/patterns/*.md` (4 architectural pattern guides) → deterministic CodeGraph symbol indexer (`scripts/generate_codegraph.py` + `docs/codegraph/{symbols.json,INDEX.md}`, queried via `--query <symbol>` and enforced in CI via `--check`) → targeted source reads only for verification.

### CI & Hardening

- **Android SDK 37 & Apple Verification Gates (`.github/workflows/`)**:
  - Provisioned Android SDK 37 across CI workflows to compile, test, and validate all native `-android` `.aar` targets alongside JVM, Apple, and WasmJS.
  - Added `macos-apple-verify` CI job compiling iOS and watchOS simulator frameworks, executing `macosArm64Test`, and validating Swift 5 & 6 `-typecheck` via `scripts/verify_spm_package.sh`.

---

## [0.7.0] / [bff/v0.9.0] - 2026-11-25

### Added

- **Exportable Go SDUI Server & Cache Packages (`bff/pkg/sdui/cache`, `bff/pkg/sdui/server` — `bff@v0.9.0`)**:
  - Added pure transport-agnostic `pkg/sdui/cache` (`UpstreamCachedScreenRepository` with `singleflight` fetch coalescing, bounded LRU + TTL, prefix/tag/all invalidation, and O(1) `BuildManifest`).
  - Added production-hardened `pkg/sdui/server`: fail-closed `CORSMiddleware` (empty allowlist blocks cross-origin by default, explicit wildcard subdomain matching), `ETagMiddleware` (`Cache-Control: private, no-cache` by default, honoring `page.ETag` plus `X-App-Version`/`X-Page-Version`/`X-Client-App-Version`), `sync.Pool`-backed `CompressionMiddleware` (Brotli `br` + `gzip` with streaming bypass for SSE & oversized payloads), per-router immutable-key `JWTAuthMiddleware` (HS256, fail-closed, never mutating global `ginmw` state), `HTTPUpstreamFetcher` (conditional `If-None-Match` / `304`), and `StreamProvider` for SSE delta streams.
  - Added live routes `GET /api/v1/manifest` (alias alongside `GET /api/v1/screens/manifest`), `POST /api/v1/pay/transfer`, and `GET /api/v1/streams/:streamId` (`Last-Event-ID` cursor replay + `204 No Content` catch-up).
  - Updated `bff/.env.example` and `cmd/bff` with fail-closed `CORS_ALLOWED_ORIGINS`, `TRUSTED_PROXIES`, minimum 32-char `JWT_SECRET` enforcement when `AUTH_REQUIRED=true`, and TLS 1.2+ enforcement.
- **Real ISO/IEC 18004 QR Code Encoder (`ui-atoms`)**:
  - Added pure-Kotlin `QrCodeEncoder.kt` supporting byte-mode QR Versions 1–10 (ECC Level M, Galois-field Reed-Solomon error correction, 8-mask penalty evaluation, finder/alignment/timing/format/version modules) powering `UiQrCode` across all KMP targets.
- **Room 3 Schema v2 Migration (`database`)**:
  - Bumped `AbetaDatabase.SCHEMA_VERSION` from `1` to `2`, added `pageVersion` and `appVersion` columns to `cached_screens`, exported `kmp/database/schemas/dev.abeta.kmp.database.AbetaDatabase/2.json`, and shipped explicit `AbetaDatabase.MIGRATION_1_2` wired across JVM, Apple, and Android factories.
- **Absolute Countdown Expiry & Schema Versioning (`sdui-contracts`, `ui-atoms`, `bff`)**:
  - Added optional `expires_at_epoch_ms` (`expiresAtEpochMs`) to `CountdownAtom` (1:1 KMP/Go parity) so `UiCountdown` stays drift-free across recompositions, caching, and pause/resume, plus `sdui_schema_version` on `ScreenManifestResponse` and `NetworkConfig.appVersion` (`X-Client-App-Version` header on same-origin requests).

### Security & Hardening

- **Cross-Platform Secure Storage, Auth & Network Guards (`core`, `state`, `network`, `action-engine`, `analytics`, `sdui-layout`)**:
  - Replaced JVM `Preferences`-backed secure store with `0600`/`0700` POSIX-restricted atomic file-backed AES-256-GCM storage (`SecureStorage.jvm.kt`) removing the 8 KB Preferences cap; synchronized Apple Keychain access with `NSLock` (`SecureStorage.apple.kt`); hardened `SensitiveDataMasker`, `DeepLinkParser`, and `ExternalLauncherPort` scheme allowlists.
  - Enforced `sha256/` prefix validation on `NetworkConfig.certificatePins`, restricted default/auth/app-version headers to same-origin requests, hardened SSE reconnect & timeout handling in `KtorSseTransport`, and added bounded `DispatchBudget` (`DEFAULT_MAX_TOTAL_ACTIONS = 64`) & sequential state-mutation threading in `DefaultActionDispatcher`.
  - Added multiplatform `StateLock` (`jvm`/`apple`/`wasmJs`) across `SessionStore`, `DataStoreKeyValueStore`, and `OfflineMutationQueue`, plus serialized persistence/flush safety in `BufferedAnalyticsTracker`.
  - Hardened `CachedScreenRepository` & `RemoteWatchPageSource` version-gated `If-None-Match` (`304`) / `ETag` / `appVersion` / `sduiSchemaVersion` validation, `LayoutController` delta patching & resilience (`LayoutDeltaJsonHelpers.kt`), and `WatchScreenMapper` projection coverage.
- **CI, Supply-Chain & Release Hardening**:
  - Verified all **11** golden JSON parity fixtures (`bff/testdata/golden/`), enforced `vars.ENABLE_MAVEN_CENTRAL=true` gating and 4-product SwiftPM packaging (`AbetaSduiKit`, `AbetaWatchKit`, `AbetaSduiSwiftUI`, `AbetaWatchSwiftUI`) via `scripts/package_xcframeworks.sh`.

### Fixed

- **Apple SwiftUI SPM Compilation & Retain-Cycle Fixes (`kmp/platforms/apple/`)**:
  - Guarded `AbetaWatchSwiftUI` with `#if canImport(SwiftUI) && os(watchOS)`, fixed Swift 6 concurrency isolation (`@unchecked Sendable` boxes, `nonisolated static func defaultResolveScreenId`), eliminated callback retain cycles via lock-protected `WatchObservationLifecycle` / `WatchCancelHandle` teardown, and ensured root `http`/`https` deep links return `nil` instead of the host domain.
- **Android & Wear OS Native Host Bridges (`kmp/platforms/android/`, `kmp/platforms/wearos/`)**:
  - Wired `WearCompanionHostActivity` with Android-native `AndroidSharedPreferencesKeyValueStore`, `AndroidKeyStoreSecureStore`, `AndroidConnectivityMonitor`, `AndroidExternalLauncher`, `AndroidSharePort`, and `WearHapticEngine` instead of falling back to JVM Desktop AWT/`Preferences`.
  - Hardened `AndroidPlatformBridgeFactory` (`AndroidKeyStore` key invalidation recovery, `FilePickerPort` metadata resolution, `BiometricPrompt` cancellation handling, and `AndroidDatabaseFactory` `MIGRATION_1_2` registration).

---

## [0.6.0] / [bff/v0.8.0] - 2026-11-25

### Added

- **Universal `custom_slot` Host Bridge & Built-In `graph_canvas` Spatial Snippet (`sdui-contracts`, `sdui-layout`, `storybook`, `bff` — 23/23 `SnippetTypes` Parity)**:
  - Added `SnippetTypes.CUSTOM_SLOT` (`"custom_slot"`) & `CustomSlotSnippetData` plus `CustomSlotContext`, `CustomSlotRenderer`, `CustomSlotRegistry`, `LocalCustomSlotRegistry`, `CustomSlotSnippetRenderer` (with automatic `fallback` snippet rendering when unregistered), and optional `customSlotRegistry` param on `SduiScreen`.
  - Added `SnippetTypes.GRAPH_CANVAS` (`"graph_canvas"`), `GraphCanvasSnippetData`, `GraphNodeSpec`, `GraphEdgeSpec`, `GraphEdgeStyle` (`bezier`, `straight`, `dashed`), and interactive `GraphCanvasSnippetRenderer` supporting Bezier/straight/dashed edge rendering, pan/zoom controls, draggable nodes, and node tap/move `ActionRef` events.
  - Mirrored 1:1 in Go BFF (`bff@v0.8.0`, `bff/pkg/sdui/snippets/spatial_and_slot.go`, `component_ids.go`, OpenAPI schemas) with Golden Fixture #11 (`bff/testdata/golden/spatial_custom_and_graph_screen.json`) and live interactive demos in Storybook (`All 23 Snippets`).
- **Voice, Speech-to-Text & Desktop OS Ports (`core`, `sdui-layout`, `storybook`)**:
  - Added `AudioCapturePort`, `SpeechToTextPort`, and `DesktopSystemPort` (tray status, OS settings deep-link, taskbar badge count, user attention) with `Unavailable*`, `Fake*`, `Recording*`, and JVM desktop implementations in `kmp/core`.
  - Wired all three ports into `PlatformBridgeBundle` & `createSduiKoinModule(...)` with backwards-compatible defaults, and added an interactive `Voice & Desktop OS Bridges` card to Storybook `ResponsiveAndBridgesStory`.
- **Importable SwiftPM Watch/iOS UI Package & Modular Wear OS Renderer (`platforms`, `kmp-spm`)**:
  - Added directly importable Swift source targets `AbetaWatchSwiftUI` (`AbetaWatchSduiView`, `AbetaWatchViewModel`, `AbetaWatchMetricRow`, `AbetaWatchActionCardView`) and `AbetaSduiSwiftUI` (`AbetaIosSduiScreenView`, `AbetaIosRootAppView`) under `kmp/platforms/apple/Sources/`, automatically packaged by `scripts/package_xcframeworks.sh` and synced to `Abeta-dev/kmp-spm` as a 4-product SwiftPM package.
  - Added modular `WearSduiRenderer.kt` (`WearSduiScreen`, `WearGlanceContent`, `WearMetricChip`, `WearActionCardChip`, `WearTileSnapshotMapper`) for Wear OS Compose & Tile/Glance hosts.

---

## [0.5.0] / [bff/v0.7.0] - 2026-11-25

### Added

- **Version-Gated Caching, HTTP `304 Not Modified` & `/manifest` Handshake (`network`, `sdui-contracts`, `sdui-layout`, `bff`)**:
  - Added `HttpResponseEnvelope<T>` (preserving status code, response headers, and `etag`), `ConditionalHttpResult<T>` (`Modified` / `NotModified`), and backwards-compatible `requestWithResponse` / `requestConditional` + `safeGetWithResponse` / `safeGetConditional` on `HttpTransport` & `KtorHttpTransport`.
  - Extended `PageResponse` with optional `page_version`, `app_version`, `etag`, and `stream_spec`, and added `ScreenVersionMeta` & `ScreenManifestResponse` in `kmp/sdui-contracts` and `bff/pkg/sdui/snippets`.
  - Added `ConditionalScreenRepository`, `RemoteScreenManifestRepository`, `ScreenCachePolicy.VERSION_GATED`, `If-None-Match` (`304 Not Modified`) revalidation, `/api/v1/screens/manifest` handshake, and `appVersion` cache busting in `CachedScreenRepository`.
  - Added `GET /api/v1/screens/manifest` (ETag + `304` enabled, deterministic SHA-256 screen versions) and `APP_VERSION` stamping in Go BFF (`bff@v0.7.0`).
- **Zero-KSP Lightweight Persistent Disk `KeyValueStore` (`state`, `sdui-layout`)**:
  - Added `createDiskKeyValueStore(namespace, directoryPath)` backed by atomic `FileKeyValueStore` on JVM Desktop (no 8 KB `Preferences` cap, safe for multi-hundred-KB SDUI JSON), `UserDefaultsKeyValueStore` (namespace-isolated) on Apple, and `WebStorageKeyValueStore` (`localStorage` with in-memory fallback) on WasmJS.
  - Added `useDiskCacheStore` option to `createSduiKoinModule(...)`.
- **Streaming SSE Transport & Live SDUI Delta Patches (`network`, `sdui-contracts`, `sdui-layout`, `bff`)**:
  - Added `SseEvent`, `SseReconnectPolicy`, `SseLineParser`, `SseTransport`, and `KtorSseTransport` (`Last-Event-ID` bounded exponential-backoff reconnect) in `kmp/network`.
  - Added `SseStreamSpec`, `SnippetDeltaOp` (`append_text`, `patch_snippet_data`, `replace_snippet`, `insert_snippet`, `remove_snippet`, `update_page_meta`), and `SnippetDeltaPatch` with 1:1 KMP/Go parity + Golden Fixture #10 (`bff/testdata/golden/streaming_and_versioned_screen.json`).
  - Added `applySnippetDeltaPatch(page, patch)`, `LayoutUiState.Ready.isStreaming`, and `LayoutController.applyDeltaPatch` / `observeStream` / `stopStream` (with automatic stream lifecycle for `PageResponse.streamSpec`).
  - Added uncompressed real-time SSE endpoint `GET /api/v1/streams/:streamId` (honoring `Last-Event-ID`) in Go BFF with OpenAPI schemas.
- **Loopback CSRF Token & Single `403` Retry Interceptor (`network`, `sdui-layout`)**:
  - Added `CsrfTokenProvider` (`X-CSRF-Token` on `POST`/`PUT`/`PATCH`/`DELETE`), single refresh-and-retry-once on HTTP `403` in `KtorHttpTransport`, WasmJS `MetaTagCsrfTokenProvider`, and `csrfTokenProvider` parameter on `createSduiKoinModule(...)`.

---

## [0.4.1] - 2026-11-24

### Fixed

- **Card Hover & Ripple Clipping (`ui-atoms`, `sdui-layout`)**: Moved `.clickable` ahead of inner `LayoutConfig.padding` in `UiSurfaceCard` and `ComposedBlockSnippetRenderer` so hover and ripple overlays fill the full rounded card bounds cleanly instead of painting inside the inner padding.
- **Commerce Product Card Grid & Stepper Ergonomics (`ui-atoms`, `sdui-layout`)**:
  - Deduplicated redundant `"ADD"` labels in `UiStepper` so narrow 2-column quick-commerce tiles never wrap `"ADD"` vertically (`AD / D`) or duplicate `"ADD"` next to the stepper control.
  - Upgraded `UiPrice` to `FlowRow` for clean wrapping inside compact cards.
  - Stacked the price row cleanly above a right-aligned `UiStepper` in `ProductCardSnippetRenderer` with single-line title/subtitle/rating defaults so 2-column product grids maintain uniform heights with zero price-to-button collision.
- **Swipe Deck Peek Cards (`sdui-layout`)**: Enforced uniform card minimum height (`388dp`) and suppressed interest tags / excess bio lines on non-interactive peek cards in `SwipeDeckComponents` so background stack edges stay crisp with zero sliced chips.
- **7-in-1 Super-App Showcase & Storybook Shell (`storybook`)**:
  - Added 6dp inset margins to Express product tile overlay badges, increased bottom placeholder clearance in `StorybookDemoImageRenderer`, and moved tile peek clicks to the media box so tapping variant chips (`500g ▼` / `450g ▼`) directly opens the SDUI Variant Picker `ModalBottomSheet`.
  - Added `textColor = ColorTokenRef("text.on_brand")` on the `brand.primary` banner badge (`SPOTLIGHT`) for WCAG contrast.
  - Switched the `SuperAppDemoControlBar` app switcher to `FlowRow` so all 8 apps (`Abeta Fresh` through `Abeta Watch`) remain visible without clipping, and added `clipToBounds()` + ellipsis truncation on `ActionConsoleBar`.

---

## [0.4.0] / [bff/v0.6.0] - 2026-11-24

### Added

- **Google Official AndroidX KMP Compliance (`state`, `sdui-layout`, `platforms`)**:
  - Upgraded to official Google Maven KMP libraries across all 8 targets (`jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchos*`, `wasmJs`): `androidx.datastore:datastore-preferences-core:1.3.0`, `androidx.lifecycle:lifecycle-viewmodel:2.11.1`, `androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1`, `androidx.lifecycle:lifecycle-runtime-compose:2.11.1`, and `androidx.savedstate:savedstate:1.5.0`.
  - Added `DataStoreKeyValueStore` + `createDataStoreKeyValueStore(namespace)` in `kmp/state` backed by atomic `PreferenceDataStoreFactory.createWithPath` (JVM/Apple `NSFileManager`/WasmJS `WebSessionStorage`).
  - Added `SduiLayoutViewModel` (`androidx.lifecycle.ViewModel` + `SavedState` snapshot export/restore) and switched `SduiHostRoot`, `storybook`, `sample-app`, and Android/Wear host templates to `collectAsStateWithLifecycle()`.
  - Standardized `applyDefaultHierarchyTemplate()` across all KMP library modules, added Google's modern `com.android.kotlin.multiplatform.library` template (`kmp/platforms/android/build.gradle.template.kts`), and added Swift Concurrency `AsyncStream` helpers in `AbetaAppleHosts.swift`.
- **Express Quick-Commerce Atomic → Molecular → Compound Engine (Wave A)**:
  - Added 29th Wire Atom `MediaPagerAtom` & 31st Stateless Compose UI Atom `UiMediaPager` (swipeable `HorizontalPager` with draw-phase pill dot indicators and reduced-motion-safe auto-advance).
  - Extended `ComposedNodeKind` from 29 to **36 kinds** (`scroll_row`, `grid`, `text_field`, `switch`, `checkbox`, `slider`, `media_pager`) plus per-child 9-position `box_alignment` for badge-over-image overlays.
  - Added `SnippetEnvelope.sticky` (`LazyColumn` `stickyHeader` for pinned search/filter bars) and rich SDUI `ModalBottomSheet` body rendering via `OpenDialogPayload.snippets` & `sheet_screen_id`.
  - Added Go Server-Side Molecule Library (`bff/pkg/sdui/molecules`): `ExpressProductTile`, `CategoryGridSection`, `ImpulseUpsellRail`, `DeliveryInstructionsCard`, `VariantPickerSheetAction`, `CouponApplyCard`, `CheckoutBillSummary` (100% test coverage) and Golden Fixture #9 (`express_molecules_and_analytics_screen.json`).
- **Universal Component IDs & End-to-End BFF Analytics Pipeline (Wave B)**:
  - Added `ActionRef.tracking`, `ComposedNode.tracking` (deduplicated node impression), `ComposedNode.click_tracking`, wired `ButtonAtom.tracking` propagation in `UiButton`, and added deterministic `snippets.EnsureComponentIDs(&page)` on all served BFF screens.
  - Automatic `page_open`, `snippet_impression`, `node_impression`, and `interaction_click` emission in `LayoutController`, plus batched HTTP shipper `RemoteBffAnalyticsTracker` (`BufferedAnalyticsTracker` + `HttpTransport`) in `kmp/sdui-layout`.
  - Added `bff/pkg/sdui/analytics`, `POST /api/v1/analytics/events`, `GET /api/v1/analytics/summary`, and a live **Analytics Event Stream** telemetry panel in Storybook `SuperAppDemosStory`.
- **Unified `CI Quality Gate` Workflow**:
  - Added `.github/workflows/ci-quality-gate.yml` (`CI Quality Gate`) mirroring `Abeta-dev/go-libs` for strict branch protection with zero stuck path-filtered PRs.

---

## [0.3.0] / [bff/v0.5.0] - 2026-11-23

### Added

- **12 New Production UI Atoms (30 Stateless Compose UI Atoms / 28 Wire Atoms / 29 `ComposedNodeKind`s)**:
  - **Selection & Form Input Atoms (`sdui-contracts`, `ui-atoms`, `bff/pkg/sdui/atoms`)**: `RadioGroupAtom`/`UiRadioGroup`, `SelectAtom`/`UiSelect`, `OtpInputAtom`/`UiOtpInput` (masked PIN + `onComplete`), `ChipAtom`/`UiChip`, `SegmentedControlAtom`/`UiSegmentedControl` (draw-phase sliding pill).
  - **Commerce, Fintech & Telemetry Atoms**: `RatingAtom`/`UiRating` (vector half-stars + interactive tap-to-rate), `PriceAtom`/`UiPrice` (tabular sale price, strikethrough MRP, discount pill), `BadgeAtom`/`UiBadge` (`99+` overflow + live pulsing dot), `AlertBannerAtom`/`UiAlertBanner` (4 semantic variants with CTA & dismiss), `StatTileAtom`/`UiStatTile` (`▲`/`▼` KPI delta), `KeyValueRowAtom`/`UiKeyValueRow` (checkout bill / receipt row), and `QrCodeAtom`/`UiQrCode` (deterministic pure-Compose 21x21 Canvas QR matrix).
  - **Atomic Snippet Molding Engine (`sdui-layout` + `bff/pkg/sdui/snippets`)**: Extended `composed_block` to **29 `ComposedNodeKind`s** (`ComposedBlockExtendedLeafs.kt` + Go `recipes_composed.go`) with automatic `LayoutFormSeeder` binding and 8th golden parity fixture (`bff/testdata/golden/extended_atoms_screen.json`).
- **20-Story Interactive Storybook (`kmp/storybook`)**:
  - Expanded `UI ATOMS` to **8 dedicated stories** (`atom-selection-otp`, `atom-commerce-fintech`, `atom-feedback-telemetry`) covering all 30 stateless atoms with live wire JSON inspection.
  - Upgraded all **7 live Super-App demos** (`Abeta Fresh`, `Abeta Bites`, `Abeta Pulse`, `Abeta Mart`, `Abeta Spark`, `Abeta Trade`, `Abeta Pay`) to render real molded QR passes, 4-digit PIN entry, delivery/speed selectors, ratings, prices, KPI stat tiles, alert banners, and receipt breakdowns.

### Fixed

- **`UiSurfaceCard` Clickable Hit-Area & Ripple Clipping**: Applied `.clickable(...)` inside the rounded clip and before inner card padding so hover/press ripples on clickable `UiSurfaceCard` and `UiStatTile` components span the full rounded surface cleanly.

---

## [0.2.0] / [bff/v0.4.0] - 2026-11-23

### Added

- **Maven Central Publication (`io.github.abeta-dev`)**: Verified `io.github.abeta-dev` namespace on Sonatype Central Portal and published all 13 Gradle modules (`io.github.abeta-dev:bom:0.2.0`, `dependencies`, and 11 KMP libraries incl. Room 3 `database` and `watch-companion`) while preserving `dev.abeta.kmp.*` Kotlin source packages.
- **7th Super-App Vertical (`Abeta Pay`) & Deep Multi-Step Workflows**: Added `Abeta Pay` (`pay-home`, `pay-transfer`, `pay-cards`, `pay-receipt`) across KMP Storybook, `sample-app`, and Go BFF (`bff/v0.4.0`), plus 30 interactive multi-step demo pages across all 7 apps live in browser WasmJS Storybook.
- **Zero-Jitter Compose WasmJS Smoothness**: Replaced infinite transition resets with monotonic `withInfiniteAnimationFrameNanos` marquee scrolling, pure `graphicsLayer` dual-layer `UiRollingCounter`, cached `extractProductCards(page)`, isolated `formValues` recomposition scopes, per-page `LazyListState` keying, and zero-network `StorybookDemoImageRenderer`.

---

## [0.1.0] - 2026-11-20

### Added

- **Monorepo Foundation (`abeta-dev/kmp`)**:
  - Apache-2.0 licensing, root governance files (`README.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`), and AI agent guides (`AGENTS.md`, `CLAUDE.md`).
  - Gradle 9.7.0 + Java 21 + Kotlin 2.4.21 + Compose Multiplatform 1.12.2 build setup under `kmp/` covering **10 publishable KMP library modules** (`core`, `state`, `analytics`, `design-tokens`, `sdui-contracts`, `ui-atoms`, `action-engine`, `network`, `sdui-layout`, `watch-companion`):
    - Headless/contract publishable modules (`core`, `state`, `analytics`, `sdui-contracts`, `action-engine`, `network`, `watch-companion`) target `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, and `wasmJs`.
    - Compose UI modules (`design-tokens`, `ui-atoms`, `sdui-layout`) and `storybook` target `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, and `wasmJs`.
    - Drop-in reference host glue under `kmp/platforms/` (`android/AndroidPlatformBridgeFactory.kt`, `wearos/WearCompanionHostActivity.kt`, `apple/AbetaAppleHosts.swift`, `README.md`; Android & Wear OS Gradle templates require an Android app module with `ANDROID_HOME` / Android SDK configured).
  - `dev.abeta.kmp:bom:0.1.0` (`kmp-bom`) Java Platform BOM and `dev.abeta.kmp:dependencies:0.1.0` (`dependencyManagement`) Gradle Version Catalog with `abeta.kmpLocalBuild` project substitution.
  - Binary Compatibility Validator (`0.18.2`, `apiDump` / `apiCheck` across all 10 publishable KMP modules including `kmp/watch-companion/api/watch-companion.api`) and Dokka v2 HTML generation (`2.3.0`, `dokkaGenerateHtml` / `:core:dokkaGenerateHtml`).
- **Layered KMP SDUI & Platform Architecture**:
  - **Layer 0**: `core` (`AppResult`, `AppError` with `ErrorCategory`/`isRetryable`/`TimeoutError`/`RateLimitError`, `DispatcherProvider`, `Clock`/`MutableClock`/`ElapsedTimer`, `AppLogger`/`RedactingAppLogger`/`CompositeAppLogger`, `KeyValueStore`/`ObservableKeyValueStore`/`NamespacedKeyValueStore`, `UuidGenerator`, `BackoffPolicy`, `SingleFlight`, `Debouncer`, `ClickBackpressureGuard`, `SensitiveDataRedactor`, `FieldValidators`, `PlatformInfo` with `PlatformKind.{WATCHOS, WEAR_OS, LINUX_NATIVE, WINDOWS_NATIVE}`, `PlatformCapabilities`/`currentPlatformCapabilities()`, `HapticEngine`/`HapticStyle`, `ClipboardPort`, `ExternalLauncherPort`, `SharePort`/`ShareRequest`, `ConnectivityMonitor`/`ConnectivityStatus`, `PermissionPort`, `LocationPort`, `FilePickerPort`, `PushNotificationPort`, `LocaleFormatter` (`formatCurrencyCents`, `currentLocaleTag`), `DeepLinkParser`/`DeepLinkTarget`, `SecureKeyValueStore` (`AppleKeychain` `SecItem*` w/ fallback, JVM AES-256-GCM + `Preferences`, WasmJS `sessionStorage`), `BiometricAuthenticator` (`LAContext` on Apple)), `state` (`SessionStore`/`PersistentSessionStore`/`SessionLifecycleManager`, reactive `PreferenceStore` with `VersionedPreferenceEnvelope` & `multiplatform-settings`, `createSecurePersistentKeyValueStore(namespace)` in `SettingsKeyValueStore.kt`, `FeatureFlagProvider`/`LayeredFeatureFlagProvider`, `OfflineMutationQueue`), `analytics` (`AnalyticsTracker`, `CompositeAnalyticsTracker`, `LoggerAnalyticsTracker`, `RecordingAnalyticsTracker`, `SanitizingAnalyticsTracker`, `DeduplicatingAnalyticsTracker`, `EnrichingAnalyticsTracker`, `BufferedAnalyticsTracker`).
  - **Layer 1**: `design-tokens` (`ColorTokens`, `DesignPalette`, `SpacingTokens`, `CornerRadiusTokens`, `StrokeWidthTokens`, `TypographyTokens`, `ElevationTokens`, `MotionTokens`, `OpacityTokens`, `SizingTokens`, `ThemePreset`, `ColorAccessibility`, `DesignTheme`, `ThemeTokens`, and `ResponsiveTokens.kt` with `WindowWidthClass`, `WindowHeightClass`, `DeviceFormFactor`, `AdaptiveLayoutMetrics`, `resolveAdaptiveLayoutMetrics`, `LocalAdaptiveLayoutMetrics`, `ProvideAdaptiveLayoutMetrics` exposed via `ThemeTokens.adaptiveMetrics`), `sdui-contracts` (`PageResponse` with `PaginationSpec`, `pullToRefresh`, `floatingCart` / `FloatingCartSpec`, and `adaptiveLayout` / `AdaptivePageSpec`, `SnippetEnvelope` with optional `motion`, 14 `SnippetTypes` including `carousel` with `itemWidthByWidth`, `grid` with `columnsByWidth`, `tabs` with `TabItemSpec.title: String`, `accordion`, `product_card` / `ProductCardSnippetData`, 15 Wire Atoms including `SwitchAtom`, `CheckboxAtom`, `SliderAtom`, `AvatarAtom`, `SkeletonAtom` with `SkeletonKind`, and `StepperAtom`, `AdaptiveContracts.kt` with `ResponsiveColumnsSpec`, `ResponsiveIntSpec`, `AdaptivePageSpec`, `MotionContracts.kt` + `AtomEnums.kt` with `MotionSpec`, `MotionTransition`, `MotionDurationToken`, `MotionLoopEffect`, `FeedbackEffect`, `OsPermissionKind`, `ScreenLayoutMode`, `OverlayPresentation`, `LayoutConfig`, `ColorTokenRef`, `TypographyTokenRef`, `ActionRef`, `ValidationRuleContract`, `TrackingContract`, `SduiJson`), `ui-atoms` (16 stateless Compose atoms `UiText`, `UiIcon`, `UiTag`, `UiButton`, `UiImage`, `UiTextField`, `UiDivider`, `UiSpacer`, `UiProgress`, `UiSurfaceCard`, `UiSwitch`, `UiCheckbox`, `UiSlider`, `UiAvatar`, `UiSkeleton`, and animated `UiStepper` morphing `ADD` <-> `- qty +` with haptic hooks, `UiCelebrationOverlay` in `UiCelebrationBurst.kt`, `UiHapticFeedback.kt` with `UiHapticKind`, `LocalUiHapticFeedback`, `rememberComposeHapticFallback`, `MotionModifier.kt` with `applyMotionSpec`/`Modifier.shakeOnError`/`resolveMotionDurationMs`/`resolveMotionDelayMs`/`resolveEnterTransition`/`resolveExitTransition` honoring `ThemeTokens.motion.reducedMotion`, `UiImageRenderer`/`LocalImageRenderer`, `TokenResolvers`, `LayoutConfigModifier`, and `compose.uiTest` semantic tests in `UiAtomsComposeTest`).
  - **Layer 2**: `action-engine` (**18 built-in `ActionTypes`** adding `open_url` / `OpenUrlPayload`, `share` / `SharePayload`, `request_permission` / `RequestPermissionPayload`, `biometric_auth` / `BiometricAuthPayload` alongside `trigger_feedback` / `TriggerFeedbackPayload`, `ActionDecoderRegistry`, `ActionRegistry`, `DefaultActionDispatcher`, `ActionValidator`, `ActionOutcome.{OpenUrlRequested, ShareRequested, PermissionRequested, BiometricAuthRequested, FeedbackTriggered, OverlayRequested}`, `ApiCallExecutor` port), `network` (`HttpTransport`, `KtorHttpTransport`, `HttpClientFactory`, `NetworkConfig` with HTTP/2 ALPN, Brotli (`br`) decompression via `ktor-client-okhttp` + `org.brotli:dec`, bearer token refresh via `AuthTokenProvider`, and `CertificatePinMatcher` shared SPKI/cert pinning for JVM/OkHttp `CertificatePinner` and Apple Darwin `NSURLSession` `PlatformHttpEngine.apple.kt` across iOS, macOS, and watchOS).
  - **Layer 3**: `sdui-layout` (`LayoutController` with `observeConnectivity`, `handleDeepLink`, `isOffline`, `errorShakeSequence`, `errorShakeTargetId`, `dismissFeedback()`, and recursive form/product seeding via `collectAllEnvelopes`, `PlatformBridgeBundle`, `PlatformBridgeOutcomeExecutor`, `AdaptiveScreenContainers.kt` with `AdaptiveReadyViewport`, `SplitPaneBody`, `OfflineStatusBanner`, `SnippetRegistry`, `BuiltInSnippetModule` + responsive `ContainerSnippetRenderers.kt` + `ProductCardSnippetRenderer.kt` for all 14 snippet renderers, `SduiScreen` with `SnippetLazyList` `animateItem()`, `TabsSnippetRenderer` `AnimatedContent`, `AccordionSnippetRenderer` animated chevron, `FloatingCartDockHost` in `FloatingCartDock.kt` + `PageCartCalculator.kt` live subtotal & `cart_bounce` spring, `UiCelebrationOverlay` handling `FeedbackEffect.CELEBRATION`, `OverlayHost` with `ModalBottomSheet` & `AlertDialog`, `PullToRefreshBox`, `SkeletonScreenPlaceholder`, pagination `loadMore()`, `CachedScreenRepository` with `CACHE_FIRST`/`NETWORK_FIRST`/`STALE_WHILE_REVALIDATE`, `OfflineActionCoordinator`, `KtorImageRenderer`, `createSduiKoinModule` with `platformBridges` & `certificatePins`, `SduiHostRoot.kt` (`SduiHostedRoot`), iOS `createSduiViewController` + `AbetaSduiKit.xcframework`, macOS native Cocoa `launchMacOsSduiWindow` in `SduiMacOsWindow.kt`, `SduiScreenComposeTest`), `watch-companion` (headless wearable module with `WatchGlanceModels.kt`, `WatchScreenMapper`, `RemoteWatchPageSource`, `WatchRemoteApiCallExecutor`, `WatchCompanionController`, `createWatchCompanionModule`, `createAppleWatchCompanionHost`, and `AbetaWatchKit.xcframework` for `watchosArm64`/`watchosSimulatorArm64`/`watchosDeviceArm64`), `storybook` (**12 interactive stories across `FOUNDATIONS`, `ATOMS`, `SNIPPETS`, `PLAYGROUND`** adding `ResponsiveAndBridgesStory` / `StoryCatalog.STORY_RESPONSIVE_BRIDGES`, responsive `CompactStoryStrip`/`StorySidebar` shell, `ControlsAndDataAtomsStory`, `"All 14 Snippets"`, `MotionAndStoreStory`, `LiveBffStory` with `"store-home"` & `"watch-status"`, `fontScale` controls, Desktop JVM + WasmJS + macOS `launchStorybookMacOsWindow`, `StorybookViewController` + `AbetaStorybookKit.xcframework`, `StorybookComposeTest`), and `sample-app` (Compose Desktop + `--headless` across `home`, `form-demo`, `containers`, and `store-home` + order celebration + `--bff-url`, wired with `CachedScreenRepository`, `OfflineActionCoordinator`, `KtorImageRenderer`, `PlatformBridgeBundle` + `observeConnectivity`, `"containers"`, `"store-home"` **Abeta Fresh** 8-Min Express with responsive `columnsByWidth` & `adaptiveLayout` in `SampleStoreScreen.kt` + `SampleStoreCatalog.kt`, `SampleWatchScreen` for `"watch-status"`, `OfflineApiCallExecutor` handling `POST /api/v1/orders/express`, and `SampleContainer.DEFAULT_SCREENS` covering **7 screens**).
- **Go 1.26.0 SDUI BFF (`bff/`)**:
  - Entrypoint `./cmd/bff` using Clean Architecture (`internal/domain`, `internal/usecase`, `internal/handler`, `internal/infra`) powered by `github.com/abeta-dev/go-libs@v0.4.0` (`ginmw`, `env`, `logger`, `health`, `apperror`, `shutdown`) and Gin `v1.12.0`.
  - Production features: `CompressionMiddleware()` (`br` via `github.com/andybalholm/brotli` + `gzip`), `ETagMiddleware()` (SHA-256 `ETag` + `304 Not Modified`), `http.Server.Protocols` (`HTTP/1.1`, `h2c`, TLS HTTP/2), OpenAPI 3.1 (`GET /openapi.json`) & Scalar UI (`GET /docs`), optional `ginmw.GlobalRateLimit()`, optional `ginmw.AuthMiddleware()` (`JWT_SECRET`).
  - Endpoints `/healthz`, `/readyz`, `/metrics`, `/openapi.json`, `/docs`, `/api/v1/screens` (**7 screens**: `catalog`, `containers`, `form-demo`, `home`, `profile`, `store-home` with `columns_by_width` + `adaptive_layout`, `watch-status`), `/api/v1/screens/:screenId`, `/api/v1/actions/execute`, `/api/v1/orders/express` (`POST` in `router.go`, `openapi.go`, and `action_executor.go` returning `trigger_feedback` `celebration` + `show_toast` follow-ups), `/api/v1/catalog/tokens` wrapped in `ginmw.Envelope`.
  - Shared `pkg/sdui/{actions,atoms,snippets,theming}` v1 schema packages (15 Wire Atoms, 14 Snippet Types, **18 Action Types** adding `open_url` / `OpenURLPayload`, `share` / `SharePayload`, `request_permission` / `RequestPermissionPayload`, `biometric_auth` / `BiometricAuthPayload`, `MotionSpec` + `FeedbackEffect`, `FloatingCartSpec`, `ResponsiveColumnsSpec`, `ResponsiveIntSpec`, `AdaptivePageSpec`, `ScreenLayoutMode`) with 5 golden JSON parity fixtures (`home_screen.json`, `form_screen.json`, `action_batch.json`, `containers_screen.json`, `store_home.json`).
- **Documentation, Wiki, Skills, Per-Module Code Owners, Multi-IDE Support & CI**:
  - Technical guides in `docs/` (including `docs/module-owners-and-cicd.md` and `docs/ide-and-ai-setup.md`), GitHub Wiki pages in `wiki/`, **10 Agent Skills** in `skills/` (adding `abeta-kmp-cicd`, `abeta-kmp-usage`, `abeta-kmp-demo`, `abeta-kmp-platforms`, `abeta-kmp-module-review`), 5 core personas in `agents/`, and **16 Per-Module Code Owner Agents** in `agents/owners/` paired with `.github/CODEOWNERS`.
  - Universal multi-model & multi-IDE configs: `AGENTS.md`, `CLAUDE.md` + `.claude/`, `GEMINI.md` + `.gemini/` + `.geminiignore`, `.agent/` (Antigravity), `.cursor/rules/` + `.cursorignore`, `.junie/guidelines.md` + `.aiignore` (Android Studio / JetBrains), and `.github/copilot-instructions.md` + `.github/instructions/`.
  - GitHub Actions CI/CD workflows (`.github/workflows/`) adding `module-owner-architecture-review.yml` (deterministic Uncle Bob Dependency Rule, BOM/ABI, 1:1 wire parity, SOLID/KISS LOC gate, PR module-owner checklists & optional Claude/Gemini/OpenAI review) alongside KMP checks, Go BFF tests, quality/security hygiene, wiki synchronization, and SemVer releases.
  - Local verification & hygiene scripts in `scripts/` (`check_brand_hygiene.sh`, `check_architecture_and_owners.sh`, `verify_all.sh`).
