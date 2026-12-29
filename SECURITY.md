# Security Policy

## Supported Versions

The `abeta-dev/kmp` maintainers provide security updates for the latest minor release line of `dev.abeta.kmp` artifacts and the `bff/` service:

| Version | Supported |
| :--- | :--- |
| `0.14.x` (currently `v0.14.0` / `bff@v0.12.0`) | Yes (Active / Current) |
| `< 0.14.0` | No |

---

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, discussions, or pull requests.**

Instead, please report them privately using **GitHub Private Vulnerability Reporting**:

1. Navigate to the repository's **Security** tab on GitHub (`https://github.com/abeta-dev/kmp/security/advisories`).
2. Click **"Report a vulnerability"**.
3. Provide as much detail as possible:
   - Affected module (`kmp/*` or `bff/*`) and version
   - Reproduction steps or proof-of-concept
   - Impact assessment (e.g., SDUI payload injection, action hijacking, auth bypass, SSRF)
   - Suggested remediation, if any

### Response Timeline

- **Acknowledgment**: Within 48 hours of receipt
- **Triage & Assessment**: Within 5 business days
- **Remediation & Coordinated Disclosure**: Prioritized by severity (CVSS) and released with an advisory

---

## Security Practices in `abeta-dev/kmp`

- **Action Allowlisting**: The KMP `ActionRegistry` and `ActionDispatcher` reject unknown or unregistered action types rather than executing arbitrary reflection or unvalidated URLs.
- **Pure Wire Contracts**: `sdui-contracts` carries declarative data only—no executable code or implicit side effects.
- **Client Transport & Storage Hardening (`kmp/core`, `kmp/state`, `kmp/network`)**: Supports TLS HTTP/2 ALPN, bearer token refresh via `AuthTokenProvider`, hostname SHA-256 certificate pinning via `NetworkConfig.certificatePins` (`CertificatePinMatcher` shared across Android/JVM OkHttp `CertificatePinner` and Apple Darwin `NSURLSession` `PlatformHttpEngine.apple.kt` on iOS, macOS, and watchOS), pure-Kotlin `HmacRequestSigner` (host-covering `HMACAUTH-SHA256-HOST-V1` `signCanonicalRequest`/`verifyCanonicalRequest` w/ replay window, deprecated path-only `signRequest`/`verifyRequest`, `constantTimeEquals`, rejecting CR/LF line breaks in canonical request components against CWE-347 delimiter smuggling), WasmJS-safe linear-time `SecretScrubber` (JWT, `Bearer`, API key, OTP/CVV redaction), `SecureKeyValueStore` (`AndroidKeyStore`, throwing on devices before `AbetaAndroidContext.initialize` instead of degrading to a software-key file store, `AppleKeychain` `SecItem*` w/ `NSLock`, JVM `0600`/`0700` file-backed AES-256-GCM, WasmJS `sessionStorage`, exposed via `createSecurePersistentKeyValueStore(namespace)` in `state`), and `BiometricAuthenticator` (`LAContext` on Apple). SDUI password, OTP, and `sensitive` form fields are kept in memory only: `PersistentSessionStore.markTransient` keeps them off disk and `SduiLayoutViewModel` keeps them out of Android `SavedState`. Hosted roots (`SduiHostedRoot`, iOS `createSduiViewControllerHandle`, SwiftUI wrappers) accept bearer-token providers, static headers, and certificate pins, and refuse to fall back to offline demo screens unless `offlinePreview = true`.
- **No Committed Secrets & Supply-Chain Controls**: `.gitignore` blocks `.env*`, keystores, and credentials; CI workflows (`quality-security.yml`, `codeql.yml`, `scorecard.yml`, `ai-pr-review.yml`) run `gitleaks`, CodeQL (`actions` + `go`), OpenSSF Scorecard, brand/path hygiene checks, and CVE-2026-54316-hardened PR automation.
- **BFF Hardening (`bff/`)**: Leverages `github.com/abeta-dev/go-libs@v0.24.0` middleware for request IDs, structured logging, recovery, security headers, optional `ginmw.GlobalRateLimit()`, per-router `server.JWTAuthMiddleware` (`AUTH_REQUIRED=true` + fail-closed `JWT_SECRET` check, required `exp`, and `iss`/`aud` verification when `JWT_ISSUER`/`JWT_AUDIENCE` are set), loud startup warnings while `AUTH_REQUIRED` or `RATE_LIMIT_ENABLED` is off, and explicit CSP headers on `/docs`.
