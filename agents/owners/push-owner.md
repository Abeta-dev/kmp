---
name: push-owner
module: ":push"
layer: "Layer 2"
owned_paths:
  - "kmp/push/**"
allowed_dependencies:
  - "projects.core"
  - "projects.network"
forbidden_dependencies:
  - "projects.state"
  - "projects.analytics"
  - "projects.database"
  - "projects.designTokens"
  - "projects.sduiContracts"
  - "projects.uiAtoms"
  - "projects.actionEngine"
  - "Layer 3 modules"
required_skills:
  - "skills/abeta-kmp-kit/SKILL.md"
  - "skills/abeta-kmp-platforms/SKILL.md"
  - "skills/abeta-kmp-module-review/SKILL.md"
verification_command: "(cd kmp && ./gradlew :push:spotlessCheck :push:detekt :push:apiCheck :push:jvmTest :push:macosArm64Test :push:compileAppleMainKotlinMetadata :push:compileKotlinWatchosArm64 :push:compileKotlinWasmJs --no-daemon)"
---

# Module Code Owner Agent: `kmp/push` (`push-owner`)

## Ownership Scope
- **Paths**: `kmp/push/**`
- **Maven Coordinate**: `io.github.abeta-dev:push` (incl. native `push-android` `.aar`; Kotlin package `dev.abeta.kmp.push`)
- **Targets**: native `android` `.aar` (`compileSdk = 37.2`, `minSdk = 24`), `jvm`, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, `watchosArm64`, `watchosSimulatorArm64`, `watchosDeviceArm64`, `wasmJs`
- **Core Responsibilities**: Multi-platform push notification contracts aligned 1:1 with `Abeta-dev/sdui-bff` (`v0.6.0`) & `Abeta-dev/go-app-kit` (`v0.11.0`), `PushGateway`/`HttpPushGateway`, `PushCoordinator` (single-flight Mutex, permission/token registration, token rotation, shared-device logout revocation, durable inbox + SSE stream), `PushClickPathSanitizer` (open-redirect guard bridging into `:core` `DeepLinkParser`), `AndroidPushChannelHelper` (API 26+ channels & API 33+ permission check), `ApplePushTokenFormatter`, and `DesktopNotificationStreamBridge`.

## Non-Negotiable Architecture & Review Gates
1. **Strict Layer 2 Boundary**: May ONLY depend on `projects.core` and `projects.network`. NEVER import `androidx.compose.*`, `ui-atoms`, `sdui-layout`, or direct `io.ktor.*` APIs.
2. **Shared-Device & Open-Redirect Security**: `PushClickPathSanitizer` MUST reject `//`, backslashes, external schemes, and ASCII control characters before deep-link resolution; `revokeOnLogout` MUST clear active device and inbox state cleanly.
3. **Structured Concurrency**: Always rethrow `CancellationException` in SSE collectors (`DesktopNotificationStreamBridge`) and serialize mutating lifecycle operations with `Mutex`.
4. **Lint & ABI**: Pass Spotless, Detekt, BCV `apiCheck` (`kmp/push/api/jvm/push.api`), and `PushContractsAndCoordinatorTest` across JVM and Apple native targets.
