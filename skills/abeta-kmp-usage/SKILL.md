---
name: abeta-kmp-usage
description: End-to-end onboarding and consumption guide for abeta-dev/kmp. Use when integrating io.github.abeta-dev:bom and io.github.abeta-dev:dependencies into a consumer app, wiring SDUI screens, connecting to the Go 1.26.0 BFF, registering custom atoms/snippets/actions, or configuring local vs published builds.
---

# Abeta KMP Kit — How To Use This Repo Skill (`abeta-kmp-usage`)

Use this skill when onboarding to `abeta-dev/kmp`, consuming `io.github.abeta-dev:*` Maven Central modules (including native `-android` `.aar` artifacts; Kotlin package namespace `dev.abeta.kmp.*`) in a new or existing KMP/Android/iOS/Desktop/Web/Watch app, or running the full KMP + Go BFF stack locally.

> **Mandatory Grounding Order**: `AGENTS.md` → `docs/architecture.md` → `docs/flows/*.md` → `docs/patterns/*.md` → `docs/codegraph/INDEX.md` (`./scripts/generate_codegraph.py --query <symbol>`) → Source Reads Only for Verification.

## 1. Prerequisites & First 5 Minutes

- **JDK 21** + **Gradle 9.9.4** (bundled via `kmp/gradlew`)
- **Android SDK 37.2 (`ANDROID_HOME`, `compileSdk = 37.2`, `minSdk = 24`)** for building native `-android` `.aar` targets across all 12 publishable KMP modules
- **Go 1.26.0** (for `bff/`)
- **Xcode** (optional, macOS only for iOS/macOS/watchOS XCFrameworks)

```bash
# Verify the entire monorepo works out of the box
./scripts/verify_all.sh

# Terminal 1: Start the Go 1.26.0 SDUI BFF (HTTP/1.1 + h2c + Brotli/gzip + ETag + OpenAPI/Scalar)
(cd bff && go run ./cmd/bff)
# Inspect OpenAPI 3.1 + Scalar interactive docs: http://localhost:8080/docs

# Terminal 2: Launch the Compose Desktop Sample App connected to the live Go BFF
(cd kmp && ./gradlew :sample-app:run --args="--bff-url=http://localhost:8080")

# Or launch the 20-story interactive Storybook (Desktop or WasmJS Browser)
(cd kmp && ./gradlew :storybook:run)
(cd kmp && ./gradlew :storybook:wasmJsBrowserDevelopmentRun)
```

## 2. Consuming via Gradle BOM & Version Catalog (Zero Auth Required)

Stable releases across all **12 publishable KMP library modules** (all shipping native `-android` `.aar` binaries via AGP `9.5.3` + `bom` + `dependencies` = 13 Maven Central artifacts) publish to **Maven Central** (`mavenCentral()`), and snapshots/mirrors publish to **Cloudsmith Open Source** (`https://dl.cloudsmith.io/public/abeta-dev/kmp/maven/`). See `docs/publishing-and-hosting.md` for Maven Central, Cloudsmith, 4-product Apple SwiftPM (`https://github.com/Abeta-dev/kmp-spm`, `from: "0.13.0"`), and Go `proxy.golang.org` (`github.com/abeta-dev/kmp/bff@v0.11.4`) setup, and `docs/local-database-room3.md` for Room 3 local SQLite persistence (schema v2 w/ `MIGRATION_1_2` & `DatabaseKeyValueStore`).

In your consumer project's `settings.gradle.kts`:
```kotlin
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // Optional — anonymous public snapshots / mirror via Cloudsmith Open Source:
        // maven("https://dl.cloudsmith.io/public/abeta-dev/kmp/maven/")
    }
    versionCatalogs {
        create("abeta") {
            from("io.github.abeta-dev:dependencies:0.13.0")
        }
    }
}
```

In your module's `build.gradle.kts`:
```kotlin
dependencies {
    implementation(platform("io.github.abeta-dev:bom:0.13.0"))
    // Pick only the layers you need (versions aligned by the BOM; Kotlin imports remain dev.abeta.kmp.*):
    implementation("io.github.abeta-dev:core")
    implementation("io.github.abeta-dev:database") // Optional Room 3 KMP SQLite local DB + DatabaseKeyValueStore
    implementation("io.github.abeta-dev:design-tokens")
    implementation("io.github.abeta-dev:sdui-contracts")
    implementation("io.github.abeta-dev:ui-atoms")
    implementation("io.github.abeta-dev:action-engine")
    implementation("io.github.abeta-dev:network")
    implementation("io.github.abeta-dev:sdui-layout")
    // For Apple Watch / Wear OS companion apps (headless, zero Compose UI):
    // implementation("io.github.abeta-dev:watch-companion")
}
```

