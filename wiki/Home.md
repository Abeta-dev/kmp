# Welcome to the `abeta-dev/kmp` Wiki

**Abeta KMP Kit (`dev.abeta.kmp`)** is an open-source Server-Driven UI (SDUI) monorepo combining:

- **`kmp/`**: A 4-layer **Kotlin Multiplatform + Compose Multiplatform** SDUI UI, Wearable & Local Database Kit (**11 publishable library modules** including Room 3 `database` & native `-android` `.aar` targets via AGP `9.5.3`, plus `kmp-bom` and `dependencyManagement`, `Kotlin 2.5.0`, `Compose Multiplatform 1.13.0`, `Ktor 3.6.2`, `Koin 4.2.2`, `Gradle 9.9.4`, `JDK 21`):
  - Headless/contract publishable modules (`core`, `state`, `analytics`, `database`, `sdui-contracts`, `action-engine`, `network`, `watch-companion`) target native **`android` `.aar`** (`compileSdk = 37.2`, `minSdk = 24`), `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, and `wasmJs`.
  - Compose UI publishable modules (`design-tokens`, `ui-atoms`, `sdui-layout`) target native **`android` `.aar`**, `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, and `wasmJs`; `storybook` targets `jvm`, `ios*`, `macosArm64`, and `wasmJs`.
  - Android & Wear OS apps call `AbetaAndroidContext.initialize(applicationContext)` once at startup so native `androidMain` actuals activate immediately; optional host templates live in `kmp/platforms/` (`android/`, `wearos/`, `apple/`, `web/`).
- **`bff/`**: A **Go 1.26.0** Clean Architecture SDUI Backend-for-Frontend (`github.com/abeta-dev/kmp/bff@v0.11.3`, `./cmd/bff`) exporting **8 `pkg/sdui/*` packages** (`actions`, `analytics`, `atoms`, `cache`, `molecules`, `server`, `snippets`, `theming`), powered by **Gin `v1.12.0`** and **`github.com/abeta-dev/go-libs@v0.10.0`**, with pooled Brotli/gzip compression, version-aware `private, no-cache` ETag/304 caching, fail-closed CORS, per-router JWT auth, SSE delta streams, `h2c`/TLS 1.2+ HTTP/2, and OpenAPI 3.1 + Scalar docs.

---

## Core Engineering Pillars

1. **Mandatory Grounding Before Generation (6-Step Order)**: `AGENTS.md` → `docs/architecture.md` → `docs/flows/*.md` → `docs/patterns/*.md` → deterministic CodeGraph (`docs/codegraph/INDEX.md` & `symbols.json` / `./scripts/generate_codegraph.py --query <symbol>`) → targeted source reads only for verification.
2. **Uncle Bob Dependency Rule**: Dependencies strictly point inward (`Layer 3 -> Layer 2 -> Layer 1 -> Layer 0`; `sdui-layout` stays Room-free by default with opt-in Room 3 via `DatabaseKeyValueStore`).
3. **Atomic / Action Separation**: Design tokens (`design-tokens`), pure wire contracts (`sdui-contracts`), and stateless Compose atoms (`ui-atoms`) never import `core`, action handlers, navigation controllers, or HTTP clients.
4. **Open/Closed Action Engine**: All **18 built-in actions** (adding `open_url`, `share`, `request_permission`, `biometric_auth` alongside `trigger_feedback`)—plus custom feature actions—plug into `ActionDecoderRegistry` + `ActionRegistry` without modifying UI atoms or `DefaultActionDispatcher`.
5. **Gradle BOM & Catalog Discipline**: Consumers align versions with `io.github.abeta-dev:bom:0.11.1` and `io.github.abeta-dev:dependencies:0.11.1` (Kotlin package namespace `dev.abeta.kmp.*`, shipping native `*-android` `.aar` artifacts), enforced via Binary Compatibility Validator (`apiCheck`) across all **11 publishable library modules** (**13 Maven Central artifacts**).
6. **1:1 Wire Protocol Parity**: `kmp/sdui-contracts` and `bff/pkg/sdui/*` (`bff@v0.11.3`) share the exact `v1` JSON schema (**29 Wire Atoms**, **34 Stateless Compose UI Atoms**, **23 Canonical SnippetTypes** incl. `composed_block` with **36 `ComposedNodeKind`s**, `custom_slot`, & `graph_canvas`, **18 ActionTypes**, **6 `SnippetDeltaOp`s**, **7 Ambient `MotionLoopEffect`s**) verified against **11 golden fixtures** in `bff/testdata/golden/`.

---

## Wiki Navigation

| Page | Summary |
| :--- | :--- |
| [Architecture Overview](Architecture-Overview) | 4-layer KMP structure, native Android `.aar` targets, Core OS/Voice/Desktop ports, Room 3 `database` (`DatabaseKeyValueStore`, schema v2 w/ `MIGRATION_1_2`), `watch-companion`, adaptive screens, Koin, Apple XCFrameworks, Clean Architecture boundaries |
| [Atomic Design System](Atomic-Design-System) | `design-tokens` (incl. `ResponsiveTokens`), `sdui-contracts` (29 wire atoms, 23 snippets incl. `composed_block` w/ 36 `ComposedNodeKind`s, `custom_slot` & `graph_canvas`, 6 `SnippetDeltaOp`s, `AdaptiveContracts`, `MotionSpec` w/ 7 loops), 34 stateless `ui-atoms` (incl. `UiMediaPager`, ISO/IEC 18004 `UiQrCode`, `UiUndoToast`, `UiInlineExpandableCard`, `UiStreamingText`), and 20-story `storybook` |
| [Action Separation & Registry](Action-Separation-And-Registry) | Decoupling UI atoms from side effects with `ActionRef`, **18 `ActionTypes`**, `PlatformBridgeBundle`, `PlatformBridgeOutcomeExecutor`, and `DefaultActionDispatcher` |
| [Gradle BOM & Catalog](Gradle-BOM-And-Catalog) | Importing `io.github.abeta-dev:bom:0.11.1` + `io.github.abeta-dev:dependencies:0.11.1` (11 library modules incl. native `*-android` `.aar`, `database` & `watch-companion`), 4-product SwiftPM (`Abeta-dev/kmp-spm` `0.11.1`), `abeta.kmpLocalBuild`, BCV (`apiDump`/`apiCheck`), Dokka v2 |
| [Go BFF Guide](Go-BFF-Guide) | Building SDUI screens in `bff/` (`bff@v0.11.3`, 8 `pkg/sdui/*` packages, 12 built-in screens, **18 actions**, SSE delta streams, manifest, analytics, compression, ETag, `h2c`/HTTP/2, OpenAPI 3.1/Scalar) |
| [Testing & Quality Gates](Testing-And-Quality-Gates) | Spotless, Detekt, `compose.uiTest`, `apiCheck`, CodeGraph `--check`, Android SDK 37.2 & `macos-apple-verify` CI gates, `dokkaGenerateHtml`, `--headless`/`--verticals`, Apple XCFrameworks, Go race tests, 17 Code Owners, and **11** golden fixtures |
