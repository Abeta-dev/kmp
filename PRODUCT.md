# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

1. **Kotlin Multiplatform & Go Platform Engineers**: Adopting an open-source, strictly layered Server-Driven UI (SDUI), Wearable, and local SQLite persistence kit that compiles cleanly across mobile, desktop, watch, and browser targets without sacrificing Clean Architecture or ABI discipline.
2. **Solo & Product App Builders**: Using Abeta KMP Kit as the turnkey foundation for multi-vertical super-apps (quick commerce, food delivery, live transit/tracking, retail, fintech/payments, and local-first tools) without hand-building wire contracts, action engines, caching, or BFF boilerplate.
3. **Enterprise Engineering Leads**: Evaluating open-source SDUI platforms against custom in-house frameworks on strict dependency boundaries, Binary Compatibility Validator (BCV) API stability, security gates, zero-auth registry distribution, and multi-IDE AI coding readiness.

## Product Purpose

Abeta KMP Kit enables engineering teams to author screens once on a Go BFF and render them natively across Android, Wear OS, iOS, watchOS, macOS, Desktop JVM, and Web (`wasmJs`) with zero wire drift.

Success means a developer can inspect live interactive components in the browser Storybook, copy a zero-auth Gradle BOM / SwiftPM / Go module coordinate, and ship production SDUI screens with offline-safe caching, version-gated ETag/304 handshakes, SSE live deltas, and native OS bridges in minutes.

## Positioning

A single Apache-2.0 monorepo enforcing **1:1 Kotlin-to-Go wire protocol parity** (verified by 11 golden JSON fixtures and CI gates) across a 4-layer Uncle Bob Clean Architecture KMP kit (`12` publishable library modules incl. `:push` with native `-android` `.aar` artifacts + BOM + Version Catalog = `14` Maven Central coordinates) and an exportable Go 1.26.0 Clean Architecture BFF (`bff@v0.11.3`), backed by zero-auth public registries (Maven Central, SwiftPM mirror, Go Proxy) and a Mandatory Grounding + deterministic CodeGraph workflow for AI coding agents.

## Operating Context

- **Primary Web Surfaces**: The GitHub Pages developer portal (`docs/site/index.html`), the live Compose Multiplatform WasmJS Storybook (`./storybook/`), and 11 Dokka v2 HTML API reference sites (`./api/<module>/`).
- **Developer Adoption Flow**: Land on the GitHub Pages portal -> explore live WasmJS Storybook / 7-in-1 Super-App Showcase screenshots -> copy zero-auth Gradle / SwiftPM / Go install snippets -> consult Dokka API docs, `llms.txt` / `llms-full.txt`, or CodeGraph (`docs/codegraph/INDEX.md`).
- **Build & Distribution Registries**: Maven Central (`io.github.abeta-dev:*:0.12.0`), Apple SwiftPM mirror (`Abeta-dev/kmp-spm` `0.12.0`), Go Module Proxy (`github.com/abeta-dev/kmp/bff@v0.11.3`), and GitHub Releases (`v0.12.0` Release XCFrameworks + SHA-256 sums).

## Capabilities and Constraints