> **Android / Wear OS Initialization**: Call `AbetaAndroidContext.initialize(applicationContext)` once in `Application.onCreate()` so native `androidMain` actuals in `core`, `state`, and `database` activate immediately.
> **Opt-In Room 3 Persistence**: `sdui-layout` remains Room-free by default; pass `DatabaseKeyValueStore(localDb, namespace)` from `io.github.abeta-dev:database` into `CachedScreenRepository`, `OfflineMutationQueue`, or `PersistentSessionStore` to opt in.
> **Local Monorepo Toggle**: Inside this repository, `abeta.kmpLocalBuild=true` in `kmp/gradle.properties` transparently substitutes `io.github.abeta-dev:*` Maven coordinates with local Gradle `:module` projects. Pass `-Pabeta.kmpLocalBuild=false` to verify published coordinates.

## 3. Minimal Wiring in Your App (Koin + `SduiHostedRoot` / `SduiScreen`)

### Option A — One-line Hosted Root (iOS, macOS, Desktop, Web, Android)
```kotlin
SduiHostedRoot(
    screenId = "store-home",
    bffBaseUrl = "https://bff.example.com", // required unless offlinePreview = true (blank URLs throw)
    authTokenProvider = myAuthTokenProvider, // optional same-origin bearer auth with 401 refresh
    extraHeaders = mapOf("X-Tenant-Id" to tenantId), // optional same-origin static headers
    certificatePins = mapOf("bff.example.com" to listOf("sha256/...")), // optional SPKI pinning
)
// Offline demo screens: SduiHostedRoot(screenId = "home", offlinePreview = true)
```

### Option B — Full DI Control (`createSduiKoinModule`)
```kotlin
val koinApp = koinApplication {
    modules(
        createSduiKoinModule(
            baseUrl = "https://bff.example.com",
            scope = coroutineScope,
            platformBridges = PlatformBridgeBundle.createPlatformDefault(), // or AndroidPlatformBridgeFactory.create(...)
            certificatePins = mapOf("bff.example.com" to listOf("sha256/YOUR_SPKI_PIN=")),
        ),
    )
}
val controller = koinApp.koin.get<LayoutController>()
val snippetRegistry = koinApp.koin.get<SnippetRegistry>()
```
Render inside `DesignTheme(darkTheme = ..., reducedMotion = ...)` with `SduiScreen(...)`, and start `controller.observeConnectivity()` in a `LaunchedEffect` to auto-flush queued offline actions on reconnect.

## 4. Extending Safely (Open/Closed Principle)

- **Add a Custom Action** (without touching `action-engine` internals):
  1. Define a `@Serializable` class implementing `ActionPayload`.
  2. Register its `ActionPayloadDecoder` in `ActionDecoderRegistry`.
  3. Register its `ActionHandler` in `ActionRegistry`.
  4. Mirror the action type & payload in `bff/pkg/sdui/actions/` and `bff/internal/infra/action_executor.go`.
- **Add a Custom Snippet Renderer** (without touching `SduiScreen`):
  1. Register a `SnippetRenderer` in `SnippetRegistry` for your custom `snippet_type`.
  2. Emit matching `SnippetEnvelope` JSON from your Go BFF screen builder.
- **Swap Image Loader or Analytics Vendor (DIP)**:
  - Provide `LocalImageRenderer` for Coil/Kamel/custom caching.
  - Pass your `AnalyticsTracker` implementation into `CompositeAnalyticsTracker` / `SanitizingAnalyticsTracker`.

## 5. Related Skills & Guides
- Local Room 3 SQLite database guide: `docs/local-database-room3.md`
- Open package hosting & release playbook: `docs/publishing-and-hosting.md`
- Demo walkthroughs: `skills/abeta-kmp-demo/SKILL.md`
- Native Android/Wear/Apple/Web host integration: `skills/abeta-kmp-platforms/SKILL.md`
- CI/CD & release gates: `skills/abeta-kmp-cicd/SKILL.md`
- Per-module Code Owner review: `skills/abeta-kmp-module-review/SKILL.md`
