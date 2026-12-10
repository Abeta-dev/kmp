## Summary

<!-- Describe what changed, why, and any breaking or migration notes. -->

## Mandatory PR Guardrails Checklist

Every pull request targeting `main` is verified by automated CI gates (`./scripts/check_brand_hygiene.sh`, `./scripts/check_architecture_and_owners.sh`, `./scripts/check_docs_and_llms_freshness.py`, and `./scripts/generate_codegraph.py --check`). Please confirm all applicable items before requesting merge:

- [ ] **Architecture, Security, Concurrency, BOM, ABI & Wire Parity**: Deep code/security/concurrency/performance review passed; strict 4-layer Uncle Bob Dependency Rule (`L3 -> L2 -> L1 -> L0`), zero hardcoded versions in module `build.gradle.kts`, 1:1 KMP <-> Go wire parity (11 golden fixtures), and BCV `.api` baselines (`kmp/<module>/api/jvm/<module>.api`) updated via `./gradlew apiDump` if public APIs changed.
- [ ] **Storybook Freshness (`kmp/storybook/`)**: Every public `Ui*` atom and canonical snippet has an interactive Storybook showcase, and version/toolchain chips (`IntroductionStory.kt`, `AtomStories.kt`) + `StorybookComposeTest` are up to date.
- [ ] **Docs, Markdown & `llms*.txt` Freshness**: Updated all affected `.md` / `.mdc` docs, `README.md`, `AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, `wiki/`, `docs/flows/`, `docs/patterns/`, `docs/site/index.html`, `skills/`, `agents/`, `PRODUCT.md`, `llms.txt`, `llms-full.txt`, and `CHANGELOG.md` (verified by `./scripts/check_docs_and_llms_freshness.py`, including live UI atom count parity).
- [ ] **CodeGraph & Knowledge Graph Freshness**: Regenerated and verified deterministic CodeGraph (`docs/codegraph/`) via `./scripts/generate_codegraph.py --check`, and refreshed local Graphify Knowledge Graph (`graphify-out/`, gitignored) when structural or public symbols changed.
- [ ] **UI Craft & Accessibility (`/impeccable`)**: Verified `impeccable doctor --json` (`0` findings), `impeccable detect --json --changed` (`0` findings), native Compose/SwiftUI WCAG AA light/dark contrast, 48dp touch targets, live-region/disclosure semantics, reduced-motion support, and refreshed `.impeccable/design.json` when `DESIGN.md` or web surfaces changed.
- [ ] **Version Lockstep & Local-Path / Brand Hygiene**: Verified version bump across `kmp/gradle.properties`, `internal.versions.toml`, `bff/internal/usecase/services.go`, `bff/.env.example`, and `CHANGELOG.md`; zero legacy brand names, zero secrets, and zero machine-specific or user-local paths verified by `./scripts/check_brand_hygiene.sh`.

## Verification Evidence

```bash
./scripts/verify_all.sh
```
