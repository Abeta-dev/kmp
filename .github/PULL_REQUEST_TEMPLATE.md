## Summary

<!-- Describe what changed, why, and any breaking or migration notes. -->

## Mandatory PR Guardrails Checklist

Every pull request targeting `main` is verified by automated CI gates (`./scripts/check_brand_hygiene.sh`, `./scripts/check_architecture_and_owners.sh`, `./scripts/check_docs_and_llms_freshness.py`, and `./scripts/generate_codegraph.py --check`). Please confirm all applicable items before requesting merge:

- [ ] **Architecture, BOM, ABI & Wire Parity**: Strict 4-layer Uncle Bob Dependency Rule (`L3 -> L2 -> L1 -> L0`), zero hardcoded versions in module `build.gradle.kts`, 1:1 KMP <-> Go wire parity (11 golden fixtures), and BCV `.api` baselines (`kmp/<module>/api/jvm/<module>.api`) updated via `./gradlew apiDump` if public APIs changed.
- [ ] **Storybook Freshness (`kmp/storybook/`)**: Updated Storybook stories, interactive demos, and version/toolchain chips (`IntroductionStory.kt`, `AtomStories.kt`) for any new/modified atoms, snippets, actions, or toolchain versions.
- [ ] **Docs, Markdown & `llms*.txt` Freshness**: Updated all affected `.md` / `.mdc` docs, `README.md`, `wiki/`, `docs/flows/`, `docs/patterns/`, `docs/site/index.html`, `PRODUCT.md`, `llms.txt`, `llms-full.txt`, and `CHANGELOG.md` (verified by `./scripts/check_docs_and_llms_freshness.py`).
- [ ] **CodeGraph Freshness**: Regenerated and verified `docs/codegraph/` via `./scripts/generate_codegraph.py --check` if any public Kotlin, Go, or Swift symbol changed.
- [ ] **UI Craft & Accessibility (`/impeccable`)**: Verified `impeccable doctor --json` (`0` findings), `impeccable detect --json --changed` (`0` findings), WCAG AA light/dark contrast, reduced-motion support, and refreshed `.impeccable/design.json` when `DESIGN.md` or web surfaces changed.
- [ ] **Local-Path & Brand Hygiene**: Zero legacy brand names, zero secrets, and zero machine-specific or user-local home/Documents/Downloads paths, verified by `./scripts/check_brand_hygiene.sh`.

## Verification Evidence

```bash
./scripts/verify_all.sh
```