- **Wire Protocol Parity (v1), v0.12.0 Push & v0.11.0 Primitives**: 29 Wire Atoms, 37 Stateless Compose UI Atoms (incl. `UiPushPermissionBanner`, `UiNotificationPreferencesCard`, `UiNotificationInboxRow`, `UiUndoToast`, `UiInlineExpandableCard`, `UiStreamingText`), 23 Canonical SnippetTypes (including `composed_block` Atomic Snippet Molding Engine with 36 `ComposedNodeKind`s, `custom_slot`, and `graph_canvas`), 18 Open/Closed ActionTypes, 6 SSE `SnippetDeltaOp`s, 7 Ambient `MotionLoopEffect`s, multi-platform `:push` (`PushCoordinator`, `HttpPushGateway`, `PushClickPathSanitizer`), plus cross-platform primitives (`BidirectionalLwwSyncEngine` w/ fail-safe clock-skew clamping & origin stamping, `SecretScrubber` w/ Basic auth, URL userinfo & `scrubHeaders`, `CacheEpochHeader`/`CacheEpochTracker` wired into `KtorHttpTransport`, `OnDeviceAiPorts`, `CompanionMediaPorts`, `HmacRequestSigner`, `RouteFailoverResolver`, `HybridRrfScorer`).
- **Multiplatform Targets & Toolchain**: Kotlin `2.5.0`, Compose Multiplatform `1.13.0` (Material3 `1.13.0`), Gradle `9.9.4`, native `android` `.aar` (`com.android.kotlin.multiplatform.library` `9.5.3`, `compileSdk = 37.2`, `minSdk = 24`), `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, and `wasmJs`, paired with Go `1.26.0` (`github.com/abeta-dev/go-libs@v0.17.0`). (Note: root `PRODUCT.md` declares `web` to drive web audits and detectors on the GitHub Pages portal and WasmJS web surfaces; native mobile/watch surfaces in `kmp/` adapt to Android, iOS, watchOS, and macOS.)
- **Architecture & Hygiene Constraints**: Strict 4-layer Dependency Rule (`Layer 3 -> Layer 2 -> Layer 1 -> Layer 0`), zero legacy brand leaks, zero machine-specific absolute paths (`./scripts/check_brand_hygiene.sh`), Binary Compatibility Validator (`api/jvm/<mod>.api`), and CodeGraph freshness (`./scripts/generate_codegraph.py --check`).
- **Optional Local Persistence**: `sdui-layout` remains Room-free by default; Room 3 SQLite persistence (`io.github.abeta-dev:database`, schema v2) is strictly opt-in via `DatabaseKeyValueStore`.

## Brand Commitments

- **Canonical Brand & Coordinates**: Strictly `Abeta KMP Kit`, `abeta-dev`, `io.github.abeta-dev` (Maven), `github.com/abeta-dev/kmp` (Go & GitHub), `Abeta-dev/kmp-spm` (SwiftPM), and `dev.abeta.kmp` (Kotlin packages).
- **License**: Apache-2.0 open source, zero-auth public artifact consumption.
- **Honesty & Verifiability**: Every version number (`v0.12.0` KMP, `bff@v0.11.3` Go), artifact count (`14` Maven Central, `12` Android `.aar`, `4` SwiftPM products, `21` Storybook stories), and capability claim must trace directly to verified repository code and published releases.

## Evidence on Hand

- **Live Portal & Storybook**: `docs/site/index.html` deployed at `https://abeta-dev.github.io/kmp/` with WasmJS Storybook (`./storybook/`) and 12 Dokka module API sites (`./api/<module>/`).
- **7-in-1 Super-App Showcase Screenshots**: Real 2x Retina captures under `docs/assets/screenshots/` (published to GitHub Pages under `./assets/screenshots/`): `vertical-fresh-desktop.png` (plus `-768.webp` & `-1280.webp`) and all 7 mobile captures `vertical-{fresh,bites,pulse,mart,spark,trade,pay}-phone.png` (each paired with a `-448.webp` responsive derivative).
- **Deterministic Documentation, Benchmarks & Symbol Map**: `README.md`, `CHANGELOG.md`, `llms.txt`, `llms-full.txt`, `docs/architecture.md`, `docs/flows/*.md`, `docs/patterns/*.md`, `docs/codegraph/INDEX.md` (**1,495** verified symbols), Go micro-benchmarks (`bff/{pkg/sdui/{server,cache},internal/handler}/bench_test.go`), and Compose recomposition/micro-benchmarks (`ComposeRecompositionBenchmarkTest.kt`).
- **Absences Not To Fabricate**: No third-party customer logos, user testimonials, external production case studies, or pricing tiers exist in the repository — future work must never invent them, and any performance metrics cited must come strictly from repository-reproducible Go and Compose benchmarks.

## Product Principles

1. **Contract-First Parity**: Wire schema, docs, and runnable samples move in lockstep; no feature is claimed without a verified contract and test.
2. **Zero-Friction Evaluation**: Developers should experience real running UI (WasmJS Storybook, copy-ready zero-auth install snippets) before cloning the repo.
3. **Strict Layer Discipline**: UI atoms stay pure and stateless; side effects, persistence, and OS bridges stay behind explicit ports and registries.
4. **Opt-In Complexity**: Lightweight defaults ship out of the box (`FileKeyValueStore` / `DataStore`), while heavier capabilities (Room 3 SQLite, custom spatial slots, SSE streams) remain strictly opt-in.
5. **AI-Legible Architecture**: Grounded docs, flow/pattern recipes, `llms.txt`, and deterministic CodeGraph anchors keep both humans and coding agents oriented without guesswork.

## Accessibility & Inclusion

- **WCAG AA Contrast & Readability**: All web portal surfaces and KMP `design-tokens` palettes target WCAG AA contrast (`>= 4.5:1` normal text, `>= 3:1` large text and UI components) across both light and dark themes (validated in `kmp/design-tokens/.../ColorAccessibility.kt`).
- **Reduced Motion**: Both `docs/site/index.html` (`@media (prefers-reduced-motion: reduce)`) and KMP `MotionTokens.reducedMotion` / `ReducedMotionTokens` must honor reduced-motion preferences while preserving state feedback.
- **Accessible Touch Targets & Semantics**: KMP `SizingTokens.minTouchTarget` enforces `48.dp`; web interactive controls require keyboard operability, clear focus rings, ARIA roles/labels, and accessible touch targets.
